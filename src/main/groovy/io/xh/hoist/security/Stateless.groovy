/*
 * This file belongs to Hoist, an application development toolkit
 * developed by Extremely Heavy Industries (www.xh.io | info@xh.io)
 *
 * Copyright © 2026 Extremely Heavy Industries Inc.
 */

package io.xh.hoist.security

import java.lang.annotation.*

/**
 * Annotation for a controller, action or {@link io.xh.hoist.websocket.HoistWebSocketEndpoint} class
 * that serves stateless requests, as authenticated by
 * {@link BaseAuthenticationService#authenticateStatelessRequest}. Required in both directions: an
 * endpoint with it refuses (401) any other request, on any route, and an endpoint without it
 * refuses a stateless request.
 *
 * On a controller, applies to all of its actions, which still require an access annotation such as
 * {@link AccessAll}.
 */
@Inherited
@Target([ElementType.TYPE, ElementType.METHOD])
@Retention(RetentionPolicy.RUNTIME)
@interface Stateless {

}
