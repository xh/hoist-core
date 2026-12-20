/*
 * This file belongs to Hoist, an application development toolkit
 * developed by Extremely Heavy Industries (www.xh.io | info@xh.io)
 *
 * Copyright © 2026 Extremely Heavy Industries Inc.
 */

package io.xh.hoist

import grails.web.http.HttpHeaders
import grails.web.mapping.UrlMapping
import grails.web.mapping.UrlMappingInfo
import grails.web.mapping.UrlMappingsHolder
import groovy.transform.CompileStatic
import io.xh.hoist.security.Stateless
import io.xh.hoist.util.Utils
import org.grails.web.mapping.mvc.GrailsControllerUrlMappingInfo
import org.springframework.web.context.request.RequestContextHolder
import org.springframework.web.context.request.ServletRequestAttributes
import org.springframework.web.util.UrlPathHelper

import jakarta.servlet.http.HttpServletRequest

/**
 * The controller and action that Grails' URL mappings select for a request. {@link HoistFilter}
 * resolves it before authentication, with the matcher Grails routes by, and keeps it on the request.
 *
 * @internal - not for application use
 */
@CompileStatic
class HoistRoute {

    private static final String REQUEST_ATTR = 'xhRoute'
    private static final UrlPathHelper urlPathHelper = new UrlPathHelper()

    final Class controllerClass

    /** Controller and action, such as `orderApi/list`. */
    final String name

    private HoistRoute(GrailsControllerUrlMappingInfo info) {
        def controller = info.controllerClass
        controllerClass = controller.clazz
        name = "${info.controllerName}/${info.actionName ?: controller.defaultAction ?: 'index'}"
    }

    boolean isStateless() {
        controllerClass.isAnnotationPresent(Stateless)
    }

    /** The route resolved for this request, or null if it maps to no controller. */
    static HoistRoute forRequest(HttpServletRequest request) {
        request?.getAttribute(REQUEST_ATTR) as HoistRoute
    }

    /** True if this request maps to a controller marked {@link Stateless}. */
    static boolean isStateless(HttpServletRequest request) {
        forRequest(request)?.stateless ?: false
    }

    /**
     * Resolve the route of this request, as Grails' `UrlMappingsHandlerMapping` will, and keep it on
     * the request. Grails' matcher identifies a controller without a Grails web request.
     */
    static HoistRoute resolve(HttpServletRequest request) {
        def urlMappings = Utils.appContext.getBean('grailsUrlMappingsHolder', UrlMappingsHolder)

        // Grails reads the request from here to select an action by HTTP method, as `/rest/` mappings do.
        def priorAttributes = RequestContextHolder.requestAttributes
        RequestContextHolder.requestAttributes = new ServletRequestAttributes(request)
        UrlMappingInfo[] infos
        try {
            infos = urlMappings.matchAll(
                urlPathHelper.getPathWithinApplication(request),
                request.method,
                request.getHeader(HttpHeaders.ACCEPT_VERSION) ?: UrlMapping.ANY_VERSION
            )
        } finally {
            RequestContextHolder.requestAttributes = priorAttributes
        }

        def info = infos.find { it && (it.redirectInfo || it instanceof GrailsControllerUrlMappingInfo || it.viewName || it.URI) },
            route = info instanceof GrailsControllerUrlMappingInfo ? new HoistRoute(info) : null
        request.setAttribute(REQUEST_ATTR, route)
        return route
    }
}
