/*
 * This file belongs to Hoist, an application development toolkit
 * developed by Extremely Heavy Industries (www.xh.io | info@xh.io)
 *
 * Copyright © 2026 Extremely Heavy Industries Inc.
 */

package io.xh.hoist

import grails.testing.web.interceptor.InterceptorUnitTest
import io.xh.hoist.admin.ConfigAdminController
import io.xh.hoist.exception.NotAuthorizedException
import io.xh.hoist.exception.NotFoundException
import io.xh.hoist.test.HoistUnitTest
import io.xh.hoist.test.fakes.TestUser
import io.xh.hoist.websocket.HoistWebSocketConfigurer
import org.grails.core.DefaultGrailsControllerClass
import spock.lang.Specification

import static org.grails.web.util.GrailsApplicationAttributes.GRAILS_CONTROLLER_CLASS

class HoistInterceptorSpec extends Specification implements InterceptorUnitTest<HoistInterceptor>, HoistUnitTest {

    def setup() {
        loginAs(new TestUser('bob'))
    }

    def 'role check runs for a controller at #uri, even with the Upgrade header'() {
        given:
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
