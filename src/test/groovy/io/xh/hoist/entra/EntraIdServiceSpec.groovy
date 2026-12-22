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
import com.microsoft.aad.msal4j.ConfidentialClientApplication
import com.microsoft.aad.msal4j.HttpMethod
import com.microsoft.aad.msal4j.HttpRequest
import com.microsoft.aad.msal4j.HttpResponse
import com.microsoft.aad.msal4j.IClientCredential
import com.microsoft.aad.msal4j.IConfidentialClientApplication
import com.microsoft.aad.msal4j.IHttpClient
import grails.testing.services.ServiceUnitTest
import io.xh.hoist.config.AppConfig
import io.xh.hoist.log.LogSupportMarker
import io.xh.hoist.test.HoistUnitTest
import org.slf4j.LoggerFactory
import spock.lang.Specification

/**
 * Tests how {@link EntraIdService} selects a credential and requests Graph access tokens. MSAL runs
 * for real against a stub HTTP client, so assertions cover the token request that Entra would get.
 */
class EntraIdServiceSpec extends Specification implements ServiceUnitTest<EntraIdServiceSpec.StubbedEntraIdService>, HoistUnitTest {

    static class StubbedEntraIdService extends EntraIdService {
        final StubHttpClient httpClient = new StubHttpClient()

        protected IConfidentialClientApplication createMsalClient(String tenantId, String clientId, IClientCredential credential) {
            ConfidentialClientApplication
                .builder(clientId, credential)
                .authority("https://login.microsoftonline.com/${tenantId}")
                .httpClient(httpClient)
                .build()
        }
    }

    /** Stands in for the Entra login endpoints. Records the decoded form body of each token request. */
    static class StubHttpClient implements IHttpClient {
        final List<Map<String, String>> tokenRequests = [].asSynchronized()

        HttpResponse send(HttpRequest request) {
            def ret = new HttpResponse()
            ret.statusCode(200)
            ret.addHeaders(['Content-Type': ['application/json']])
            if (request.httpMethod() == HttpMethod.POST) {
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

    //------------------
    // Implementation
    //------------------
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
