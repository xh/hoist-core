/*
 * This file belongs to Hoist, an application development toolkit
 * developed by Extremely Heavy Industries (www.xh.io | info@xh.io)
 *
 * Copyright © 2026 Extremely Heavy Industries Inc.
 */

package io.xh.hoist.websocket

import groovy.transform.CompileStatic
import org.springframework.web.socket.WebSocketMessage
import org.springframework.web.socket.WebSocketSession
import org.springframework.web.socket.handler.ConcurrentWebSocketSessionDecorator
import org.springframework.web.socket.handler.SessionLimitExceededException

import static org.springframework.web.socket.CloseStatus.SESSION_NOT_RELIABLE

/**
 * Closes the session once a send passes a limit. The Spring superclass only throws, then silently
 * drops every later message while the session stays open.
 *
 * The call that passes the limit throws. From then on {@link #isOpen} is false and messages are
 * dropped. The session closes when the send in progress completes or times out.
 *
 * @internal - not for application use
 */
@CompileStatic
class ManagedWebSocketSession extends ConcurrentWebSocketSessionDecorator {

    private volatile boolean pastLimit = false

    ManagedWebSocketSession(WebSocketSession delegate, int sendTimeLimit, int bufferSizeLimit) {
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
            // Closing during a send would hold this thread ~50ms for Tomcat's write lock without ending the send.
            if (pastLimit && !timeSinceSendStarted) close(SESSION_NOT_RELIABLE)
        }
    }
}
