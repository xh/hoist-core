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
import spock.util.concurrent.PollingConditions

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
                tokenRequests << parseParams(request.body())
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
        service.httpClient.tokenUrls == ['https://login.microsoftonline.com/00000000-0000-0000-0000-000000000001/oauth2/v2.0/token']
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

    def 'a provider takes over from a configured secret, and removing it reverts to the secret'() {
        given:
        testConfigService.set('xhEntraClientSecret', 'secret')

        when:
        service.init()
        service.setClientAssertionProvider { 'jwt' }
        service.setClientAssertionProvider(null)

        then:
        tokenRequests*.client_secret == ['secret', null, 'secret']
        tokenRequests*.client_assertion == [null, 'jwt', null]
        service.adminStats.authMode == 'clientSecret'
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

    @Timeout(30)
    def 'a provider that hangs times out, and does not block its replacement'() {
        given: 'more hung calls than the JVM common pool, which MSAL uses by default, has threads'
        def latch = new CountDownLatch(1),
            hungCalls = ForkJoinPool.commonPoolParallelism + 2
        service.tokenTimeoutMs = 20

        when:
        hungCalls.times { service.setClientAssertionProvider { latch.await(); 'stuck' } }

        then:
        messages(Level.ERROR).count { it.contains('Timed out') } == hungCalls

        when:
        service.tokenTimeoutMs = 5000
        service.setClientAssertionProvider { 'jwt' }

        then:
        tokenRequests*.client_assertion == ['jwt']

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
        -1        || 0
        null      || 0
    }

    def 'a provider registered while disabled is used once an admin enables the service'() {
        given:
        testConfigService.set('xhEntraIdConfig', [enabled: false])

        when:
        service.setClientAssertionProvider { 'jwt' }

        then:
        tokenRequests.empty

        when: 'the config change clears caches'
        testConfigService.set('xhEntraIdConfig', [enabled: true])
        service.clearCaches()

        then:
        new PollingConditions(timeout: 5).eventually {
            assert tokenRequests*.client_assertion == ['jwt']
        }
    }

    def 'requests tokens with a custom login URL and scope'() {
        given:
        testConfigService.set('xhEntraIdConfig', [
            enabled: true,
            loginBaseUrl: 'https://login.microsoftonline.us/',
            graphScope: 'https://graph.microsoft.us/.default'
        ])

        when:
        service.setClientAssertionProvider { 'jwt' }

        then:
        service.httpClient.tokenUrls == ['https://login.microsoftonline.us/00000000-0000-0000-0000-000000000001/oauth2/v2.0/token']
        tokenRequests.first().scope.contains('https://graph.microsoft.us/.default')
    }

    def 'queries a custom Graph URL and follows its paging links'() {
        given:
        def origin = startGraphServer { String base, HttpExchange ex ->
            ex.requestURI.query.contains('page=2') ?
                [value: [[id: 'g2']]] :
                [value: [[id: 'g1']], '@odata.nextLink': "$base/facade/v1.0/groups?page=2".toString()]
        }
        useGraphServer("$origin/facade/v1.0/")

        when:
        def groups = service.findGroups('o')

        then:
        groups*.id == ['g1', 'g2']
        graphRequests*.path == ['/facade/v1.0/groups', '/facade/v1.0/groups']
        graphRequests*.auth == ['Bearer at', 'Bearer at']
    }

    def 'refuses a paging link that leaves the configured Graph host'() {
        given:
        def origin = startGraphServer { String base, HttpExchange ex ->
            [value: [[id: 'g1']], '@odata.nextLink': 'https://graph.microsoft.com/v1.0/groups?page=2']
        }
        useGraphServer("$origin/v1.0")

        when:
        service.findGroups('o')

        then:
        def e = thrown(RuntimeException)
        e.message.contains('Refused a Graph paging link')
    }

    def 'isSameOrigin is #expected for #url'() {
        expect:
        EntraIdService.isSameOrigin('https://graph.microsoft.com/v1.0', url) == expected

        where:
        url                                     || expected
        'https://graph.microsoft.com:443/v1.0/' || true
        'https://graph.microsoft.com:8443/v1.0' || false
        'http://graph.microsoft.com/v1.0'       || false
        'https://graph.microsoft.com.evil.io/'  || false
        '/v1.0/groups'                          || false
    }

    def 'maps an on-prem group to its Entra object, and caches it for later lookups'() {
        given:
        def id = '00000000-0000-0000-0000-00000000000a'
        useGraphServer(startGraphServer { String base, HttpExchange ex ->
            [value: [[id: id, onPremisesSamAccountName: "Ops'Team", onPremisesNetBiosName: 'CORP', onPremisesSyncEnabled: true]]]
        })

        when:
        def group = service.findGroupByField('onPremisesSamAccountName', "Ops'Team")

        then:
        group.id == id
        group.formatForJSON().subMap('onPremisesNetBiosName', 'onPremisesSyncEnabled') == [onPremisesNetBiosName: 'CORP', onPremisesSyncEnabled: true]
        with(graphRequests.first()) {
            path == '/groups'
            params['$filter'] == "onPremisesSamAccountName eq 'Ops''Team'"
            params['$select'].split(',').contains('onPremisesNetBiosName')
            params['$count'] == 'true'
            consistency == 'eventual'
        }

        when:
        service.findGroupsByField('onPremisesSamAccountName', "Ops'Team")
        service.lookupGroup(id)

        then:
        graphRequests.size() == 1
    }

    def 'findGroupByField returns null for no match and refuses an ambiguous one'() {
        given:
        def matches = []
        useGraphServer(startGraphServer { String base, HttpExchange ex -> [value: matches] })

        expect:
        service.findGroupByField('onPremisesSamAccountName', 'none') == null

        when: 'two synced domains use the same account name'
        matches = [[id: 'g1'], [id: 'g2']]
        service.findGroupByField('onPremisesSamAccountName', 'admins')

        then:
        thrown(RuntimeException)
    }

    def 'findGroupsByField rejects a field that Graph cannot filter on'() {
        when:
        service.findGroupsByField('onPremisesNetBiosName', 'CORP')

        then:
        def e = thrown(RuntimeException)
        e.message.contains('Invalid EntraGroup field')
    }

    def 'searches users by partial name, mail or UPN, with escaped input'() {
        given:
        useGraphServer(startGraphServer { String base, HttpExchange ex ->
            [value: [[id: 'u1', companyName: 'Acme', state: 'NY', userType: 'Guest']]]
        })

        when:
        def users = service.searchUsers('jo"e', maxResults: 10, enabledOnly: enabledOnly, filter: filter)

        then:
        users.first().formatForJSON().subMap('companyName', 'state', 'userType') == [companyName: 'Acme', state: 'NY', userType: 'Guest']
        with(graphRequests.first()) {
            path == '/users'
            params['$search'] == '"displayName:jo\\"e" OR "mail:jo\\"e" OR "userPrincipalName:jo\\"e"'
            params['$filter'] == expected
            params['$select'].split(',').toList().containsAll(['companyName', 'state', 'userType'])
            params['$top'] == '10'
            consistency == 'eventual'
        }

        where:
        enabledOnly | filter                          || expected
        false       | null                            || null
        true        | null                            || 'accountEnabled eq true'
        false       | "state eq 'NY'"                 || "(state eq 'NY')"
        true        | "state eq 'NY' or mail ne null" || "accountEnabled eq true and (state eq 'NY' or mail ne null)"
    }

    def 'user search pages only until it reaches the result cap'() {
        given: 'a server that always has another page'
        useGraphServer(startGraphServer { String base, HttpExchange ex ->
            [value: [[id: 'a'], [id: 'b']], '@odata.nextLink': "$base/users?page=next".toString()]
        })

        expect:
        service.searchUsers('jo', maxResults: 3).size() == 3
        graphRequests.size() == 2
    }

    def 'user search rejects a result cap below 1'() {
        when:
        service.searchUsers('jo', maxResults: 0)

        then:
        def e = thrown(RuntimeException)
        e.message.contains('maxResults')
    }

    def 'user search returns nothing for blank input, without a query'() {
        given:
        useGraphServer(startGraphServer { String base, HttpExchange ex -> [value: [[id: 'a']]] })

        expect:
        service.searchUsers(' ') == []
        graphRequests.empty
    }

    def 'a group ID that is not a GUID does not block other groups, even in strict mode'() {
        given: 'a role that still holds an LDAP DN'
        def id = '00000000-0000-0000-0000-00000000000a'
        def dn = 'CN=Ops,DC=corp'
        useGraphServer(startGraphServer { String base, HttpExchange ex ->
            ex.requestURI.path.endsWith('/microsoft.graph.user') ?
                [value: [[id: 'u1', userPrincipalName: 'jdoe@example.com']]] :
                [id: id, displayName: 'Ops']
        })

        when:
        def users = service.loadUsersForDirectoryGroups([id, dn] as Set, true)
        def groups = service.describeDirectoryGroups([id, dn] as Set)

        then:
        users[id].value == ['jdoe@example.com'] as Set
        users[dn].error.contains('expected the group\'s object ID')
        groups[id].value.displayName == 'Ops'
        groups[dn].error == users[dn].error
    }

    //------------------
    // Implementation
    //------------------
    /** Start a local stand-in for Graph. Returns its origin, e.g. `http://localhost:54321`. */
    private String startGraphServer(Closure<Map> handler) {
        graphServer = HttpServer.create(new InetSocketAddress('localhost', 0), 0)
        String origin = "http://localhost:${graphServer.address.port}"
        graphServer.createContext('/') { HttpExchange ex ->
            graphRequests << [
                path: ex.requestURI.path,
                params: parseParams(ex.requestURI.rawQuery),
                auth: ex.requestHeaders.getFirst('Authorization'),
                consistency: ex.requestHeaders.getFirst('ConsistencyLevel')
            ]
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

    /** Decode a form body or query string. */
    private static Map<String, String> parseParams(String encoded) {
        encoded.split('&').collectEntries {
            def (k, v) = it.split('=', 2)
            [URLDecoder.decode(k, 'UTF-8'), URLDecoder.decode(v, 'UTF-8')]
        }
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
