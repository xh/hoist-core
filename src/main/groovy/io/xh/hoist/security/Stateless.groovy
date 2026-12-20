/*
 * This file belongs to Hoist, an application development toolkit
 * developed by Extremely Heavy Industries (www.xh.io | info@xh.io)
 *
 * Copyright © 2026 Extremely Heavy Industries Inc.
 */

package io.xh.hoist.security

import java.lang.annotation.*

/**
 * Controller or action annotation for endpoints that serve stateless requests, as authenticated by
 * {@link BaseAuthenticationService#authenticateStatelessRequest}. Required in both directions: an
 * endpoint with it refuses (401) any other request, on any route, and an endpoint without it
 * refuses a stateless request.
 *
 * On a controller, applies to all of its actions. Use in addition to an access annotation such as
 * {@link AccessAll}, which is still required.
 */
@Inherited
@Target([ElementType.TYPE, ElementType.METHOD])
@Retention(RetentionPolicy.RUNTIME)
@interface Stateless {

}
