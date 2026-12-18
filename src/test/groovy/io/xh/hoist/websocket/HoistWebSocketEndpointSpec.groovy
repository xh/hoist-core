/*
 * This file belongs to Hoist, an application development toolkit
 * developed by Extremely Heavy Industries (www.xh.io | info@xh.io)
 *
 * Copyright © 2026 Extremely Heavy Industries Inc.
 */

package io.xh.hoist.websocket

import grails.web.mapping.cors.GrailsCorsConfiguration
import grails.web.mapping.cors.GrailsCorsFilter
import io.xh.hoist.HoistFilter
import io.xh.hoist.cluster.ClusterService
import io.xh.hoist.cluster.InstanceState
import io.xh.hoist.configuration.InstanceConfigOverride
import io.xh.hoist.exception.NotAuthenticatedException
import io.xh.hoist.security.BaseAuthenticationService
import io.xh.hoist.telemetry.trace.TraceContextService
import io.xh.hoist.test.HoistSpec
import io.xh.hoist.test.fakes.TestUser
import io.xh.hoist.user.HoistUser
import io.xh.hoist.util.Utils
import jakarta.servlet.http.HttpServlet
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import org.apache.tomcat.websocket.server.WsSci
import org.springframework.boot.tomcat.servlet.TomcatServletWebServerFactory
import org.springframework.boot.web.server.WebServer
import org.springframework.boot.web.servlet.FilterRegistrationBean
import org.springframework.boot.web.servlet.ServletRegistrationBean
import org.springframework.web.context.support.AnnotationConfigWebApplicationContext
import org.springframework.web.servlet.DispatcherServlet
import org.springframework.web.socket.CloseStatus
import org.springframework.web.socket.TextMessage
import org.springframework.web.socket.WebSocketSession
import org.springframework.web.socket.handler.ConcurrentWebSocketSessionDecorator
import org.springframework.web.socket.handler.SessionLimitExceededException
import org.springframework.web.socket.handler.TextWebSocketHandler
import spock.util.concurrent.PollingConditions

import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.net.http.WebSocket
import java.net.http.WebSocketHandshakeException
import java.util.concurrent.BlockingQueue
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CompletionStage
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.ExecutionException
import java.util.concurrent.LinkedBlockingQueue

import static java.util.concurrent.TimeUnit.SECONDS

/**
 * Tests {@link HoistWebSocketEndpoint} and token requests end to end, over an embedded Tomcat on a
 * free port, with the real `HoistFilter` and `HoistWebSocketConfigurer`. `/api` is a token path,
 * which accepts the token `good`. `/open` authenticates by session, from an `X-User` header.
 */
class HoistWebSocketEndpointSpec extends HoistSpec {

    static class AuthService extends BaseAuthenticationService {
        List<String> tokenPaths = ['/api']

