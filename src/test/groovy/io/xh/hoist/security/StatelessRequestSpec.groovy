/*
 * This file belongs to Hoist, an application development toolkit
 * developed by Extremely Heavy Industries (www.xh.io | info@xh.io)
 *
 * Copyright © 2026 Extremely Heavy Industries Inc.
 */

package io.xh.hoist.security

import grails.web.mapping.cors.GrailsCorsConfiguration
import grails.web.mapping.cors.GrailsCorsFilter
import io.xh.hoist.HoistFilter
import io.xh.hoist.cluster.ClusterService
import io.xh.hoist.cluster.InstanceState
import io.xh.hoist.exception.NotAuthenticatedException
import io.xh.hoist.telemetry.trace.TraceContextService
import io.xh.hoist.test.HoistSpec
import io.xh.hoist.test.fakes.TestUser
import io.xh.hoist.util.Utils
import jakarta.servlet.http.HttpServlet
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import org.springframework.boot.tomcat.servlet.TomcatServletWebServerFactory
import org.springframework.boot.web.server.WebServer
import org.springframework.boot.web.servlet.FilterRegistrationBean
import org.springframework.boot.web.servlet.ServletRegistrationBean

import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse

/**
 * Tests stateless requests end to end, over an embedded Tomcat on a free port, with the real
 * `HoistFilter`. `/api` and `/orderApi` map to a stateless controller, which accepts the bearer
 * token `good` as user `bob`. `/open` authenticates by session, from an `X-User` header.
 */
class StatelessRequestSpec extends HoistSpec {

    @Stateless
    static class OrderApi {}

    static class AuthService extends BaseAuthenticationService {
        protected void completeStatelessAuthentication(HttpServletRequest request, HttpServletResponse response) {
            if (request.getHeader('Authorization') != 'Bearer good') throw new NotAuthenticatedException()
            request.setAttribute('clientId', 'client1')
            setUser(request, Utils.userService.find('bob'))
        }

        protected boolean completeAuthentication(HttpServletRequest request, HttpServletResponse response) {
            def user = request.getHeader('X-User')
            if (user) setUser(request, Utils.userService.find(user))
            return true
        }
    }

    static class WhoAmIServlet extends HttpServlet {
        protected void doGet(HttpServletRequest request, HttpServletResponse response) {
            response.writer << "${Utils.identityService.username}|${request.getAttribute('clientId')}"
        }
    }

    InstanceState priorState
    WebServer server
    HttpClient http = HttpClient.newHttpClient()

    def setup() {
        priorState = ClusterService.instanceState
        ClusterService.instanceState = InstanceState.RUNNING
        testUserService.add(new TestUser('bob'), new TestUser('alice'))
        defineService(TraceContextService)

        def authService = new AuthService(identityService: identityService)
        identityService.authenticationService = authService
        registerBean('authenticationService', authService)
        TestRoutes.useStatelessControllers(OrderApi)
        TestRoutes.use(TestRoutes.mappings { String uri ->
            uri.startsWith('/api/') || uri.startsWith('/orderApi/') ? OrderApi : null
        })
        start()
    }

    def cleanup() {
        server?.stop()
        http.shutdownNow()
        ClusterService.instanceState = priorState
    }

    def 'a request to a stateless controller is served as its user, and creates no session'() {
        when:
        def ret = get('/api/whoami', [Authorization: 'Bearer good'])

        then:
        ret.statusCode() == 200
        ret.body() == 'bob|client1'
        !ret.headers().firstValue('Set-Cookie').present
    }

    def 'a live session neither admits nor identifies a request to a stateless controller'() {
        given:
        def login = get('/open/whoami', ['X-User': 'alice'])
        def cookie = login.headers().firstValue('Set-Cookie').get().tokenize(';').first()

        expect:
        login.body() == 'alice|null'
        get('/open/whoami', [Cookie: cookie]).body() == 'alice|null'
        get('/api/whoami', [Cookie: cookie]).statusCode() == 401
        get('/%61pi/whoami', [Cookie: cookie]).statusCode() == 401
        get('/orderApi/whoami', [Cookie: cookie]).statusCode() == 401
        get('/orderApi/whoami', [Authorization: 'Bearer good']).body() == 'bob|client1'
        get('/api/whoami', [Cookie: cookie, Authorization: 'Bearer bad']).statusCode() == 401
        get('/api/whoami', [Cookie: cookie, Authorization: 'Bearer good']).body() == 'bob|client1'

        and: 'the session is unchanged'
        get('/open/whoami', [Cookie: cookie]).body() == 'alice|null'
    }

    def 'a bearer token to any other controller takes the session path'() {
        expect:
        get('/open/whoami', [Authorization: 'Bearer good']).statusCode() == 401
        get('/open/whoami', [Authorization: 'Bearer good', 'X-User': 'alice']).body() == 'alice|null'
    }

    def 'a CORS preflight to a stateless controller needs no credentials, and a refusal carries CORS headers'() {
        given:
        def preflight = [
            Origin: 'https://other.example.com',
            'Access-Control-Request-Method': 'GET',
            'Access-Control-Request-Headers': 'authorization'
        ]

        expect:
        def allowed = send('OPTIONS', '/api/whoami', preflight)
        allowed.statusCode() == 200
        allowOrigin(allowed) == 'https://other.example.com'

        and:
        def refused = get('/api/whoami', [Origin: 'https://other.example.com'])
        refused.statusCode() == 401
        allowOrigin(refused) == 'https://other.example.com'
    }

    //-------------------
    // Implementation
    //-------------------
    private void start() {
        def factory = new TomcatServletWebServerFactory(0)
        server = factory.getWebServer(
            corsFilter(),
            new FilterRegistrationBean(new HoistFilter()),
            new ServletRegistrationBean(new WhoAmIServlet(), '/api/whoami', '/orderApi/whoami', '/open/whoami')
        )
        server.start()
    }

    private void registerBean(String name, Object bean) {
        def beanFactory = applicationContext.beanFactory
        if (beanFactory.containsSingleton(name)) beanFactory.destroySingleton(name)
        beanFactory.registerSingleton(name, bean)
    }

    // As Grails configures CORS by default. Grails runs it ahead of HoistFilter.
    private FilterRegistrationBean corsFilter() {
        def config = new GrailsCorsConfiguration(enabled: true)
        config.allowCredentials = true
        config.allowedOriginPatterns = ['*']
        new FilterRegistrationBean(new GrailsCorsFilter(config))
    }

    private String allowOrigin(HttpResponse ret) {
        ret.headers().firstValue('Access-Control-Allow-Origin').orElse(null)
    }

    private HttpResponse<String> get(String path, Map<String, String> headers = [:]) { send('GET', path, headers) }

    private HttpResponse<String> send(String method, String path, Map<String, String> headers) {
        def req = HttpRequest.newBuilder(URI.create("http://localhost:$server.port$path"))
            .method(method, HttpRequest.BodyPublishers.noBody())
        headers.each { k, v -> req.header(k, v) }
        http.send(req.build(), HttpResponse.BodyHandlers.ofString())
    }
}
