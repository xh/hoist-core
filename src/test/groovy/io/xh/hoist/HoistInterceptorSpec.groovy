/*
 * This file belongs to Hoist, an application development toolkit
 * developed by Extremely Heavy Industries (www.xh.io | info@xh.io)
 *
 * Copyright © 2026 Extremely Heavy Industries Inc.
 */

package io.xh.hoist

import grails.core.GrailsControllerClass
import grails.testing.web.interceptor.InterceptorUnitTest
import io.xh.hoist.admin.ConfigAdminController
import io.xh.hoist.exception.NotAuthenticatedException
import io.xh.hoist.exception.NotAuthorizedException
import io.xh.hoist.exception.NotFoundException
import io.xh.hoist.security.AccessAll
import io.xh.hoist.security.AccessRequiresRole
import io.xh.hoist.security.TokenAuthentication
import io.xh.hoist.security.TokenOnly
import io.xh.hoist.test.HoistUnitTest
import io.xh.hoist.test.fakes.TestUser
import io.xh.hoist.user.HoistIdentity
import org.grails.core.DefaultGrailsControllerClass
import spock.lang.Specification

import static org.grails.web.util.GrailsApplicationAttributes.GRAILS_CONTROLLER_CLASS

/** Tests the {@link TokenOnly} check, role checks and WebSocket handling of {@link HoistInterceptor}. */
class HoistInterceptorSpec extends Specification implements InterceptorUnitTest<HoistInterceptor>, HoistUnitTest {

    @TokenOnly
    @AccessAll
    static class TokenApi {
        def list() {}

        @AccessRequiresRole('ADMIN')
        def admin() {}
    }

    static class InheritedTokenApi extends TokenApi {}

    @AccessAll
    static class SessionApi {
        def list() {}
    }

    def setup() {
        interceptor.identityService = identityService
    }

    def 'a token-only controller refuses a request with no accepted token, via #uri #headers'() {
        given:
        loginAs('alice')
        route(controller, 'list', uri)
        headers.each { k, v -> request.addHeader(k, v) }

        when:
        interceptor.before()

        then:
        thrown(NotAuthenticatedException)

        where:
        controller        | uri                    | headers
        TokenApi          | '/token/list'          | [:]
        TokenApi          | '/token/list/ping'     | [:]
        TokenApi          | '/rest/token'          | [:]
        TokenApi          | '/token/list'          | [upgrade: 'websocket']
        InheritedTokenApi | '/inheritedToken/list' | [:]
    }

    def 'a token-only controller refuses a request with no user and no token'() {
        given:
        route(TokenApi, 'list', '/token/list/ping')

        when:
        interceptor.before()

        then:
        thrown(NotAuthenticatedException)
    }

    def 'a token-only controller admits an accepted token, subject to its access annotations'() {
        given:
        loginAs('bob')
        markRequest()

        when:
        route(TokenApi, 'list', '/api/list')

        then:
        interceptor.before()

        when:
        route(TokenApi, 'admin', '/api/admin')
        interceptor.before()

        then:
        thrown(NotAuthorizedException)
    }

    def 'other controllers need no token'() {
        given:
        loginAs('alice')
        route(SessionApi, 'list', '/session/list')

        expect:
        interceptor.before()
    }

    def 'a handshake with no controller passes only with an accepted token'() {
        given:
        request.requestURI = '/api/socket'
        request.addHeader('upgrade', 'websocket')

        when:
        interceptor.before()

        then:
        thrown(NotFoundException)

        when:
        markRequest()

        then:
        interceptor.before()
    }

    def 'the Hoist WebSocket handshake needs no token'() {
        given:
        request.requestURI = '/xhWebSocket'
        request.addHeader('upgrade', 'websocket')

        expect:
        interceptor.before()
    }

    def 'role check runs for a controller at #uri, even with the Upgrade header'() {
        given:
        loginAs(new TestUser('bob'))
        mapToController(contextPath, uri)
        request.addHeader('Upgrade', 'websocket')

        when:
        interceptor.before()

        then:
        thrown(NotAuthorizedException)

        when:
        loginAs(new TestUser('admin', ['HOIST_ADMIN_READER']))

        then:
        interceptor.before()

        where:
        contextPath | uri
        ''          | '/orders/list/xhWebSocket'
        '/app'      | '/app/orders/list/xhWebSocket'
        ''          | '/actuator/..;/configAdmin/lookupData'
    }

    def 'WebSocket handshake at #uri passes'() {
        given:
        mapToNoController(contextPath, uri)
        request.addHeader('Upgrade', 'websocket')

        expect:
        interceptor.before()

        where:
        contextPath | uri
        ''          | '/xhWebSocket'
        '/app'      | '/app/xhWebSocket'
    }

    def 'request at the WebSocket path without the Upgrade header is not found'() {
        given:
        mapToNoController('', '/xhWebSocket')

        when:
        interceptor.before()

        then:
        thrown(NotFoundException)
    }

    def 'actuator request passes'() {
        given:
        mapToNoController('', '/actuator/health')

        expect:
        interceptor.before()
    }

    //-------------------
    // Implementation
    //-------------------
    private void route(Class controller, String action, String uri) {
        request.requestURI = uri
        request.setAttribute(GRAILS_CONTROLLER_CLASS, Stub(GrailsControllerClass) { getClazz() >> controller })
        webRequest.actionName = action
    }

    private void markRequest() {
        new TokenAuthentication(new HoistIdentity('bob', 'bob'), [:]).markRequest(request)
    }

    private void mapToController(String contextPath, String uri) {
        mapToNoController(contextPath, uri)
        request.setAttribute(GRAILS_CONTROLLER_CLASS, new DefaultGrailsControllerClass(ConfigAdminController))
        webRequest.controllerName = 'configAdmin'
        webRequest.actionName = 'lookupData'
    }

    private void mapToNoController(String contextPath, String uri) {
        request.contextPath = contextPath
        request.requestURI = uri
    }
}
