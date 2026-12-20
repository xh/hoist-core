/*
 * This file belongs to Hoist, an application development toolkit
 * developed by Extremely Heavy Industries (www.xh.io | info@xh.io)
 *
 * Copyright © 2026 Extremely Heavy Industries Inc.
 */

package io.xh.hoist

import grails.web.mapping.UrlMapping
import grails.web.mapping.UrlMappingInfo
import grails.web.mapping.UrlMappingsHolder
import io.xh.hoist.security.Stateless
import jakarta.servlet.http.HttpServletRequest
import org.springframework.mock.web.MockHttpServletRequest
import org.springframework.web.context.request.RequestContextHolder
import org.springframework.web.context.request.ServletRequestAttributes
import io.xh.hoist.test.HoistSpec

import static io.xh.hoist.TestRoutes.controllerMatch

/** Tests how {@link HoistRoute} resolves a request with Grails' URL mappings. */
class HoistRouteSpec extends HoistSpec {

    @Stateless
    static class OrderApi {}

    static class Orders {}

    UrlMappingsHolder urlMappings = Mock()

    def setup() {
        TestRoutes.use(urlMappings)
    }

    def 'resolves the first controller match, and keeps it on the request'() {
        given:
        def req = new MockHttpServletRequest('POST', '/app/api/orders/list')
        req.contextPath = '/app'
        req.addHeader('Accept-Version', '2.0')

        when:
        def route = HoistRoute.resolve(req)

        then:
        1 * urlMappings.matchAll('/api/orders/list', 'POST', '2.0') >> ([
            null,
            mapping(),
            controllerMatch(OrderApi, 'list'),
            controllerMatch(Orders, 'list')
        ] as UrlMappingInfo[])
        route.controllerClass == OrderApi
        route.name.endsWith('/list')
        route.stateless
        HoistRoute.forRequest(req).is(route)
        HoistRoute.isStateless(req)
    }

    def 'matches any version if the request names none'() {
        when:
        HoistRoute.resolve(new MockHttpServletRequest('GET', '/orders'))

        then:
        1 * urlMappings.matchAll('/orders', 'GET', UrlMapping.ANY_VERSION) >> new UrlMappingInfo[0]
    }

    def 'a request that maps first to a #target has no route'() {
        given:
        def req = new MockHttpServletRequest('GET', '/orders')
        urlMappings.matchAll(*_) >> ([first, controllerMatch(OrderApi, 'list')] as UrlMappingInfo[])

        expect:
        HoistRoute.resolve(req) == null
        HoistRoute.forRequest(req) == null
        !HoistRoute.isStateless(req)

        where:
        target     | first
        'redirect' | mapping(redirect: '/other')
        'view'     | mapping(view: 'orders')
        'URI'      | mapping(uri: '/other')
    }

    def 'Grails sees the request while it matches, and the request context is restored after'() {
        given:
        def req = new MockHttpServletRequest('PUT', '/rest/orders/1')
        HttpServletRequest seen = null

        when:
        HoistRoute.resolve(req)

        then:
        1 * urlMappings.matchAll(*_) >> {
            seen = (RequestContextHolder.requestAttributes as ServletRequestAttributes).request
            new UrlMappingInfo[0]
        }
        seen.is(req)
        RequestContextHolder.requestAttributes == null
    }

    def 'a controller without the annotation is not stateless'() {
        given:
        def req = new MockHttpServletRequest('GET', '/orders')

        when:
        TestRoutes.route(req, Orders, 'list')

        then:
        !HoistRoute.forRequest(req).stateless
        !HoistRoute.isStateless(req)
    }

    // A mapping to no controller: Grails skips one with none of these.
    private static UrlMappingInfo mapping(Map target = [:]) {
        [
            getRedirectInfo: { target.redirect },
            getViewName    : { target.view },
            getURI         : { target.uri }
        ] as UrlMappingInfo
    }
}
