/*
 * This file belongs to Hoist, an application development toolkit
 * developed by Extremely Heavy Industries (www.xh.io | info@xh.io)
 *
 * Copyright © 2026 Extremely Heavy Industries Inc.
 */

package io.xh.hoist

import groovy.transform.CompileStatic
import io.xh.hoist.exception.NotAuthenticatedException
import io.xh.hoist.exception.NotAuthorizedException
import io.xh.hoist.exception.NotFoundException
import io.xh.hoist.log.LogSupport
import io.xh.hoist.security.Access
import io.xh.hoist.security.AccessAll
import io.xh.hoist.security.AccessRequiresAllRoles
import io.xh.hoist.security.AccessRequiresAnyRole
import io.xh.hoist.security.AccessRequiresRole
import io.xh.hoist.security.BaseAuthenticationService
import io.xh.hoist.security.Stateless
import io.xh.hoist.telemetry.trace.SpanRef
import io.xh.hoist.user.HoistUser
import io.xh.hoist.user.IdentityService
import io.xh.hoist.websocket.HoistWebSocketConfigurer
import jakarta.servlet.http.HttpServletRequest

import java.lang.annotation.Annotation
import java.lang.reflect.Method

import static io.xh.hoist.HoistFilter.REQUEST_SPAN_ATTR
import static org.springframework.util.ReflectionUtils.findMethod

@CompileStatic
class HoistInterceptor implements LogSupport {

    IdentityService identityService

    static List<Class<? extends Annotation>> annotations = [
        Access,
        AccessRequiresRole,
        AccessRequiresAllRoles,
        AccessRequiresAnyRole,
        AccessAll
    ]

    HoistInterceptor() {
        matchAll()
    }

    /**
     * Exceptions thrown here propagate to {@link io.xh.hoist.exception.HoistExceptionResolver},
     * which logs and renders them as JSON.
     */
    boolean before() {
        def req = getRequest()
        // Exempt only requests with no controller, so the role check always runs for a controller.
        if (!controllerClass && (isWebSocketHandshake(req) || isActuator(req))) {
            return true
        }

        // Get controller method
        HoistUser user = identityService.user
        Class clazz = controllerClass?.clazz
        String actionNm = actionName ?: controllerClass?.defaultAction
        Method method = clazz && actionNm ? findMethod(clazz, actionNm) : null

        // Stamp the SERVER span (created by HoistFilter) now that route mapping is known.
        def span = req.getAttribute(REQUEST_SPAN_ATTR) as SpanRef
        if (span && controllerName) {
            def route = "$controllerName/${actionNm ?: 'index'}"
            span.updateName("${req.method} $route")
            span.setTag('http.route', route)
        }

        // Paranoia? This should already have been mapped to xh/notFound
        if (!method) throw new NotFoundException()

        // Stateless requests reach only @Stateless endpoints, which accept nothing else.
        def stateless = BaseAuthenticationService.isStatelessRequest(req)
        if ((method.isAnnotationPresent(Stateless) || clazz.isAnnotationPresent(Stateless)) != stateless) {
            throw new NotAuthenticatedException(stateless ?
                'This endpoint does not accept stateless requests.' :
                'This endpoint accepts only stateless requests.'
            )
        }

        // Eval security annotations, return true if allowed, or throw 403 (Forbidden).
        def ann = annotations.findResult {method.getAnnotation(it)} ?: annotations.findResult {clazz.getAnnotation(it)}
        if (
            (ann instanceof AccessAll) ||
            (ann instanceof AccessRequiresRole     && user?.hasRole(((AccessRequiresRole) ann).value())) ||
            (ann instanceof AccessRequiresAnyRole  && user?.hasAnyRole(((AccessRequiresAnyRole) ann).value())) ||
            (ann instanceof AccessRequiresAllRoles && user?.hasAllRoles(((AccessRequiresAllRoles) ann).value())) ||
            (ann instanceof Access                 && user?.hasAllRoles(((Access) ann).value()))
        ) return true

        def username = user?.username ?: 'UNKNOWN'
        throw new NotAuthorizedException(
            "You do not have the required role(s) for this action. Currently logged in as: $username."
        )
    }

    //------------------------
    // Implementation
    //------------------------
    private boolean isWebSocketHandshake(HttpServletRequest req) {
        def uri = req?.requestURI
        'websocket'.equalsIgnoreCase(req?.getHeader('upgrade')) && uri && (
            uri.endsWith(HoistWebSocketConfigurer.WEBSOCKET_PATH) ||
            HoistWebSocketConfigurer.endpointPaths.contains(uri.substring(req.contextPath?.length() ?: 0))
        )
    }

    private boolean isActuator(HttpServletRequest req) {
        req?.requestURI?.startsWith('/actuator/')
    }

}
