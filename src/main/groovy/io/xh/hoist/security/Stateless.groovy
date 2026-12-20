/*
 * This file belongs to Hoist, an application development toolkit
 * developed by Extremely Heavy Industries (www.xh.io | info@xh.io)
 *
 * Copyright © 2026 Extremely Heavy Industries Inc.
 */

package io.xh.hoist.security

import java.lang.annotation.*

/**
 * Controller annotation for a controller that serves only stateless requests, as authenticated by
 * {@link BaseAuthenticationService#authenticateStatelessRequest}. Refuses (401) any other request, on any route
 * to the controller, so that a session cookie cannot reach it.
 *
 * Use in addition to an access annotation such as {@link AccessAll}, which is still required.
 */
@Inherited
@Target([ElementType.TYPE])
@Retention(RetentionPolicy.RUNTIME)
@interface Stateless {

}
