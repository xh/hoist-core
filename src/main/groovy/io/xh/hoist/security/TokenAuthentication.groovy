/*
 * This file belongs to Hoist, an application development toolkit
 * developed by Extremely Heavy Industries (www.xh.io | info@xh.io)
 *
 * Copyright © 2026 Extremely Heavy Industries Inc.
 */

package io.xh.hoist.security

import groovy.transform.CompileStatic
import io.xh.hoist.user.HoistIdentity

import jakarta.servlet.http.HttpServletRequest

/**
 * Marks a request accepted by {@link BaseAuthenticationService#authenticateToken}.
 *
 * @internal - not for application use
 */
@CompileStatic
class TokenAuthentication {

    private static final String REQUEST_ATTR = 'io.xh.hoist.tokenAuthentication'

    final HoistIdentity identity

    /** Request attributes set by the app's `authenticateToken()` hook. */
    final Map<String, Object> attributes

    TokenAuthentication(HoistIdentity identity, Map<String, Object> attributes) {
        this.identity = identity
        this.attributes = attributes.asImmutable()
    }

    /** The mark on this request, or null if it was not authenticated by token. */
    static TokenAuthentication find(HttpServletRequest request) {
        request.getAttribute(REQUEST_ATTR) as TokenAuthentication
    }

    void markRequest(HttpServletRequest request) {
        request.setAttribute(REQUEST_ATTR, this)
    }
}
