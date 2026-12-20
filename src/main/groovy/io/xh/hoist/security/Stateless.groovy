/*
 * This file belongs to Hoist, an application development toolkit
 * developed by Extremely Heavy Industries (www.xh.io | info@xh.io)
 *
 * Copyright © 2026 Extremely Heavy Industries Inc.
 */

package io.xh.hoist.security

import java.lang.annotation.*

/**
 * Controller annotation for stateless requests, which carry their own credentials and have no HTTP
 * session. On every route to the controller, Hoist ignores any session on the request, creates none,
 * and authenticates the request with {@link BaseAuthenticationService#authenticateStatelessRequest}.
 * It refuses (401) a request that arrives with only a session. Controller code should not use the
 * session either.
 *
 * Use in addition to an access annotation such as {@link AccessAll}, which is still required.
 */
@Inherited
@Target([ElementType.TYPE])
@Retention(RetentionPolicy.RUNTIME)
@interface Stateless {

}
