/*
 * This file belongs to Hoist, an application development toolkit
 * developed by Extremely Heavy Industries (www.xh.io | info@xh.io)
 *
 * Copyright © 2026 Extremely Heavy Industries Inc.
 */

package io.xh.hoist.websocket

import groovy.transform.CompileStatic
import io.xh.hoist.log.LogSupport
import io.xh.hoist.security.BaseAuthenticationService
import org.springframework.http.server.ServerHttpRequest
import org.springframework.http.server.ServerHttpResponse
import org.springframework.http.server.ServletServerHttpRequest
import org.springframework.web.socket.WebSocketHandler
import org.springframework.web.socket.server.HandshakeInterceptor

import static org.springframework.http.HttpStatus.UNAUTHORIZED

/**
 * Applies the rule of {@link io.xh.hoist.security.Stateless} to handshakes, which `HoistInterceptor`
 * skips. Refuses (401) a stateless request to an endpoint that does not serve them, or the reverse.
 *
 * @internal - not for application use
 */
@CompileStatic
class StatelessHandshakeInterceptor implements HandshakeInterceptor, LogSupport {

    private final boolean stateless

    StatelessHandshakeInterceptor(boolean stateless) {
        this.stateless = stateless
    }

    @Override
    boolean beforeHandshake(
        ServerHttpRequest request,
        ServerHttpResponse response,
        WebSocketHandler wsHandler,
        Map<String, Object> attributes
    ) {
        def servletRequest = ((ServletServerHttpRequest) request).servletRequest
        if (BaseAuthenticationService.isStatelessRequest(servletRequest) == stateless) return true

        logDebug(
            'Refused handshake',
            servletRequest.requestURI,
            stateless ? 'accepts only stateless requests' : 'does not accept stateless requests'
        )
        response.setStatusCode(UNAUTHORIZED)
        return false
    }

    @Override
    void afterHandshake(
        ServerHttpRequest request,
        ServerHttpResponse response,
        WebSocketHandler wsHandler,
        Exception exception
    ) {}
}
