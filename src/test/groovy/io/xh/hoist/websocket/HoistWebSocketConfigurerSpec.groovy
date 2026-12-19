/*
 * This file belongs to Hoist, an application development toolkit
 * developed by Extremely Heavy Industries (www.xh.io | info@xh.io)
 *
 * Copyright © 2026 Extremely Heavy Industries Inc.
 */

package io.xh.hoist.websocket

import io.xh.hoist.configuration.InstanceConfigOverride
import org.apache.tomcat.websocket.server.WsSci
import org.springframework.boot.tomcat.servlet.TomcatServletWebServerFactory
import org.springframework.boot.web.server.WebServer
import org.springframework.boot.web.servlet.ServletRegistrationBean
import org.springframework.web.context.support.AnnotationConfigWebApplicationContext
import org.springframework.web.servlet.DispatcherServlet
import spock.lang.Specification

import java.net.http.HttpClient
import java.net.http.WebSocket
import java.net.http.WebSocketHandshakeException
import java.util.concurrent.ExecutionException

import static java.util.concurrent.TimeUnit.SECONDS

/**
 * Tests the origins that {@link HoistWebSocketConfigurer} allows to open `/xhWebSocket`, over an
 * embedded Tomcat on a free port.
 */
class HoistWebSocketConfigurerSpec extends Specification {

    InstanceConfigOverride instanceConfig = new InstanceConfigOverride()
    HttpClient http = HttpClient.newHttpClient()
    WebServer server

    def cleanup() {
        server?.stop()
        http.shutdownNow()
        instanceConfig.clear()
    }

    def 'a handshake from an origin outside allowedOrigins is refused'() {
        given:
        instanceConfig.set('allowedOrigins', 'https://good.example.com')
        start()

        expect:
        handshakeStatus('https://bad.example.com') == 403
        handshakeStatus('https://good.example.com') == 101
    }

    def 'any origin is allowed by default'() {
        given:
        start()

        expect:
        handshakeStatus('https://any.example.com') == 101
    }

    //-------------------
    // Implementation
    //-------------------
    private void start() {
        def ctx = new AnnotationConfigWebApplicationContext()
        ctx.register(HoistWebSocketConfigurer)
        def dispatcher = new ServletRegistrationBean(new DispatcherServlet(ctx), '/'),
            factory = new TomcatServletWebServerFactory(0)
        dispatcher.loadOnStartup = 1
        factory.addContextCustomizers { it.addServletContainerInitializer(new WsSci(), null) }
        server = factory.getWebServer(dispatcher)
        server.start()
    }

    // Status of a refused handshake, or 101 if the socket opened.
    private int handshakeStatus(String origin) {
        try {
            http.newWebSocketBuilder()
                .header('Origin', origin)
                .buildAsync(URI.create("ws://localhost:$server.port/xhWebSocket"), new WebSocket.Listener() {})
                .get(10, SECONDS)
                .abort()
            return 101
        } catch (ExecutionException e) {
            return (e.cause as WebSocketHandshakeException).response.statusCode()
        }
    }
}
