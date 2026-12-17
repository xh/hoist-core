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
