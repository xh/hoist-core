/*
 * This file belongs to Hoist, an application development toolkit
 * developed by Extremely Heavy Industries (www.xh.io | info@xh.io)
 *
 * Copyright © 2026 Extremely Heavy Industries Inc.
 */
package io.xh.hoist.entra

import ch.qos.logback.classic.Level
import ch.qos.logback.classic.Logger
import ch.qos.logback.classic.spi.ILoggingEvent
import ch.qos.logback.core.read.ListAppender
import com.microsoft.aad.msal4j.ClientCredentialFactory
import com.microsoft.aad.msal4j.ConfidentialClientApplication
import com.microsoft.aad.msal4j.HttpMethod
import com.microsoft.aad.msal4j.HttpRequest
import com.microsoft.aad.msal4j.HttpResponse
import com.microsoft.aad.msal4j.IClientCredential
import com.microsoft.aad.msal4j.IHttpClient
import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import grails.testing.services.ServiceUnitTest
import groovy.json.JsonOutput
import io.xh.hoist.config.AppConfig
import io.xh.hoist.log.LogSupportMarker
import io.xh.hoist.telemetry.trace.TraceContextService
import io.xh.hoist.test.HoistUnitTest
import org.slf4j.LoggerFactory
import spock.lang.Specification
import spock.lang.Timeout

import java.util.concurrent.CountDownLatch
import java.util.concurrent.ForkJoinPool

/**
 * Tests how {@link EntraIdService} selects a credential and requests Graph access tokens. MSAL runs
 * for real against a stub HTTP client, so assertions cover the token request that Entra would get.
 * Graph queries run against a local HTTP server, via the `graphBaseUrl` config.
 */
class EntraIdServiceSpec extends Specification implements ServiceUnitTest<EntraIdServiceSpec.StubbedEntraIdService>, HoistUnitTest {

    static class StubbedEntraIdService extends EntraIdService {
        final StubHttpClient httpClient = new StubHttpClient()
        long tokenTimeoutMs = 5000

        protected ConfidentialClientApplication.Builder createMsalClientBuilder(String authority, String clientId, IClientCredential credential) {
            super.createMsalClientBuilder(authority, clientId, credential).httpClient(httpClient)
        }
    }

    /** Stands in for the Entra login endpoints. Records the decoded form body of each token request. */
    static class StubHttpClient implements IHttpClient {
        final List<Map<String, String>> tokenRequests = [].asSynchronized()
        final List<String> tokenUrls = [].asSynchronized()

        HttpResponse send(HttpRequest request) {
            def ret = new HttpResponse()
            ret.statusCode(200)
            ret.addHeaders(['Content-Type': ['application/json']])
            if (request.httpMethod() == HttpMethod.POST) {
                tokenUrls << request.url().toString()
                tokenRequests << request.body().split('&').collectEntries {
                    def (k, v) = it.split('=', 2)
                    [URLDecoder.decode(k, 'UTF-8'), URLDecoder.decode(v, 'UTF-8')]
                }
                ret.body('{"token_type":"Bearer","expires_in":3600,"access_token":"at"}')
            } else {
                ret.body('{"tenant_discovery_endpoint":"https://login.microsoftonline.com/t/v2.0/.well-known/openid-configuration","metadata":[]}')
            }
            return ret
        }
    }

    private Logger logger
    private Level origLevel
    private ListAppender<ILoggingEvent> appender
    private HttpServer graphServer
    private List<Map> graphRequests = [].asSynchronized()

    def setup() {
        testConfigService.registerTypedConfig('xhEntraIdConfig', EntraIdConfig).setAll([
            xhEntraIdConfig: [enabled: true],
            xhEntraTenantId: '00000000-0000-0000-0000-000000000001',
            xhEntraClientId: '00000000-0000-0000-0000-000000000002',
            xhEntraClientSecret: AppConfig.NONE,
            xhEntraClientPfx: AppConfig.NONE,
            xhEntraClientPfxPassword: AppConfig.NONE
        ])

        logger = LoggerFactory.getLogger(StubbedEntraIdService) as Logger
        origLevel = logger.level
        appender = new ListAppender<ILoggingEvent>()
        appender.start()
        logger.addAppender(appender)
        logger.level = Level.INFO
    }

    def cleanup() {
        logger.detachAppender(appender)
        logger.level = origLevel
        graphServer?.stop(0)
    }

    def 'registering a provider acquires a Graph token with its assertion'() {
        when:
        service.setClientAssertionProvider { 'jwt' }

        then:
        tokenRequests.size() == 1
        with(tokenRequests.first()) {
            client_assertion == 'jwt'
            client_assertion_type == 'urn:ietf:params:oauth:client-assertion-type:jwt-bearer'
            grant_type == 'client_credentials'
            scope.contains('https://graph.microsoft.com/.default')
            !containsKey('client_secret')
        }
        service.adminStats.authMode == 'clientAssertion'
    }

