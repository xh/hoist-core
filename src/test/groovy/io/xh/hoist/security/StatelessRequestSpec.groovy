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
 * `HoistFilter`. A request with an `X-Api-Key` header is stateless, and the key `good` is user `bob`.
 * Any other request authenticates by session, from an `X-User` header.
 */
class StatelessRequestSpec extends HoistSpec {

    static class AuthService extends BaseAuthenticationService {
        protected String authenticateStatelessRequest(HttpServletRequest request) {
            def key = request.getHeader('X-Api-Key')
            if (!key) return null
            if (key != 'good') throw new NotAuthenticatedException()
            request.setAttribute('clientId', 'client1')
            return 'bob'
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
        start()
    }

    def cleanup() {
        server?.stop()
        http.shutdownNow()
        ClusterService.instanceState = priorState
    }

    def 'a stateless request is served as its user, and creates no session'() {
        when:
        def ret = get('/api/whoami', ['X-Api-Key': 'good'])

        then:
        ret.statusCode() == 200
        ret.body() == 'bob|client1'
        !ret.headers().firstValue('Set-Cookie').present
    }

    def 'a stateless request neither uses nor changes a live session'() {
        given:
        def login = get('/open/whoami', ['X-User': 'alice'])
        def cookie = login.headers().firstValue('Set-Cookie').get().tokenize(';').first()

        expect:
        login.body() == 'alice|null'
        get('/api/whoami', [Cookie: cookie, 'X-Api-Key': 'good']).body() == 'bob|client1'
        get('/api/whoami', [Cookie: cookie, 'X-Api-Key': 'bad']).statusCode() == 401

        and: 'the session is unchanged, and serves requests without the key on any path'
        get('/open/whoami', [Cookie: cookie]).body() == 'alice|null'
        get('/api/whoami', [Cookie: cookie]).body() == 'alice|null'
    }

    def 'a CORS preflight needs no credentials, and a refused stateless request carries CORS headers'() {
        given:
        def preflight = [
            Origin: 'https://other.example.com',
            'Access-Control-Request-Method': 'GET',
            'Access-Control-Request-Headers': 'x-api-key'
        ]

        expect:
        def allowed = send('OPTIONS', '/api/whoami', preflight)
        allowed.statusCode() == 200
        allowOrigin(allowed) == 'https://other.example.com'

        and:
        def refused = get('/api/whoami', [Origin: 'https://other.example.com', 'X-Api-Key': 'bad'])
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
            new ServletRegistrationBean(new WhoAmIServlet(), '/api/whoami', '/open/whoami')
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
