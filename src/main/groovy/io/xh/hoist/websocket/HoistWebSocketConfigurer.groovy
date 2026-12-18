/*
 * This file belongs to Hoist, an application development toolkit
 * developed by Extremely Heavy Industries (www.xh.io | info@xh.io)
 *
 * Copyright © 2026 Extremely Heavy Industries Inc.
 */

package io.xh.hoist.websocket

import io.xh.hoist.configuration.AllowedOrigins
import io.xh.hoist.security.BaseAuthenticationService
import org.springframework.context.ApplicationContext
import org.springframework.context.ApplicationContextAware
import org.springframework.web.socket.config.annotation.EnableWebSocket
import org.springframework.web.socket.config.annotation.WebSocketConfigurer
import org.springframework.web.socket.config.annotation.WebSocketHandlerRegistry
import org.springframework.web.socket.handler.PerConnectionWebSocketHandler
import org.springframework.web.socket.server.support.DefaultHandshakeHandler
import org.springframework.web.socket.server.support.HttpSessionHandshakeInterceptor

@EnableWebSocket
class HoistWebSocketConfigurer implements WebSocketConfigurer, ApplicationContextAware {

    static final String WEBSOCKET_PATH = '/xhWebSocket'

    ApplicationContext applicationContext

    @Override
    void registerWebSocketHandlers(WebSocketHandlerRegistry registry) {
        def handler = new PerConnectionWebSocketHandler(HoistWebSocketHandler.class)
        registry.addHandler(handler, WEBSOCKET_PATH)
            .addInterceptors(new HttpSessionHandshakeInterceptor())
            .setAllowedOriginPatterns(AllowedOrigins.patterns as String[])

        applicationContext.getBeansOfType(HoistWebSocketEndpoint, true, false).each { name, endpoint ->
            registerEndpoint(registry, name, endpoint)
        }
    }

    //------------------------
    // Implementation
    //------------------------
    private void registerEndpoint(WebSocketHandlerRegistry registry, String name, HoistWebSocketEndpoint endpoint) {
        def path = endpoint.path,
            authenticationService = applicationContext.getBean('authenticationService', BaseAuthenticationService)

        if (!authenticationService.isTokenPath(path)) {
            throw new IllegalStateException(
                "WebSocket endpoint '$name' has path '$path', which is not under AuthenticationService.tokenPaths."
            )
        }

        def handler = new HoistWebSocketEndpointHandler(endpoint),
            handshakeHandler = new DefaultHandshakeHandler()
        handshakeHandler.setSupportedProtocols(endpoint.subProtocols as String[])

        registry.addHandler(handler, path)
            .setHandshakeHandler(handshakeHandler)
            .addInterceptors(handler)
            .setAllowedOriginPatterns(AllowedOrigins.patterns as String[])
    }
}