    def 'startup without a credential logs a notice and no error'() {
        when:
        service.init()

        then:
        tokenRequests.empty
        messages(Level.ERROR).empty
        messages(Level.INFO).count { it.contains('setClientAssertionProvider') } == 1
    }

    def 'startup with a secret still warms the token'() {
        given:
        testConfigService.set('xhEntraClientSecret', 'secret')

        when:
        service.init()

        then:
        tokenRequests*.client_secret == ['secret']
    }

    def 'a provider replaces a configured secret'() {
        given:
        testConfigService.set('xhEntraClientSecret', 'secret')
        service.init()

        when:
        service.setClientAssertionProvider { 'jwt' }

        then:
        tokenRequests.last().client_assertion == 'jwt'
        !tokenRequests.last().containsKey('client_secret')
    }

    def 'a failed provider is logged and called again'() {
        given:
        int calls = 0

        when:
        service.setClientAssertionProvider {
            if (++calls == 1) throw new IllegalStateException('token source is down')
            'jwt'
        }

        then:
        noExceptionThrown()
        tokenRequests.empty
        messages(Level.ERROR).size() == 1

        when:
        service.warmAccessToken()

        then:
        tokenRequests*.client_assertion == ['jwt']
    }

    @Timeout(10)
    def 'registration gives up on a provider that hangs'() {
        given:
        def latch = new CountDownLatch(1)
        service.tokenTimeoutMs = 200

        when:
        service.setClientAssertionProvider { latch.await(); 'jwt' }

        then:
        noExceptionThrown()
        messages(Level.ERROR).size() == 1
        messages(Level.ERROR).first().contains('Timed out')

        cleanup:
        latch.countDown()
    }

    def 'limits how long MSAL waits for the login service when timeoutMs is #timeoutMs'() {
        given:
        testConfigService.set('xhEntraIdConfig', [enabled: true, timeoutMs: timeoutMs])

        when:
        def client = service
            .createMsalClientBuilder('https://login.microsoftonline.com/t', 'id', ClientCredentialFactory.createFromSecret('s'))
            .build()

        then: 'zero means no limit, as it does for Graph requests'
        client.connectTimeoutForDefaultHttpClient() == expected
        client.readTimeoutForDefaultHttpClient() == expected

        where:
        timeoutMs || expected
        1234      || 1234
        0         || 0
        -1        || 0
        null      || 0
    }

    @Timeout(30)
    def 'providers that hang do not block a replacement'() {
        given: 'more hung calls than the JVM common pool has threads'
        def latch = new CountDownLatch(1)
        service.tokenTimeoutMs = 20
        service.setClientAssertionProvider { latch.await(); 'stuck' }
        (ForkJoinPool.commonPoolParallelism + 2).times { service.warmAccessToken() }

        when:
        service.tokenTimeoutMs = 5000
        service.setClientAssertionProvider { 'jwt' }

        then:
        tokenRequests*.client_assertion == ['jwt']

        cleanup:
        latch.countDown()
    }

    def 'an unreadable credential config is logged and does not stop startup'() {
        given:
        testConfigService.remove('xhEntraClientPfx')

        when:
        service.init()

        then:
        noExceptionThrown()
        messages(Level.ERROR).size() == 1
    }

    def 'clearCaches without a credential logs a notice and does not throw'() {
        when:
        service.clearCaches()

        then:
        noExceptionThrown()
        messages(Level.ERROR).empty
        messages(Level.INFO).any { it.contains('setClientAssertionProvider') }
    }

    def 'enabling the service later acquires a token from the provider'() {
        given:
        testConfigService.set('xhEntraIdConfig', [enabled: false])
        service.setClientAssertionProvider { 'jwt' }

        when: 'an admin enables the service, which clears its caches'
        testConfigService.set('xhEntraIdConfig', [enabled: true])
        service.clearCaches()

        then:
        tokenRequests*.client_assertion == ['jwt']
    }

    def 'clearCaches keeps the provider'() {
        given:
        service.setClientAssertionProvider { 'jwt' }

        when:
        service.clearCaches()

        then:
        service.adminStats.authMode == 'clientAssertion'
    }

    def 'a disabled service does not call the provider'() {
        given:
        testConfigService.set('xhEntraIdConfig', [enabled: false])
        int calls = 0

        when:
        service.setClientAssertionProvider { calls++; 'jwt' }

        then:
        calls == 0
        tokenRequests.empty
    }

    def 'a null provider reverts to the secret'() {
        given:
        testConfigService.set('xhEntraClientSecret', 'secret')
        service.setClientAssertionProvider { 'jwt' }

        when:
        service.setClientAssertionProvider(null)

        then:
        tokenRequests.last().client_secret == 'secret'
        !tokenRequests.last().containsKey('client_assertion')
        service.adminStats.authMode == 'clientSecret'
    }

