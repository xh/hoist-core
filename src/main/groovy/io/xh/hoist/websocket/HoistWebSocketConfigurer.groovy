/*
 * This file belongs to Hoist, an application development toolkit
 * developed by Extremely Heavy Industries (www.xh.io | info@xh.io)
 *
 * Copyright © 2026 Extremely Heavy Industries Inc.
 */
package io.xh.hoist.websocket

import org.springframework.context.ApplicationContext
import org.springframework.context.ApplicationContextAware
import org.springframework.web.socket.config.annotation.EnableWebSocket
import org.springframework.web.socket.config.annotation.WebSocketConfigurer
import org.springframework.web.socket.config.annotation.WebSocketHandlerRegistry
import org.springframework.web.socket.handler.PerConnectionWebSocketHandler
import org.springframework.web.socket.server.support.DefaultHandshakeHandler
import org.springframework.web.socket.server.support.HttpSessionHandshakeInterceptor

import java.util.concurrent.ConcurrentHashMap

@EnableWebSocket
class HoistWebSocketConfigurer implements WebSocketConfigurer, ApplicationContextAware {

    static final String WEBSOCKET_PATH = '/xhWebSocket'

    /**
     * Paths of the registered {@link HoistWebSocketEndpoint}s, below the context path.
     * @internal
     */
    static final Set<String> endpointPaths = ConcurrentHashMap.newKeySet()

    ApplicationContext applicationContext

    @Override
    void registerWebSocketHandlers(WebSocketHandlerRegistry registry) {
        def handler = new PerConnectionWebSocketHandler(HoistWebSocketHandler.class)
        registry.addHandler(handler, WEBSOCKET_PATH)
            .addInterceptors(new HttpSessionHandshakeInterceptor())
            .setAllowedOrigins('*')

        applicationContext.getBeansOfType(HoistWebSocketEndpoint, true, false).values().each {
            registerEndpoint(registry, it)
        }
    }

    //------------------------
    // Implementation
    //------------------------
    private void registerEndpoint(WebSocketHandlerRegistry registry, HoistWebSocketEndpoint endpoint) {
        def handler = new HoistWebSocketEndpointHandler(endpoint),
            handshakeHandler = new DefaultHandshakeHandler()
        handshakeHandler.setSupportedProtocols(endpoint.subProtocols as String[])

        registry.addHandler(handler, endpoint.path)
            .setHandshakeHandler(handshakeHandler)
            .addInterceptors(handler)
            .setAllowedOrigins('*')
        endpointPaths << endpoint.path
    }
}
