/*
 * This file belongs to Hoist, an application development toolkit
 * developed by Extremely Heavy Industries (www.xh.io | info@xh.io)
 *
 * Copyright © 2026 Extremely Heavy Industries Inc.
 */

package io.xh.hoist

import grails.web.mapping.UrlMappingInfo
import grails.web.mapping.UrlMappingsHolder
import io.xh.hoist.util.Utils
import org.grails.core.DefaultGrailsControllerClass
import org.grails.web.mapping.mvc.GrailsControllerUrlMappingInfo

import jakarta.servlet.http.HttpServletRequest

/** URL mappings for specs, which map a request to a controller as Grails' would. */
class TestRoutes {

    /** Register these as the app's URL mappings, which {@link HoistRoute} reads. */
    static void use(UrlMappingsHolder urlMappings) {
        def beanFactory = Utils.appContext.autowireCapableBeanFactory
        if (beanFactory.containsSingleton('grailsUrlMappingsHolder')) beanFactory.destroySingleton('grailsUrlMappingsHolder')
        beanFactory.registerSingleton('grailsUrlMappingsHolder', urlMappings)
    }

    /** Mappings that send each path to the controller `controllerFor` returns, or to none for null. */
    static UrlMappingsHolder mappings(Closure<Class> controllerFor) {
        [matchAll: { String uri, String method, String version ->
            def controller = controllerFor(uri)
            controller ? [controllerMatch(controller, 'index')] as UrlMappingInfo[] : new UrlMappingInfo[0]
        }] as UrlMappingsHolder
    }

    /** Resolve the route of this request to this controller and action, as HoistFilter does. */
    static HoistRoute route(HttpServletRequest request, Class controller, String action = 'index') {
        use([matchAll: { String uri, String method, String version ->
            [controllerMatch(controller, action)] as UrlMappingInfo[]
        }] as UrlMappingsHolder)
        HoistRoute.resolve(request)
    }

    static GrailsControllerUrlMappingInfo controllerMatch(Class controller, String action) {
        def controllerClass = new DefaultGrailsControllerClass(controller),
            info = [
                getControllerName: { controllerClass.logicalPropertyName },
                getActionName    : { action },
                getRedirectInfo  : { null },
                getViewName      : { null },
                getURI           : { null }
            ] as UrlMappingInfo
        new GrailsControllerUrlMappingInfo(controllerClass, info)
    }
}