        protected HoistUser authenticateToken(HttpServletRequest request) {
            def token = request.getHeader('Authorization') ?:
                request.getHeader('Sec-WebSocket-Protocol')?.tokenize(', ')?.find { it.startsWith('bearer.') }
            if (!token?.endsWith('good')) throw new NotAuthenticatedException()
            request.setAttribute('clientId', 'client1')
            Utils.userService.find('bob')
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

    static class Endpoint implements HoistWebSocketEndpoint {
        String path = '/api/socket'
        List<String> subProtocols = ['test.v1']
        int messageSizeLimitBytes = 200_000
        int bufferSizeLimitBytes = 50_000_000
        int sendTimeLimitMs = 60_000
        TestHandler handler = new TestHandler()
    }

    static class TestHandler extends TextWebSocketHandler {
        BlockingQueue<Map> events = new LinkedBlockingQueue<>()
        List<WebSocketSession> sessions = new CopyOnWriteArrayList<>()
        volatile WebSocketSession session

        void afterConnectionEstablished(WebSocketSession session) {
            this.session = session
            sessions << session
            note('open', session)
        }

        protected void handleTextMessage(WebSocketSession session, TextMessage message) {
            if (message.payload.startsWith('send:')) {
                session.sendMessage(new TextMessage('x' * (message.payload - 'send:').toInteger()))
            } else if (message.payload.startsWith('broadcast:')) {
                def broadcast = new TextMessage('x' * (message.payload - 'broadcast:').toInteger())
                sessions.each { it.sendMessage(broadcast) }
            } else if (message.payload == 'close') {
                session.close(new CloseStatus(4401, 'Expired'))
                note('afterClose', session)
            } else {
                note('message', session, message.payloadLength)
            }
        }

        void afterConnectionClosed(WebSocketSession session, CloseStatus status) { note('closed', session, status.code) }

        private void note(String type, WebSocketSession session, Object data = null) {
            events << [type: type, user: Utils.identityService.user?.username, clientId: session.attributes.clientId, data: data]
        }
    }

    static class Client implements WebSocket.Listener {
        private final StringBuilder partial = new StringBuilder()
        BlockingQueue<String> messages = new LinkedBlockingQueue<>()
        CompletableFuture<Integer> closed = new CompletableFuture<>()
        boolean paused = false
        WebSocket socket

        void onOpen(WebSocket ws) { if (!paused) ws.request(1) }

        CompletionStage<?> onText(WebSocket ws, CharSequence data, boolean last) {
            partial.append(data)
            if (last) {
                messages << partial.toString()
                partial.setLength(0)
            }
            ws.request(1)
            return null
        }

        CompletionStage<?> onClose(WebSocket ws, int code, String reason) { closed.complete(code); null }
        void onError(WebSocket ws, Throwable t) { closed.completeExceptionally(t) }
    }

    AuthService authService
    InstanceConfigOverride instanceConfig = new InstanceConfigOverride()
    Endpoint endpoint = new Endpoint()
    InstanceState priorState
    WebServer server
    HttpClient http = HttpClient.newHttpClient()

    def setup() {
        priorState = ClusterService.instanceState
        ClusterService.instanceState = InstanceState.RUNNING
        testUserService.add(new TestUser('bob'), new TestUser('alice'))
        defineService(TraceContextService)

        authService = new AuthService(identityService: identityService)
        identityService.authenticationService = authService
        if (applicationContext.beanFactory.containsSingleton('authenticationService')) {
            applicationContext.beanFactory.destroySingleton('authenticationService')
        }
        applicationContext.beanFactory.registerSingleton('authenticationService', authService)
    }

    def cleanup() {
        server?.stop()
        http.shutdownNow()
        ClusterService.instanceState = priorState
        instanceConfig.clear()
    }

    //-------------------
    // HTTP
    //-------------------
    def 'an HTTP request under a token path is served as its user, and creates no session'() {
        given:
        start()

        when:
        def ret = get('/api/whoami', [Authorization: 'Bearer good'])

        then:
        ret.statusCode() == 200
        ret.body() == 'bob|client1'
        !ret.headers().firstValue('Set-Cookie').present
    }

    def 'a live session neither admits nor identifies a request under a token path'() {
        given:
        start()
        def login = get('/open/whoami', ['X-User': 'alice']),
            cookie = login.headers().firstValue('Set-Cookie').get().tokenize(';').first()

        expect:
        login.body() == 'alice|null'
        get('/open/whoami', [Cookie: cookie]).body() == 'alice|null'
        get('/api/whoami', [Cookie: cookie]).statusCode() == 401
        get('/%61pi/whoami', [Cookie: cookie]).statusCode() == 401
        get('/open/../api/whoami', [Cookie: cookie]).statusCode() == 400
        get('/api/../open/whoami', [Authorization: 'Bearer good']).statusCode() == 400
        get('/api/whoami', [Cookie: cookie, Authorization: 'Bearer bad']).statusCode() == 401
        get('/api/whoami', [Cookie: cookie, Authorization: 'Bearer good']).body() == 'bob|client1'

        and: 'the session is unchanged'
        get('/open/whoami', [Cookie: cookie]).body() == 'alice|null'
    }

    //-------------------
    // WebSocket
    //-------------------
    def 'a handshake with a good token opens a socket as its user, for every callback'() {
        given:
        start()

        when:
        def client = connect()

        then:
        client.socket.subprotocol == 'test.v1'
        nextEvent() == [type: 'open', user: 'bob', clientId: 'client1', data: null]

        and: 'the handler gets a concurrent session, with limits that Tomcat also applies'
        def session = endpoint.handler.session as ConcurrentWebSocketSessionDecorator
        session.sendTimeLimit == 60_000
        session.bufferSizeLimit == 50_000_000
        session.delegate.nativeSession.userProperties['org.apache.tomcat.websocket.BLOCKING_SEND_TIMEOUT'] == 60_000L

        when:
        client.socket.sendText('hello', true).get(5, SECONDS)

        then:
        nextEvent() == [type: 'message', user: 'bob', clientId: 'client1', data: 5]

        when:
        client.socket.sendText('close', true).get(5, SECONDS)

        then:
        client.closed.get(5, SECONDS) == 4401
        nextEvent() == [type: 'closed', user: 'bob', clientId: 'client1', data: 4401]
        nextEvent() == [type: 'afterClose', user: 'bob', clientId: 'client1', data: null]
    }

    def 'a handshake is refused with a bad or missing token, despite a live session'() {
        given:
        start()
        def cookie = get('/open/whoami', ['X-User': 'alice']).headers().firstValue('Set-Cookie').get().tokenize(';').first()

        expect:
        refusal(token: 'bad', headers: [Cookie: cookie]) == 401
        refusal(token: null, headers: [Cookie: cookie]) == 401
        endpoint.handler.events.isEmpty()
    }

    def 'incoming messages are accepted up to the size limit, and close the socket above it'() {
        given:
        start()
        def client = connect()
        nextEvent()

        when:
        client.socket.sendText('x' * 150_000, true).get(5, SECONDS)

        then:
        nextEvent().data == 150_000

        when:
        client.socket.sendText('x' * 250_000, true)

        then:
        client.closed.get(5, SECONDS) == CloseStatus.TOO_BIG_TO_PROCESS.code
    }

    def 'a large snapshot is sent whole, with other messages queued behind it'() {
        given:
        start()
        def client = connect()
        nextEvent()

        when:
        client.socket.sendText('send:30000000', true).get(5, SECONDS)
        (1..20).each { endpoint.handler.session.sendMessage(new TextMessage('tick')) }
        def messages = (1..21).collect { client.messages.poll(30, SECONDS) }

        then:
        messages.count('tick') == 20
        messages.max { it.length() }.length() == 30_000_000
        !client.closed.done
    }

    def 'closing a socket keeps the user of the thread that closes it'() {
        given:
        start()
        def client = connect()
        nextEvent()
        loginAs('alice')

        when:
        endpoint.handler.session.close()

        then:
        client.closed.get(5, SECONDS) == CloseStatus.NORMAL.code
        nextEvent().user == 'bob'
        identityService.username == 'alice'
    }

    def 'a stalled client is closed at the buffer limit, once the send in progress ends'() {
        given:
        endpoint.bufferSizeLimitBytes = 1000
        start()
        def client = connect(paused: true)
        nextEvent()
        def session = endpoint.handler.session as ConcurrentWebSocketSessionDecorator,
            soon = new PollingConditions(timeout: 5),
            sender = Thread.startDaemon { session.sendMessage(new TextMessage('x' * 30_000_000)) }
        soon.eventually { assert session.timeSinceSendStarted > 0 }

        when:
        3.times { session.sendMessage(new TextMessage('y' * 600)) }

        then: 'the session takes no more messages, and leaves the send in progress alone'
        thrown(SessionLimitExceededException)
        !session.open
        sender.alive
        !client.closed.done

        when: 'the client starts to read again'
        session.sendMessage(new TextMessage('dropped'))
        client.socket.request(1)

        then: 'it gets the message that was in progress, then a close, and the sender is released'
        client.closed.get(5, SECONDS) == CloseStatus.SESSION_NOT_RELIABLE.code
        client.messages.any { it.length() == 30_000_000 }
        !client.messages.contains('dropped')
        soon.eventually { assert !sender.alive }
        nextEvent().type == 'closed'
    }

    def 'a send limit passed in a callback of #caller closes only the stalled session, once its send ends'() {
        given:
        endpoint.bufferSizeLimitBytes = 1000
        start()
        def stalled = connect(paused: true)
        nextEvent()
        def session = endpoint.handler.session as ConcurrentWebSocketSessionDecorator,
            healthy = connect()
        nextEvent()
        Thread.startDaemon { session.sendMessage(new TextMessage('x' * 30_000_000)) }
        new PollingConditions(timeout: 5).eventually { assert session.timeSinceSendStarted > 0 }

        when:
        def socket = (caller == 'the stalled client' ? stalled : healthy).socket
        socket.sendText(message, true).get(5, SECONDS)
        socket.sendText('hello', true).get(5, SECONDS)

        then: 'the calling session stays open, and its callbacks go on'
        nextEvent() == [type: 'message', user: 'bob', clientId: 'client1', data: 5]
        !session.open
        !stalled.closed.done

        when:
        stalled.socket.request(1)

        then:
        stalled.closed.get(5, SECONDS) == CloseStatus.SESSION_NOT_RELIABLE.code
        stalled.messages.any { it.length() == 30_000_000 }
        !healthy.closed.done

        where:
        caller               | message
        'another client'     | 'broadcast:2000'
        'the stalled client' | 'send:2000'
    }

    def 'a send to a stalled client ends at the time limit, and closes the session'() {
        given:
        endpoint.sendTimeLimitMs = 1000
        start()
        connect(paused: true)
        nextEvent()
        def session = endpoint.handler.session,
            sender = Thread.startDaemon { session.sendMessage(new TextMessage('x' * 30_000_000)) }

        expect:
        nextEvent().type == 'closed'
        new PollingConditions(timeout: 5).eventually { assert !sender.alive }
        !session.open
    }

    //-------------------
    // Origins
    //-------------------
    def 'both kinds of socket refuse an origin that is not allowed'() {
        given:
        instanceConfig.set('allowedOrigins', 'https://good.example.com')
        start()

        expect:
        refusal(token: 'good', headers: [Origin: 'https://bad.example.com']) == 403
        refusal(path: '/xhWebSocket', headers: ['X-User': 'alice', Origin: 'https://bad.example.com']) == 403

        when:
        def client = connect(headers: [Origin: 'https://good.example.com'])

        then:
        client.socket
    }

    def 'a CORS preflight to a token path needs no token, and a refusal carries CORS headers'() {
        given:
        instanceConfig.set('allowedOrigins', 'https://good.example.com')
        start()
        def preflight = ['Access-Control-Request-Method': 'GET', 'Access-Control-Request-Headers': 'authorization']

        expect:
        def allowed = send('OPTIONS', '/api/whoami', [Origin: 'https://good.example.com', *: preflight])
        allowed.statusCode() == 200
        allowOrigin(allowed) == 'https://good.example.com'
        send('OPTIONS', '/api/whoami', [Origin: 'https://bad.example.com', *: preflight]).statusCode() == 403

        and:
        def refused = get('/api/whoami', [Origin: 'https://good.example.com'])
        refused.statusCode() == 401
        allowOrigin(refused) == 'https://good.example.com'
    }

    def 'any origin is allowed by default'() {
        given:
        start()

        expect:
        connect(headers: [Origin: 'https://any.example.com']).socket
    }

    //-------------------
    // Registration
    //-------------------
    def 'startup fails if an endpoint is outside the token paths'() {
        given:
        endpoint.path = '/open/socket'

        when:
        start()

        then:
        def e = thrown(Exception)
        rootCause(e) instanceof IllegalStateException
        rootCause(e).message.contains('/open/socket')
    }

    //-------------------
    // Implementation
    //-------------------
    private void start() {
        def ctx = new AnnotationConfigWebApplicationContext()
        ctx.register(HoistWebSocketConfigurer)
        ctx.addBeanFactoryPostProcessor {
            it.registerSingleton('authenticationService', authService)
            it.registerSingleton('testEndpoint', endpoint)
        }
        def dispatcher = new ServletRegistrationBean(new DispatcherServlet(ctx), '/'),
            filter = new FilterRegistrationBean(new HoistFilter())
        dispatcher.loadOnStartup = 1
        def factory = new TomcatServletWebServerFactory(0)
        factory.addContextCustomizers { it.addServletContainerInitializer(new WsSci(), null) }
        server = factory.getWebServer(
            corsFilter(),
            filter,
            dispatcher,
            new ServletRegistrationBean(new WhoAmIServlet(), '/api/whoami', '/open/whoami')
        )
        server.start()
    }

    // As configured by Grails, from the config that an app's runtime.groovy produces. Grails runs it ahead of HoistFilter.
    private FilterRegistrationBean corsFilter() {
        def cors = new ConfigSlurper().parse('io.xh.hoist.configuration.RuntimeConfig.defaultConfig(this)').grails.cors,
            config = new GrailsCorsConfiguration(enabled: true)
        config.allowCredentials = true
        config.allowedOriginPatterns = cors.allowedOriginPatterns ?: ['*']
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

    private Client connect(Map opts = [:]) {
        def client = new Client(paused: opts.paused ?: false),
            token = opts.containsKey('token') ? opts.token : 'good',
            builder = http.newWebSocketBuilder().subprotocols('test.v1', *(token ? ["bearer.$token".toString()] : []))
        opts.headers?.each { k, v -> builder.header(k, v) }
        client.socket = builder
            .buildAsync(URI.create("ws://localhost:$server.port${opts.path ?: '/api/socket'}"), client)
            .get(10, SECONDS)
        client
    }

    private int refusal(Map opts) {
        try {
            connect(opts)
            return 0
        } catch (ExecutionException e) {
            return (e.cause as WebSocketHandshakeException).response.statusCode()
        }
    }

    private Map nextEvent() { endpoint.handler.events.poll(5, SECONDS) }

    private Throwable rootCause(Throwable t) { t.cause ? rootCause(t.cause) : t }
}
