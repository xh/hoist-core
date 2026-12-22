/*
 * This file belongs to Hoist, an application development toolkit
 * developed by Extremely Heavy Industries (www.xh.io | info@xh.io)
 *
 * Copyright © 2026 Extremely Heavy Industries Inc.
 */
package io.xh.hoist.websocket

import grails.web.mapping.cors.GrailsCorsConfiguration
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.web.socket.config.annotation.EnableWebSocket
import org.springframework.web.socket.config.annotation.WebSocketConfigurer
import org.springframework.web.socket.config.annotation.WebSocketHandlerRegistry
import org.springframework.web.socket.handler.PerConnectionWebSocketHandler
import org.springframework.web.socket.server.support.HttpSessionHandshakeInterceptor

@EnableWebSocket
class HoistWebSocketConfigurer implements WebSocketConfigurer {

    static final String WEBSOCKET_PATH = '/xhWebSocket'

    @Autowired
    GrailsCorsConfiguration grailsCorsConfiguration

    @Override
    void registerWebSocketHandlers(WebSocketHandlerRegistry registry) {
        def handler = new PerConnectionWebSocketHandler(HoistWebSocketHandler.class)
        registry.addHandler(handler, WEBSOCKET_PATH)
            .addInterceptors(new HttpSessionHandshakeInterceptor())
            .setAllowedOriginPatterns(allowedOriginPatterns as String[])
    }

    /**
     * Origins allowed by the app's CORS config: `grails.cors.allowedOrigins` and
     * `grails.cors.allowedOriginPatterns`. Per-path `grails.cors.mappings` are not applied.
     */
    private List<String> getAllowedOriginPatterns() {
        def cors = grailsCorsConfiguration.grailsCorsMapping
        (cors.allowedOrigins ?: []) + (cors.allowedOriginPatterns ?: []) ?: ['*']
    }
}
