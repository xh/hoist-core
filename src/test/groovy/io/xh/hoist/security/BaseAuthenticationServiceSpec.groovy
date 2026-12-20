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
import io.xh.hoist.user.HoistUser
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import org.springframework.mock.web.MockHttpServletRequest
import org.springframework.mock.web.MockHttpServletResponse

/** Tests how {@link BaseAuthenticationService} admits requests by session and as stateless requests. */
class BaseAuthenticationServiceSpec extends HoistSpec {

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
        List<String> statelessPaths = ['/api', '/data/feed/', '/größe']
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
    // Path matching
    //-------------------
    def 'path #uri is under a stateless path: #expected'() {
        expect:
        service.isStatelessRequest(request(uri)) == expected

        where:
        uri                  | expected
        '/api'               | true
        '/api/'              | true
        '/api/orders/list/1' | true
        '/api/orders/ping'   | true
        '/%61pi/orders'      | true
        '/api;v=1/orders'    | true
        '//api/orders'       | true
        '/data/feed'         | true
        '/data/feed/x'       | true
        '/gr%C3%B6%C3%9Fe'   | true
        '/data'              | false
        '/apiary'            | false
        '/orders/api'        | false
        '/rest/api'          | false
        '/'                  | false
    }

    def 'stateless paths are relative to the context path'() {
        expect:
        service.isStatelessRequest(request('/myApp/api/orders', '/myApp'))
        !service.isStatelessRequest(request('/api/orders', '/api'))
    }

    //-------------------
    // Stateless requests
    //-------------------
    def 'an accepted request installs its user for that request, and creates no session'() {
        given:
        service.hook = { new TestUser('bob') }
        def req = request('/api/orders')

        expect:
        service.allowRequest(req, response)
        identityService.username == 'bob'
        identityService.authUsername == 'bob'
        req.getAttribute(BaseAuthenticationService.STATELESS_REQUEST_ATTR)
        req.getSession(false) == null
        service.sessionCalls == 0
    }

    def 'a stateless request ignores the user of a live session'() {
        given:
        def req = request('/api/orders')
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
        def req = request('/api/orders')
        req.session = sessionFor('alice')
        identityService.installIdentityFromRequest(req)

        expect:
        !service.allowRequest(req, response)
        response.status == status
        response.contentAsString == ''
        identityService.username == null
        !req.getAttribute(BaseAuthenticationService.STATELESS_REQUEST_ATTR)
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

    def 'a whitelisted path under a stateless path still needs the hook to accept it'() {
        given:
        service.statelessPaths = ['/xh']

        expect:
        !service.allowRequest(request('/xh/version'), response)
        response.status == 401
    }

    def 'a path with a dot segment is refused if the app has stateless paths: #uri'() {
        given:
        service.hook = { new TestUser('bob') }
        def req = request(uri)
        req.session = sessionFor('alice')
        identityService.installIdentityFromRequest(req)

        expect:
        !service.allowRequest(req, response)
        response.status == 400

        when:
        service.statelessPaths = []
        identityService.installIdentityFromRequest(req)

        then:
        service.allowRequest(req, new MockHttpServletResponse())

        where:
        uri << ['/open/../api/orders', '/api/../open', '/open/%2e%2e/api', '/open/..;v=1/api', '/./api/orders', '/api/..']
    }

    def 'a path with dots inside a segment is allowed'() {
        given:
        service.hook = { new TestUser('bob') }

        expect:
        service.allowRequest(request('/api/v1..2/file.txt'), response)
    }

    def 'the user of a stateless request cannot be written to a session'() {
        given:
        service.hook = { HttpServletRequest r -> service.setUser(r, new TestUser('bob')); new TestUser('bob') }
        def req = request('/api/orders')

        expect:
        !service.allowRequest(req, response)
        response.status == 500
        req.getSession(false) == null
    }

    def 'admin stats show the stateless paths, for comparison across instances'() {
        expect:
        service.adminStats.statelessPaths == service.statelessPaths
        service.comparableAdminStats.contains('statelessPaths')
    }

    //-------------------
    // Other requests
    //-------------------
    def 'requests outside the stateless paths authenticate by session'() {
        given:
        def req = request('/orders/list')
        req.addHeader('X-User', 'alice')

        expect:
        service.allowRequest(req, response)
        req.getSession(false) != null
        identityService.username == 'alice'
        !req.getAttribute(BaseAuthenticationService.STATELESS_REQUEST_ATTR)
    }

    def 'an app with no stateless paths authenticates every request by session'() {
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
