/*
 * This file belongs to Hoist, an application development toolkit
 * developed by Extremely Heavy Industries (www.xh.io | info@xh.io)
 *
 * Copyright © 2026 Extremely Heavy Industries Inc.
 */

package io.xh.hoist.security

import io.xh.hoist.test.HoistSpec
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import org.springframework.mock.web.MockHttpServletRequest
import org.springframework.mock.web.MockHttpServletResponse

class BaseAuthenticationServiceSpec extends HoistSpec {

    TestAuthenticationService service

    def setup() {
        service = new TestAuthenticationService(identityService: identityService)
    }

    def 'requests for #path below context path "#contextPath" need no user'() {
        expect:
        statusFor(contextPath, path) == 200

        where:
        [contextPath, path] << [
            ['', '/app', '/xh'],
            ['/ping', '/xh/login', '/xh/logout', '/xh/ping', '/xh/version', '/xh/authConfig', '/custom/open']
        ].combinations()
    }

    def 'requests for #path below context path "#contextPath" need a user'() {
        expect:
        statusFor(contextPath, path) == 401

        where:
        [contextPath, path] << [
            ['', '/app', '/ping', '/xh'],
            ['/orders/list', '/orders/list/ping', '/foo/xh/login', '/proxy/x/ping', '/x/custom/open', '/xh/pings']
        ].combinations()
    }

    private int statusFor(String contextPath, String path) {
        def request = new MockHttpServletRequest('GET', contextPath + path),
            response = new MockHttpServletResponse()
        request.contextPath = contextPath

        boolean allowed = service.allowRequest(request, response)
        assert allowed == (response.status == 200)
        return response.status
    }

    static class TestAuthenticationService extends BaseAuthenticationService {
        TestAuthenticationService() { whitelistURIs.push('/custom/open') }

        protected boolean completeAuthentication(HttpServletRequest request, HttpServletResponse response) { true }
    }
}
