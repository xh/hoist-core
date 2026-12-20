/*
 * This file belongs to Hoist, an application development toolkit
 * developed by Extremely Heavy Industries (www.xh.io | info@xh.io)
 *
 * Copyright © 2026 Extremely Heavy Industries Inc.
 */

package io.xh.hoist.security

import io.xh.hoist.HoistRoute
import io.xh.hoist.exception.ExternalHttpException
import io.xh.hoist.exception.NotAuthenticatedException
import io.xh.hoist.exception.NotAuthorizedException
import io.xh.hoist.test.HoistSpec
import io.xh.hoist.test.fakes.TestUser
import io.xh.hoist.user.HoistUser
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import org.springframework.mock.web.MockHttpServletRequest
import org.springframework.mock.web.MockHttpServletResponse

import static io.xh.hoist.TestRoutes.route

/** Tests how {@link BaseAuthenticationService} admits requests by session and as stateless requests. */
class BaseAuthenticationServiceSpec extends HoistSpec {

    @Stateless
    static class OrderApi {}

    static class Orders {}

    static class SessionOnlyAuthenticationService extends BaseAuthenticationService {
        int sessionCalls = 0

        protected boolean completeAuthentication(HttpServletRequest request, HttpServletResponse response) {
            sessionCalls++
            def user = request.getHeader('X-User')
            if (user) setUser(request, new TestUser(user))
            return true
        }
    }

    static class StatelessAuthenticationService extends SessionOnlyAuthenticationService {
        Closure<HoistUser> hook = { null }

        protected HoistUser authenticateStatelessRequest(HttpServletRequest request) { hook(request) }
    }

    static class WhitelistAuthenticationService extends SessionOnlyAuthenticationService {
        WhitelistAuthenticationService() { whitelistURIs.push('/custom/open') }
    }

    StatelessAuthenticationService service = new StatelessAuthenticationService()
    MockHttpServletResponse response = new MockHttpServletResponse()

    def setup() {
        testUserService.add(new TestUser('alice'), new TestUser('bob'))
        useService(service)
    }

    //-------------------
    // Stateless requests
    //-------------------
    def 'an accepted request installs its user for that request, and creates no session'() {
        given:
        service.hook = { new TestUser('bob') }
        def req = statelessRequest()

        expect:
        service.allowRequest(req, response)
        identityService.username == 'bob'
        identityService.authUsername == 'bob'
        HoistRoute.isStateless(req)
        req.getSession(false) == null
        service.sessionCalls == 0
    }

    def 'a stateless request ignores the user of a live session'() {
        given:
        def req = statelessRequest()
        def session = sessionFor('alice')
        req.session = session

        when:
        String userInHook = 'unset'
        service.hook = { userInHook = identityService.username; new TestUser('bob') }
        identityService.installIdentityFromRequest(req)
        def allowed = service.allowRequest(req, response)

        then:
        allowed
        userInHook == null
        identityService.username == 'bob'

        and: 'the session keeps its own user'
        session.getAttribute('xhIdentity').username == 'alice'
    }

    def 'a stateless request is refused with #status when the hook #reason, despite a live session'() {
        given:
        service.hook = hook
        def req = statelessRequest()
        req.session = sessionFor('alice')
        identityService.installIdentityFromRequest(req)

        expect:
        !service.allowRequest(req, response)
        response.status == status
        response.contentAsString == ''
        identityService.username == null
        service.sessionCalls == 0

        where:
        reason                       | status | hook
        'returns no user'            | 401    | { null }
        'returns an inactive user'   | 403    | { new TestUser('bob').tap { active = false } }
        'returns an unknown user'    | 401    | { new TestUser('carol') }
        'finds credentials invalid'  | 401    | { throw new NotAuthenticatedException() }
        'finds they lack scope'      | 403   | { throw new NotAuthorizedException() }
        'fails'                      | 500    | { throw new IllegalStateException('bug') }
        'cannot reach its provider'  | 500    | { throw new ExternalHttpException('down', null) }
    }

    def 'a whitelisted path routed to a stateless controller still needs the hook to accept it'() {
        given:
        def req = request('/xh/version')
        route(req, OrderApi)

        expect:
        !service.allowRequest(req, response)
        response.status == 401
    }

    def 'the user of a stateless request cannot be written to a session'() {
        given:
        service.hook = { HttpServletRequest r -> service.setUser(r, new TestUser('bob')); new TestUser('bob') }
        def req = statelessRequest()

        expect:
        !service.allowRequest(req, response)
        response.status == 500
        req.getSession(false) == null
    }

    //-------------------
    // Other requests
    //-------------------
    def 'requests to other controllers authenticate by session'() {
        given:
        def req = request('/orders/list')
        route(req, Orders, 'list')
        req.addHeader('X-User', 'alice')

        expect:
        service.allowRequest(req, response)
        req.getSession(false) != null
        identityService.username == 'alice'
        !HoistRoute.isStateless(req)
    }

    def 'a request with no route authenticates by session'() {
        given:
        def sessionOnly = new SessionOnlyAuthenticationService()
        useService(sessionOnly)
        def req = request('/api/orders')

        expect:
        !sessionOnly.allowRequest(req, response)
        response.status == 401
        sessionOnly.sessionCalls == 1
        sessionOnly.allowRequest(request('/xh/version'), response)

        when:
        req.session = sessionFor('alice')
        identityService.installIdentityFromRequest(req)

        then:
        sessionOnly.allowRequest(req, response)
        identityService.username == 'alice'
        sessionOnly.sessionCalls == 1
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

    private MockHttpServletRequest request(String uri, String contextPath = '') {
        new MockHttpServletRequest('GET', uri).tap { it.contextPath = contextPath }
    }

    private MockHttpServletRequest statelessRequest() {
        def req = request('/api/orders')
        route(req, OrderApi, 'list')
        return req
    }

    private sessionFor(String username) {
        def req = request('/login')
        identityService.noteUserAuthenticated(req, new TestUser(username))
        identityService.installThreadIdentity(null)
        req.session
    }

    private int statusFor(String contextPath, String path) {
        def request = new MockHttpServletRequest('GET', contextPath + path),
            response = new MockHttpServletResponse(),
            service = new WhitelistAuthenticationService()
        request.contextPath = contextPath
        useService(service)

        boolean allowed = service.allowRequest(request, response)
        assert allowed == (response.status == 200)
        return response.status
    }
}
