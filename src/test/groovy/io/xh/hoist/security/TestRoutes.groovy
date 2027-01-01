/*
 * This file belongs to Hoist, an application development toolkit
 * developed by Extremely Heavy Industries (www.xh.io | info@xh.io)
 *
 * Copyright © 2026 Extremely Heavy Industries Inc.
 */

package io.xh.hoist.security

import grails.core.GrailsApplication
import grails.core.GrailsClass
import grails.web.mapping.UrlMappingInfo
import grails.web.mapping.UrlMappingsHolder
import io.xh.hoist.util.Utils
import org.grails.core.DefaultGrailsControllerClass
import org.grails.core.artefact.ControllerArtefactHandler
import org.grails.web.mapping.mvc.GrailsControllerUrlMappingInfo

import jakarta.servlet.http.HttpServletRequest

/** URL mappings for specs, which map a request to a controller as Grails' would. */
class TestRoutes {

    /** Register these as the app's URL mappings, which {@link StatelessRouting} reads. */
    static void use(UrlMappingsHolder urlMappings) {
        def beanFactory = Utils.appContext.autowireCapableBeanFactory
        if (beanFactory.containsSingleton('grailsUrlMappingsHolder')) beanFactory.destroySingleton('grailsUrlMappingsHolder')
        beanFactory.registerSingleton('grailsUrlMappingsHolder', urlMappings)
    }

    /** Mappings that send each path to the controller `controllerFor` returns, or to none for null. */
    static UrlMappingsHolder mappings(Closure<Class> controllerFor) {
        [matchAll: { String uri, String method, String version ->
            def controller = controllerFor(uri)
            controller ? [controllerMatch(controller)] as UrlMappingInfo[] : new UrlMappingInfo[0]
        }] as UrlMappingsHolder
    }

    /** Make these the app's stateless controllers, as the startup scan would find them. */
    static void useStatelessControllers(Class... controllers) {
        StatelessRouting.init(appWithControllers(Utils.grailsApplication, controllers), Utils.appContext)
    }

    /**
     * An app with these controllers, for the scan of {@link StatelessRouting#init}. Specs share one
     * `GrailsApplication`, so add none to it.
     */
    static GrailsApplication appWithControllers(GrailsApplication app, Class... controllers) {
        new AppWithControllers(app: app, controllers: controllers.collect { new DefaultGrailsControllerClass(it) })
    }

    /** Resolve this request as routed to this stateless controller, as HoistFilter does. */
    static void routeStateless(HttpServletRequest request, Class controller) {
        useStatelessControllers(controller)
        use(mappings { controller })
        StatelessRouting.markStateless(request)
    }

    static GrailsControllerUrlMappingInfo controllerMatch(Class controller, String action = 'index') {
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

    private static class AppWithControllers implements GrailsApplication {
        @Delegate GrailsApplication app
        List<GrailsClass> controllers

        GrailsClass[] getArtefacts(String type) {
            type == ControllerArtefactHandler.TYPE ? controllers as GrailsClass[] : app.getArtefacts(type)
        }
    }
}
