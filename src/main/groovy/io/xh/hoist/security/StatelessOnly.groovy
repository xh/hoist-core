/*
 * This file belongs to Hoist, an application development toolkit
 * developed by Extremely Heavy Industries (www.xh.io | info@xh.io)
 *
 * Copyright © 2026 Extremely Heavy Industries Inc.
 */

package io.xh.hoist.security

import java.lang.annotation.*

/**
 * Controller annotation to refuse (401) any request that was not authenticated by
 * {@link BaseAuthenticationService#authenticateStatelessRequest}, whatever route it arrived on.
 *
 * Apply to every controller mapped under {@link BaseAuthenticationService#getStatelessPaths}. Grails
 * also serves a controller at its default and `/rest/` routes, which are outside those paths.
 *
 * Use in addition to an access annotation such as {@link AccessAll}, which is still required.
 */
@Inherited
@Target([ElementType.TYPE])
@Retention(RetentionPolicy.RUNTIME)
@interface StatelessOnly {

}
