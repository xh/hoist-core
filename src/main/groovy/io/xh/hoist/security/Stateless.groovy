/*
 * This file belongs to Hoist, an application development toolkit
 * developed by Extremely Heavy Industries (www.xh.io | info@xh.io)
 *
 * Copyright © 2026 Extremely Heavy Industries Inc.
 */

package io.xh.hoist.security

import java.lang.annotation.*

/**
 * Annotation for a controller or {@link io.xh.hoist.websocket.HoistWebSocketEndpoint} class that
 * serves stateless requests, which carry their own credentials and have no HTTP session. For every
 * request routed to it, other than to a whitelisted path, Hoist ignores any session, creates none,
 * and authenticates the request with {@link BaseAuthenticationService#completeStatelessAuthentication}.
 *
 * On a controller, use in addition to an access annotation such as {@link AccessAll}, which is still
 * required. Applies to all of its actions: a controller is either stateless or not.
 */
@Inherited
@Target([ElementType.TYPE])
@Retention(RetentionPolicy.RUNTIME)
@interface Stateless {

}
