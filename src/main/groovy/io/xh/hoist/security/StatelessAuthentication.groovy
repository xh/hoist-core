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
 * Marks a request accepted by {@link BaseAuthenticationService#authenticateStatelessRequest}.
 *
 * @internal - not for application use
 */
@CompileStatic
class StatelessAuthentication {

    private static final String REQUEST_ATTR = 'io.xh.hoist.statelessAuthentication'

    final HoistIdentity identity

    StatelessAuthentication(HoistIdentity identity) {
        this.identity = identity
    }

    /** The mark on this request, or null if it was not a stateless request. */
    static StatelessAuthentication find(HttpServletRequest request) {
        request.getAttribute(REQUEST_ATTR) as StatelessAuthentication
    }

    void markRequest(HttpServletRequest request) {
        request.setAttribute(REQUEST_ATTR, this)
    }
}
