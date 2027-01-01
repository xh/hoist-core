package io.xh.hoist.security

import java.lang.annotation.*

/**
 * Controller annotation to indicate that any user can access, regardless of roles.
 */
@Inherited
@Target([ElementType.METHOD, ElementType.TYPE])
@Retention(RetentionPolicy.RUNTIME)
@interface AccessAll {

}
