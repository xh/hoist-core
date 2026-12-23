/*
 * This file belongs to Hoist, an application development toolkit
 * developed by Extremely Heavy Industries (www.xh.io | info@xh.io)
 *
 * Copyright © 2026 Extremely Heavy Industries Inc.
 */
package io.xh.hoist.websocket

import grails.web.mapping.cors.GrailsCorsConfiguration
import io.xh.hoist.security.Stateless
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.context.ApplicationContext
import org.springframework.context.ApplicationContextAware
import org.springframework.web.socket.config.annotation.EnableWebSocket
import org.springframework.web.socket.config.annotation.WebSocketConfigurer
import org.springframework.web.socket.config.annotation.WebSocketHandlerRegistry
import org.springframework.web.socket.handler.PerConnectionWebSocketHandler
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

    @Autowired
    GrailsCorsConfiguration grailsCorsConfiguration

    @Override
    void registerWebSocketHandlers(WebSocketHandlerRegistry registry) {
        def handler = new PerConnectionWebSocketHandler(HoistWebSocketHandler.class)
        registry.addHandler(handler, WEBSOCKET_PATH)
            .addInterceptors(new StatelessHandshakeInterceptor(false), new HttpSessionHandshakeInterceptor())
            .setAllowedOriginPatterns(allowedOriginPatterns as String[])

        applicationContext.getBeansOfType(HoistWebSocketEndpoint, true, false).values().each {
            registerEndpoint(registry, it)
        }
    }

    //------------------------
    // Implementation
    //------------------------
    private void registerEndpoint(WebSocketHandlerRegistry registry, HoistWebSocketEndpoint endpoint) {
        def handler = new HoistWebSocketEndpointHandler(endpoint),
            stateless = endpoint.class.isAnnotationPresent(Stateless)
        registry.addHandler(handler, endpoint.path)
            .addInterceptors(new StatelessHandshakeInterceptor(stateless), handler)
            .setAllowedOriginPatterns(allowedOriginPatterns as String[])
        endpointPaths << endpoint.path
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
