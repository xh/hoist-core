/*
 * This file belongs to Hoist, an application development toolkit
 * developed by Extremely Heavy Industries (www.xh.io | info@xh.io)
 *
 * Copyright © 2026 Extremely Heavy Industries Inc.
 */

package io.xh.hoist.security

import grails.core.GrailsApplication
import grails.web.http.HttpHeaders
import grails.web.mapping.UrlMapping
import grails.web.mapping.UrlMappingInfo
import grails.web.mapping.UrlMappingsHolder
import groovy.transform.CompileStatic
import io.xh.hoist.util.Utils
import io.xh.hoist.websocket.HoistWebSocketEndpoint
import org.grails.core.artefact.ControllerArtefactHandler
import org.grails.web.mapping.mvc.GrailsControllerUrlMappingInfo
import org.springframework.context.ApplicationContext
import org.springframework.web.context.request.RequestContextHolder
import org.springframework.web.context.request.ServletRequestAttributes
import org.springframework.web.util.UrlPathHelper

import jakarta.servlet.http.HttpServletRequest

/**
 * The app's controllers and WebSocket endpoints marked {@link Stateless}, found at startup, and the
 * requests that route to them. {@link io.xh.hoist.HoistFilter} checks each request before
 * authentication, and marks it.
 *
 * @internal - not for application use
 */
@CompileStatic
class StatelessRouting {

    private static final String REQUEST_ATTR = 'xhStatelessRequest'
    private static final UrlPathHelper urlPathHelper = new UrlPathHelper()

    private static volatile Set<Class> controllers = Collections.emptySet()
    private static volatile Set<String> webSocketPaths = Collections.emptySet()

    /**
     * Find the app's stateless controllers and WebSocket endpoints. Called by `HoistCoreGrailsPlugin`
     * at startup, once Grails has loaded the controllers and Spring has created the endpoints.
     */
    static void init(GrailsApplication app, ApplicationContext ctx) {
        controllers = app.getArtefacts(ControllerArtefactHandler.TYPE)
            .collect { it.clazz }
            .findAll { it.isAnnotationPresent(Stateless) }
            .toSet()
        webSocketPaths = ctx.getBeansOfType(HoistWebSocketEndpoint, true, false).values()
            .findAll { it.class.isAnnotationPresent(Stateless) }
            .collect { it.path }
            .toSet()
    }

    /** True if this request routes to a controller or WebSocket endpoint marked {@link Stateless}. */
    static boolean isStateless(HttpServletRequest request) {
        request?.getAttribute(REQUEST_ATTR) as boolean
    }

    /**
     * Mark this request if it routes to a stateless controller or WebSocket endpoint, and return true
     * if it does. Matches the request with Grails' URL mappings only if the app has stateless
     * controllers. Grails caches its matches, so its own routing of the request can reuse this one.
     */
    static boolean markStateless(HttpServletRequest request) {
        def path = urlPathHelper.getPathWithinApplication(request)
        if (path in webSocketPaths || (controllers && matchController(request, path) in controllers)) {
            request.setAttribute(REQUEST_ATTR, true)
            return true
        }
        return false
    }

    //------------------------
    // Implementation
    //------------------------
    /** The controller that Grails' `UrlMappingsHandlerMapping` will select, or null for none. */
    private static Class matchController(HttpServletRequest request, String path) {
        def urlMappings = Utils.appContext.getBean('grailsUrlMappingsHolder', UrlMappingsHolder)

        // Grails reads the request from here to select an action by HTTP method, as `/rest/` mappings do.
        def priorAttributes = RequestContextHolder.requestAttributes
        RequestContextHolder.requestAttributes = new ServletRequestAttributes(request)
        UrlMappingInfo[] infos
        try {
            infos = urlMappings.matchAll(
                path,
                request.method,
                request.getHeader(HttpHeaders.ACCEPT_VERSION) ?: UrlMapping.ANY_VERSION
            )
        } finally {
            RequestContextHolder.requestAttributes = priorAttributes
        }

        // Grails takes the first match that leads somewhere, which may be other than a controller.
        def info = infos.find { it && (it.redirectInfo || it instanceof GrailsControllerUrlMappingInfo || it.viewName || it.URI) }
        info instanceof GrailsControllerUrlMappingInfo ? info.controllerClass.clazz : null
    }
}
