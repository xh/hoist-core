/*
 * This file belongs to Hoist, an application development toolkit
 * developed by Extremely Heavy Industries (www.xh.io | info@xh.io)
 *
 * Copyright © 2026 Extremely Heavy Industries Inc.
 */

package io.xh.hoist.websocket

import grails.web.mapping.cors.GrailsCorsConfiguration
import io.xh.hoist.test.HoistSpec
import io.xh.hoist.test.fakes.TestUser
import jakarta.servlet.Filter
import org.apache.tomcat.websocket.server.WsSci
import org.springframework.boot.tomcat.servlet.TomcatServletWebServerFactory
import org.springframework.boot.web.server.WebServer
import org.springframework.boot.web.servlet.FilterRegistrationBean
import org.springframework.boot.web.servlet.ServletRegistrationBean
import org.springframework.web.context.support.AnnotationConfigWebApplicationContext
import org.springframework.web.servlet.DispatcherServlet
import org.springframework.web.socket.CloseStatus
import org.springframework.web.socket.TextMessage
import org.springframework.web.socket.handler.ConcurrentWebSocketSessionDecorator
import spock.util.concurrent.PollingConditions

import java.net.http.HttpClient
import java.net.http.WebSocket
import java.util.concurrent.BlockingQueue
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CompletionStage
import java.util.concurrent.LinkedBlockingQueue

import static java.util.concurrent.TimeUnit.SECONDS

/**
 * Tests `/xhWebSocket` end to end, over an embedded Tomcat on a free port. The session limits and
 * the thread that runs each callback depend on Spring and Tomcat, so these specs use real sockets.
 */
class HoistWebSocketSpec extends HoistSpec {

    static class Client implements WebSocket.Listener {
        private final StringBuilder partial = new StringBuilder()
        BlockingQueue<String> messages = new LinkedBlockingQueue<>()
        CompletableFuture<Object> closed = new CompletableFuture<>()
        boolean paused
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
        void onError(WebSocket ws, Throwable t) { closed.complete(t) }
    }

    WebSocketService webSocketService
    WebServer server
    HttpClient http = HttpClient.newHttpClient()
    PollingConditions soon = new PollingConditions(timeout: 5)

    def setup() {
        testUserService.add(new TestUser('alice'), new TestUser('bob'))
        testConfigService.registerTypedConfig('xhWebSocketConfig', WebSocketConfig).set('xhWebSocketConfig', [:])
        webSocketService = defineService(WebSocketService)
        webSocketService.init()
    }

    def cleanup() {
        server?.stop()
        http.shutdownNow()
    }

    def 'a stalled client is closed at a send limit, and dropped messages are not counted as sent'() {
        given:
        testConfigService.set('xhWebSocketConfig', limits)
        start()
        def client = connect('bob', true),
            channel = channelFor('bob'),
            sender = stall(channel),
            sentBefore = channel.formatForJSON().sentMessageCount
        sleep(100)

        when:
        def results = (1..4).collect { channel.sendMessage(new TextMessage('y' * 600)) }

        then:
        results == expected
        channel.formatForJSON().sentMessageCount - sentBefore == expected.count(true)

        !channel.session.open

        when: 'the client starts to read again'
        client.socket.request(1)

        then: 'it gets the message that was in progress, then a close, and the sender is released'
        client.closed.get(5, SECONDS) == CloseStatus.SESSION_NOT_RELIABLE.code
        client.messages.any { it.length() == 30_000_000 }
        soon.eventually {
            assert !sender.alive
            assert webSocketService.localChannels.empty
        }

        where:
        limits                                              || expected
        [bufferSizeLimitBytes: 1000]                        || [true, false, false, false]
        [sendTimeLimitMs: 50, bufferSizeLimitBytes: 100000] || [false, false, false, false]
    }

    def 'a stalled client does not affect others'() {
        given:
        testConfigService.set('xhWebSocketConfig', [bufferSizeLimitBytes: 1000])
        start()
        connect('bob', true)
        def alice = connect('alice')
        stall(channelFor('bob'))

        when:
        5.times { webSocketService.pushToLocalChannels('tick', 'y' * 600) }

        then:
        soon.eventually { assert alice.messages.count { it.contains('tick') } == 5 }
        channelFor('alice').session.open
        !alice.closed.done
    }

    def 'closing a socket keeps the user of the thread that closes it'() {
        given:
        start()
        def client = connect('bob')
        loginAs('alice')

        when:
        channelFor('bob').close(CloseStatus.NORMAL)

        then:
        client.closed.get(5, SECONDS) == CloseStatus.NORMAL.code
        identityService.username == 'alice'
    }

    //-------------------
    // Implementation
    //-------------------
    private void start() {
        def ctx = new AnnotationConfigWebApplicationContext()
        ctx.register(HoistWebSocketConfigurer)
        ctx.addBeanFactoryPostProcessor { it.registerSingleton('grailsCorsConfiguration', new GrailsCorsConfiguration()) }
        def dispatcher = new ServletRegistrationBean(new DispatcherServlet(ctx), '/')
        dispatcher.loadOnStartup = 1
        Filter login = { request, response, chain ->
            identityService.noteUserAuthenticated(request, testUserService.find(request.getHeader('X-User')))
            try {
                chain.doFilter(request, response)
            } finally {
                identityService.installThreadIdentity(null)
            }
        }
        def factory = new TomcatServletWebServerFactory(0)
        factory.addContextCustomizers { it.addServletContainerInitializer(new WsSci(), null) }
        server = factory.getWebServer(new FilterRegistrationBean(login), dispatcher)
        server.start()
    }

    private Client connect(String username, boolean paused = false) {
        def client = new Client(paused: paused)
        client.socket = http.newWebSocketBuilder()
            .header('X-User', username)
            .buildAsync(URI.create("ws://localhost:$server.port/xhWebSocket"), client)
            .get(10, SECONDS)
        soon.eventually { assert channelFor(username)?.formatForJSON()?.sentMessageCount == 1 }
        client
    }

    private HoistWebSocketChannel channelFor(String username) {
        webSocketService.localChannels.find { it.authUsername == username }
    }

    /** Block a send to a client that is not reading, as a large push would. */
    private Thread stall(HoistWebSocketChannel channel) {
        def ret = Thread.startDaemon { channel.sendMessage(new TextMessage('x' * 30_000_000)) }
        soon.eventually { assert (channel.session as ConcurrentWebSocketSessionDecorator).timeSinceSendStarted > 0 }
        ret
    }
}
