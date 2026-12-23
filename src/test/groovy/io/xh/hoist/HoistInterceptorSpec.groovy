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
import io.xh.hoist.security.BaseAuthenticationService
import io.xh.hoist.security.Stateless
import io.xh.hoist.test.HoistUnitTest
import io.xh.hoist.test.fakes.TestUser
import io.xh.hoist.websocket.HoistWebSocketConfigurer
import org.grails.core.DefaultGrailsControllerClass
import spock.lang.Specification

import static org.grails.web.util.GrailsApplicationAttributes.GRAILS_CONTROLLER_CLASS

/** Tests the {@link Stateless} check, role checks and WebSocket handling of {@link HoistInterceptor}. */
class HoistInterceptorSpec extends Specification implements InterceptorUnitTest<HoistInterceptor>, HoistUnitTest {

    @Stateless
    @AccessAll
    static class StatelessApi {
        def list() {}

        @AccessRequiresRole('ADMIN')
        def admin() {}
    }

    static class InheritedStatelessApi extends StatelessApi {}

    @AccessAll
    static class SessionApi {
        def list() {}
    }

    @AccessAll
    static class MixedApi {
        def page() {}

        @Stateless
        def feed() {}
    }

    def setup() {
        interceptor.identityService = identityService
    }

    def 'a stateless controller refuses a request not authenticated as stateless, via #uri #headers'() {
        given:
        loginAs('alice')
        route(controller, 'list', uri)
        headers.each { k, v -> request.addHeader(k, v) }

        when:
        interceptor.before()

        then:
        thrown(NotAuthenticatedException)

        where:
        controller            | uri                        | headers
        StatelessApi          | '/stateless/list'          | [:]
        StatelessApi          | '/stateless/list/ping'     | [:]
        StatelessApi          | '/rest/stateless'          | [:]
        StatelessApi          | '/stateless/list'          | [upgrade: 'websocket']
        InheritedStatelessApi | '/inheritedStateless/list' | [:]
    }

    def 'a stateless controller refuses a request with no user'() {
        given:
        route(StatelessApi, 'list', '/stateless/list/ping')

        when:
        interceptor.before()

        then:
        thrown(NotAuthenticatedException)
    }

    def 'a stateless controller admits a stateless request, subject to its access annotations'() {
        given:
        loginAs('bob')
        request.setAttribute(BaseAuthenticationService.STATELESS_REQUEST_ATTR, true)

        when:
        route(StatelessApi, 'list', '/api/list')

        then:
        interceptor.before()

        when:
        route(StatelessApi, 'admin', '/api/admin')
        interceptor.before()

        then:
        thrown(NotAuthorizedException)
    }

    def 'other controllers accept a session request'() {
        given:
        loginAs('alice')
        route(SessionApi, 'list', '/session/list')

        expect:
        interceptor.before()
    }

    def 'other controllers refuse a stateless request'() {
        given:
        loginAs('bob')
        request.setAttribute(BaseAuthenticationService.STATELESS_REQUEST_ATTR, true)
        route(SessionApi, 'list', '/session/list')

        when:
        interceptor.before()

        then:
        def e = thrown(NotAuthenticatedException)
        e.message.contains('does not accept stateless requests')
    }

    def 'on a controller with a @Stateless action, #action with stateless #stateless is allowed: #expected'() {
        given:
        loginAs('bob')
        if (stateless) request.setAttribute(BaseAuthenticationService.STATELESS_REQUEST_ATTR, true)
        route(MixedApi, action, "/mixed/$action")

        expect:
        allowed(interceptor) == expected

        where:
        action | stateless | expected
        'feed' | true      | true
        'feed' | false     | false
        'page' | false     | true
        'page' | true      | false
    }

    def 'the Hoist WebSocket handshake passes'() {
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

    def 'handshake to an app endpoint at #uri passes'() {
        given:
        HoistWebSocketConfigurer.endpointPaths << '/api/socket'
        mapToNoController(contextPath, uri)
        request.addHeader('Upgrade', 'WebSocket')

        expect:
        interceptor.before()

        cleanup:
        HoistWebSocketConfigurer.endpointPaths.remove('/api/socket')

        where:
        contextPath | uri
        ''          | '/api/socket'
        '/app'      | '/app/api/socket'
    }

    def 'handshake at #uri, which is not an app endpoint, is not found'() {
        given:
        HoistWebSocketConfigurer.endpointPaths << '/api/socket'
        mapToNoController('', uri)
        request.addHeader('Upgrade', 'websocket')

        when:
        interceptor.before()

        then:
        thrown(NotFoundException)

        cleanup:
        HoistWebSocketConfigurer.endpointPaths.remove('/api/socket')

        where:
        uri << ['/api/other', '/x/api/socket']
    }

    def 'role check runs for a controller at an app endpoint path, even with the Upgrade header'() {
        given:
        HoistWebSocketConfigurer.endpointPaths << '/api/socket'
        mapToController('', '/api/socket')
        request.addHeader('Upgrade', 'websocket')

        when:
        interceptor.before()

        then:
        thrown(NotAuthorizedException)

        cleanup:
        HoistWebSocketConfigurer.endpointPaths.remove('/api/socket')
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
    private static boolean allowed(HoistInterceptor interceptor) {
        try {
            interceptor.before()
        } catch (NotAuthenticatedException ignored) {
            false
        }
    }

    private void route(Class controller, String action, String uri) {
        request.requestURI = uri
        request.setAttribute(GRAILS_CONTROLLER_CLASS, Stub(GrailsControllerClass) { getClazz() >> controller })
        webRequest.actionName = action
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
