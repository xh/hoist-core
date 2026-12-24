/*
 * This file belongs to Hoist, an application development toolkit
 * developed by Extremely Heavy Industries (www.xh.io | info@xh.io)
 *
 * Copyright © 2026 Extremely Heavy Industries Inc.
 */

package io.xh.hoist.security

import io.xh.hoist.exception.ExternalHttpException
import io.xh.hoist.exception.NotAuthenticatedException
import io.xh.hoist.exception.NotAuthorizedException
import io.xh.hoist.test.HoistSpec
import io.xh.hoist.test.fakes.TestUser
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import org.springframework.mock.web.MockHttpServletRequest
import org.springframework.mock.web.MockHttpServletResponse

/** Tests how {@link BaseAuthenticationService} admits requests by session and as stateless requests. */
class BaseAuthenticationServiceSpec extends HoistSpec {

    @Stateless
    static class OrderApi {}

    static class TestAuthenticationService extends BaseAuthenticationService {
        /** Called with the request, response and this service. */
        Closure hook = { r, res, svc -> }
        int sessionCalls = 0
        int statelessCalls = 0

        TestAuthenticationService() { whitelistURIs.push('/custom/open') }

        protected void completeStatelessAuthentication(HttpServletRequest request, HttpServletResponse response) {
            statelessCalls++
            hook(request, response, this)
        }

        protected boolean completeAuthentication(HttpServletRequest request, HttpServletResponse response) {
            sessionCalls++
            def user = request.getHeader('X-User')
            if (user) setUser(request, new TestUser(user))
            return true
        }
    }

    static class SessionOnlyAuthenticationService extends BaseAuthenticationService {
        protected boolean completeAuthentication(HttpServletRequest request, HttpServletResponse response) { true }
    }

    TestAuthenticationService service = new TestAuthenticationService()
    MockHttpServletResponse response = new MockHttpServletResponse()

    def setup() {
        testUserService.add(new TestUser('alice'), new TestUser('bob'), new TestUser('dave').tap { active = false })
        useService(service)
    }

    //-------------------
    // Stateless requests
    //-------------------
    def 'a stateless request installs the user the hook sets, for that request only, and creates no session'() {
        given:
        service.hook = setUser('bob')
        def req = statelessRequest()

        expect:
        service.allowRequest(req, response)
        identityService.username == 'bob'
        identityService.authUsername == 'bob'
        req.getSession(false) == null
        service.sessionCalls == 0
    }

    def 'a stateless request is refused with #status when the hook #reason'() {
        given:
        service.hook = hook
        def req = statelessRequest()

        expect:
        !service.allowRequest(req, response)
        response.status == status
        response.contentAsString == ''
        identityService.username == null
        service.sessionCalls == 0

        where:
        reason                       | status | hook
        'sets no user'               | 401    | { r, res, svc -> }
        'sets an inactive user'      | 403    | setUser('dave', false)
        'finds credentials invalid'  | 401    | { r, res, svc -> throw new NotAuthenticatedException() }
        'finds they lack scope'      | 403    | { r, res, svc -> throw new NotAuthorizedException() }
        'fails'                      | 500    | { r, res, svc -> throw new IllegalStateException('bug') }
        'cannot reach its provider'  | 500    | { r, res, svc -> throw new ExternalHttpException('down', null) }
    }

    def 'a header the hook sets on a refusal is sent with it'() {
        given:
        service.hook = { r, HttpServletResponse res, svc ->
            res.setHeader('WWW-Authenticate', 'Bearer error="invalid_token"')
            throw new NotAuthenticatedException()
        }

        expect:
        !service.allowRequest(statelessRequest(), response)
        response.status == 401
        response.getHeader('WWW-Authenticate') == 'Bearer error="invalid_token"'
    }

    def 'a whitelisted path on a stateless controller needs no credentials'() {
        given:
        def req = request('/custom/open')
        TestRoutes.routeStateless(req, OrderApi)

        expect:
        service.allowRequest(req, response)
        identityService.username == null
        service.statelessCalls == 0
    }

    def 'an app that does not implement stateless authentication refuses a stateless request with a 500'() {
        given:
        def sessionOnly = new SessionOnlyAuthenticationService()
        useService(sessionOnly)

        expect:
        !sessionOnly.allowRequest(statelessRequest(), response)
        response.status == 500
        identityService.username == null
    }

    //-------------------
    // Other requests
    //-------------------
    def 'other requests authenticate by session, and never reach the stateless hook'() {
        given:
        service.hook = setUser('bob')
        def req = request('/api/orders')
        req.addHeader('X-User', 'alice')
        req.addHeader('Authorization', 'Bearer token')

        expect:
        service.allowRequest(req, response)
        req.getSession(false) != null
        identityService.username == 'alice'
        service.sessionCalls == 1
        service.statelessCalls == 0
    }

    //-------------------
    // Whitelist
    //-------------------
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

    //-------------------
    // Implementation
    //-------------------
    private void useService(BaseAuthenticationService svc) {
        svc.identityService = identityService
        identityService.authenticationService = svc
    }

    /** A hook that sets this user, as an app's would. */
    private static Closure setUser(String username, boolean active = true) {
        { HttpServletRequest r, HttpServletResponse res, BaseAuthenticationService svc ->
            svc.setUser(r, new TestUser(username).tap { it.active = active })
        }
    }

    private MockHttpServletRequest statelessRequest() {
        def req = request('/api/orders')
        TestRoutes.routeStateless(req, OrderApi)
        req
    }

    private MockHttpServletRequest request(String uri, String contextPath = '') {
        new MockHttpServletRequest('GET', uri).tap { it.contextPath = contextPath }
    }

    private int statusFor(String contextPath, String path) {
        def request = new MockHttpServletRequest('GET', contextPath + path),
            response = new MockHttpServletResponse(),
            service = new TestAuthenticationService()
        request.contextPath = contextPath
        useService(service)

        boolean allowed = service.allowRequest(request, response)
        assert allowed == (response.status == 200)
        return response.status
    }
}
