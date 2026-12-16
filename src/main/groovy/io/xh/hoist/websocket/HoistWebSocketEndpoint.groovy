/*
 * This file belongs to Hoist, an application development toolkit
 * developed by Extremely Heavy Industries (www.xh.io | info@xh.io)
 *
 * Copyright © 2026 Extremely Heavy Industries Inc.
 */

package io.xh.hoist.websocket

import groovy.transform.CompileStatic
import org.springframework.web.socket.WebSocketHandler

/**
 * A WebSocket endpoint served by the app at its own path, authenticated by token. Hoist finds and
 * registers every Spring bean of this type at startup, if `hoist.enableWebSockets` is true.
 *
 * Each handshake goes through {@link io.xh.hoist.security.BaseAuthenticationService#authenticateToken}.
 * Hoist then:
 *  - copies any request attributes set by that hook to `WebSocketSession.attributes`.
 *  - installs the authenticated user on the thread for each handler callback, so that
 *    `IdentityService` and `BaseService.getUser()` resolve as in an HTTP request.
 *  - gives the handler a session that is safe for concurrent sends.
 *
 * Hoist reads these properties while Spring starts, before any service's `init()`. Set them as
 * properties or in the constructor.
 *
 * Independent of `/xhWebSocket` and its channels, which are managed by {@link WebSocketService}.
 */
@CompileStatic
interface HoistWebSocketEndpoint {

    /**
     * Path of this endpoint, e.g. `/api/updates`. Must be under one of the app's
     * {@link io.xh.hoist.security.BaseAuthenticationService#getTokenPaths}, or startup fails.
     */
    String getPath()

    /** Handler for all sessions on this endpoint. */
    WebSocketHandler getHandler()

    /**
     * Subprotocols supported by this endpoint. The handshake selects the first one requested by the
     * client that is listed here, and returns no other.
     */
    default List<String> getSubProtocols() { [] }

    /**
     * Time (milliseconds) a send may take before the session is closed. Allows for a large message
     * on a slow connection. A send blocks its calling thread until the client has read the message.
     */
    default int getSendTimeLimitMs() { 60_000 }

    /** Maximum size (bytes) of messages waiting to be sent, per session, before it is closed. */
    default int getBufferSizeLimitBytes() { 50_000_000 }

    /**
     * Maximum size of an incoming message. A session that exceeds it is closed with status 1009.
     * Tomcat holds a buffer of this size for each session once it has received a message.
     */
    default int getMessageSizeLimitBytes() { 1_000_000 }
}