    def 'uses the global Microsoft endpoints by default'() {
        given:
        def config = new EntraIdConfig([:])

        when:
        service.setClientAssertionProvider { 'jwt' }

        then:
        config.graphBaseUrl == 'https://graph.microsoft.com/v1.0'
        service.httpClient.tokenUrls.every { it.startsWith('https://login.microsoftonline.com/00000000-0000-0000-0000-000000000001/') }
        tokenRequests.first().scope.contains('https://graph.microsoft.com/.default')
    }

    def 'requests tokens with a custom login URL and scope'() {
        given:
        testConfigService.set('xhEntraIdConfig', [
            enabled: true,
            loginBaseUrl: loginBaseUrl,
            graphScope: 'https://graph.microsoft.us/.default'
        ])

        when:
        service.setClientAssertionProvider { 'jwt' }

        then:
        service.httpClient.tokenUrls == ['https://login.microsoftonline.us/00000000-0000-0000-0000-000000000001/oauth2/v2.0/token']
        tokenRequests.first().scope.contains('https://graph.microsoft.us/.default')
        !tokenRequests.first().scope.contains('graph.microsoft.com')

        where:
        loginBaseUrl << ['https://login.microsoftonline.us', 'https://login.microsoftonline.us/']
    }

    def 'queries a custom Graph URL and follows its paging links, #label'() {
        given:
        def origin = startGraphServer { String base, HttpExchange ex ->
            ex.requestURI.query.contains('page=2') ?
                [value: [[id: 'g2', displayName: 'Two']]] :
                [value: [[id: 'g1', displayName: 'One']], '@odata.nextLink': "$base/facade/v1.0/groups?page=2".toString()]
        }
        useGraphServer("$origin/facade/v1.0$suffix")

        when:
        def groups = service.findGroups('o')

        then:
        groups*.id == ['g1', 'g2']
        graphRequests*.path == ['/facade/v1.0/groups', '/facade/v1.0/groups']
        graphRequests*.auth.every { it == 'Bearer at' }

        where:
        label                    | suffix
        'without trailing slash' | ''
        'with trailing slash'    | '/'
    }

    def 'refuses a paging link to #label'() {
        given:
        def origin = startGraphServer { String base, HttpExchange ex ->
            [value: [[id: 'g1', displayName: 'One']], '@odata.nextLink': nextLink(base)]
        }
        useGraphServer("$origin/v1.0")

        when:
        service.findGroups('o')

        then:
        def e = thrown(RuntimeException)
        e.message.contains('graphBaseUrl')
        graphRequests.size() == 1

        where:
        label            | nextLink
        'another host'   | { String base -> 'https://graph.microsoft.com/v1.0/groups?page=2' }
        'another port'   | { String base -> 'http://localhost:1/v1.0/groups?page=2' }
        'another scheme' | { String base -> base.replace('http:', 'https:') + '/v1.0/groups?page=2' }
    }

    def 'treats an explicit default port as the same origin'() {
        expect:
        EntraIdService.isSameOrigin(a, b) == expected

        where:
        a                                  | b                                       || expected
        'https://graph.microsoft.com/v1.0' | 'https://graph.microsoft.com:443/v1.0/x' || true
        'https://graph.microsoft.com/v1.0' | 'https://GRAPH.microsoft.com/v1.0/x'     || true
        'https://graph.microsoft.com/v1.0' | 'https://graph.microsoft.com.evil.io/x'  || false
        'https://graph.microsoft.com/v1.0' | '/v1.0/x'                                || false
    }

    //------------------
    // Implementation
    //------------------
    /** Start a local stand-in for Graph. Returns its origin, e.g. `http://localhost:54321`. */
    private String startGraphServer(Closure<Map> handler) {
        graphServer = HttpServer.create(new InetSocketAddress('localhost', 0), 0)
        String origin = "http://localhost:${graphServer.address.port}"
        graphServer.createContext('/') { HttpExchange ex ->
            graphRequests << [path: ex.requestURI.path, auth: ex.requestHeaders.getFirst('Authorization')]
            byte[] body = JsonOutput.toJson(handler(origin, ex)).getBytes('UTF-8')
            ex.responseHeaders.set('Content-Type', 'application/json')
            ex.sendResponseHeaders(200, body.length)
            ex.responseBody.withStream { it.write(body) }
        }
        graphServer.start()
        return origin
    }

    private void useGraphServer(String graphBaseUrl) {
        defineService(TraceContextService) // used by JSONClient
        testConfigService.set('xhEntraIdConfig', [enabled: true, graphBaseUrl: graphBaseUrl])
        service.setClientAssertionProvider { 'jwt' }
    }

    private List<Map<String, String>> getTokenRequests() {
        service.httpClient.tokenRequests
    }

    /** Text of each event logged by the service at the given level. */
    private List<String> messages(Level level) {
        appender.list
            .findAll { it.level == level }
            .collect { ILoggingEvent e ->
                e.markerList.findAll { it instanceof LogSupportMarker }.collectMany { ((LogSupportMarker) it).messages }.join(' | ')
            }
    }
}
