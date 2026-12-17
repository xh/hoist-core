/*
 * This file belongs to Hoist, an application development toolkit
 * developed by Extremely Heavy Industries (www.xh.io | info@xh.io)
 *
 * Copyright © 2026 Extremely Heavy Industries Inc.
 */

package io.xh.hoist.websocket

import groovy.transform.CompileStatic
import io.xh.hoist.log.LogSupport
import io.xh.hoist.security.TokenAuthentication
import io.xh.hoist.user.IdentityService
import jakarta.websocket.Session
import org.springframework.http.server.ServerHttpRequest
import org.springframework.http.server.ServerHttpResponse
import org.springframework.http.server.ServletServerHttpRequest
import org.springframework.web.socket.CloseStatus
import org.springframework.web.socket.WebSocketHandler
import org.springframework.web.socket.WebSocketMessage
import org.springframework.web.socket.WebSocketSession
import org.springframework.web.socket.adapter.NativeWebSocketSession
import org.springframework.web.socket.handler.ConcurrentWebSocketSessionDecorator
import org.springframework.web.socket.handler.SessionLimitExceededException
import org.springframework.web.socket.handler.WebSocketHandlerDecorator
import org.springframework.web.socket.server.HandshakeInterceptor

import static io.xh.hoist.util.Utils.identityService
import static org.springframework.http.HttpStatus.UNAUTHORIZED
import static org.springframework.web.socket.CloseStatus.SESSION_NOT_RELIABLE

/**
 * Wraps the handler of a {@link HoistWebSocketEndpoint}, to check and capture the identity of each
 * handshake, install it on the thread for each callback, and apply the endpoint's limits.
 *
 * @internal - not for application use
 */
@CompileStatic
class HoistWebSocketEndpointHandler extends WebSocketHandlerDecorator implements HandshakeInterceptor, LogSupport {

    private static final String MANAGED_SESSION_KEY = 'xhManagedSession'
    private static final String TOMCAT_SEND_TIMEOUT_KEY = 'org.apache.tomcat.websocket.BLOCKING_SEND_TIMEOUT'

    private final HoistWebSocketEndpoint endpoint

    HoistWebSocketEndpointHandler(HoistWebSocketEndpoint endpoint) {
        super(endpoint.handler)
        this.endpoint = endpoint
    }

    //------------------------
    // HandshakeInterceptor
    //------------------------
    @Override
    boolean beforeHandshake(
        ServerHttpRequest request,
        ServerHttpResponse response,
        WebSocketHandler wsHandler,
        Map<String, Object> attributes
    ) {
        def auth = TokenAuthentication.find(((ServletServerHttpRequest) request).servletRequest)
        if (!auth) {
            response.setStatusCode(UNAUTHORIZED)
            return false
        }
        attributes.putAll(auth.attributes)
        attributes.put(IdentityService.IDENTITY_KEY, auth.identity)
        return true
    }

    @Override
    void afterHandshake(
        ServerHttpRequest request,
        ServerHttpResponse response,
        WebSocketHandler wsHandler,
        Exception exception
    ) {}

    //------------------------
    // WebSocketHandler
    //------------------------
    @Override
    void afterConnectionEstablished(WebSocketSession session) throws Exception {
        session.textMessageSizeLimit = endpoint.messageSizeLimitBytes
        session.binaryMessageSizeLimit = endpoint.messageSizeLimitBytes

        // Tomcat closes a session whose send takes over 20 seconds, unless told otherwise.
        if (session instanceof NativeWebSocketSession) {
            def nativeSession = ((NativeWebSocketSession) session).getNativeSession(Session)
            nativeSession?.userProperties?.put(TOMCAT_SEND_TIMEOUT_KEY, endpoint.sendTimeLimitMs as Long)
        }

        session.attributes[MANAGED_SESSION_KEY] = new ManagedSession(
            session,
            endpoint.sendTimeLimitMs,
            endpoint.bufferSizeLimitBytes
        )
        withIdentity(session) { delegate.afterConnectionEstablished(it) }
    }

    @Override
    void handleMessage(WebSocketSession session, WebSocketMessage<?> message) throws Exception {
        withIdentity(session) { delegate.handleMessage(it, message) }
    }

    @Override
    void handleTransportError(WebSocketSession session, Throwable exception) throws Exception {
        withIdentity(session) { delegate.handleTransportError(it, exception) }
    }

    @Override
    void afterConnectionClosed(WebSocketSession session, CloseStatus closeStatus) throws Exception {
        withIdentity(session) { delegate.afterConnectionClosed(it, closeStatus) }
    }

    //------------------------
    // Implementation
    //------------------------
    private void withIdentity(WebSocketSession session, SessionCallback callback) {
        // Tomcat runs `afterConnectionClosed` on the thread that closes the session, which may have a user.
        def priorIdentity = identityService.threadIdentity.get()
        identityService.installIdentityFromWebSocketSession(session)
        try {
            callback.call((session.attributes[MANAGED_SESSION_KEY] ?: session) as WebSocketSession)
        } catch (SessionLimitExceededException e) {
            // ManagedSession closes the session past its limit. If rethrown, Spring would close this one.
            logWarn('A send passed a session limit', e)
        } finally {
            identityService.installThreadIdentity(priorIdentity)
        }
    }

    /**
     * Closes the session once a send passes a limit. Spring only throws, then silently drops every
     * later message while the session stays open.
     */
    private static class ManagedSession extends ConcurrentWebSocketSessionDecorator {

        private volatile boolean pastLimit = false

        ManagedSession(WebSocketSession delegate, int sendTimeLimit, int bufferSizeLimit) {
            super(delegate, sendTimeLimit, bufferSizeLimit)
        }

        @Override
        boolean isOpen() {
            !pastLimit && super.isOpen()
        }

        @Override
        void sendMessage(WebSocketMessage<?> message) throws IOException {
            try {
                super.sendMessage(message)
            } catch (SessionLimitExceededException e) {
                pastLimit = true
                throw e
            } finally {
                // Closing during a send would leave its thread blocked until the send times out.
                if (pastLimit && !timeSinceSendStarted) close(SESSION_NOT_RELIABLE)
            }
        }
    }

    private static interface SessionCallback {
        void call(WebSocketSession session) throws Exception
    }
}
