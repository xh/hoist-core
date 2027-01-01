/*
 * This file belongs to Hoist, an application development toolkit
 * developed by Extremely Heavy Industries (www.xh.io | info@xh.io)
 *
 * Copyright © 2026 Extremely Heavy Industries Inc.
 */

package io.xh.hoist.security

import grails.web.mapping.UrlMapping
import grails.web.mapping.UrlMappingInfo
import grails.web.mapping.UrlMappingsHolder
import io.xh.hoist.test.HoistSpec
import io.xh.hoist.websocket.HoistWebSocketEndpoint
import jakarta.servlet.http.HttpServletRequest
import org.springframework.context.ApplicationContext
import org.springframework.mock.web.MockHttpServletRequest
import org.springframework.web.context.request.RequestContextHolder
import org.springframework.web.context.request.ServletRequestAttributes
import org.springframework.web.socket.WebSocketHandler

import static io.xh.hoist.security.TestRoutes.controllerMatch

/** Tests how {@link StatelessRouting} finds stateless endpoints, and resolves requests to them. */
class StatelessRoutingSpec extends HoistSpec {

    @Stateless
    static class OrderApi {}

    static class InheritedOrderApi extends OrderApi {}

    static class Orders {}

    static class Feed implements HoistWebSocketEndpoint {
        String path
        WebSocketHandler handler
    }

    @Stateless
    static class StatelessFeed extends Feed {}

    UrlMappingsHolder urlMappings = Mock()

    def setup() {
        TestRoutes.use(urlMappings)
        urlMappings.matchAll(*_) >> new UrlMappingInfo[0]
    }

    def 'finds the stateless controllers, including by inheritance, and the stateless WebSocket endpoints'() {
        given:
        def app = TestRoutes.appWithControllers(grailsApplication, OrderApi, InheritedOrderApi, Orders)
        StatelessRouting.init(app, contextWith(new StatelessFeed(path: '/feed'), new Feed(path: '/other')))

        when:
        StatelessRouting.markStateless(new MockHttpServletRequest('GET', '/orders'))

        then:
        1 * urlMappings.matchAll(*_) >> ([controllerMatch(InheritedOrderApi)] as UrlMappingInfo[])

        expect:
        isStateless('/feed')
        !isStateless('/other')
    }

    def 'marks a request whose first match is a stateless controller'() {
        given:
        TestRoutes.useStatelessControllers(OrderApi)
        def req = new MockHttpServletRequest('POST', '/app/api/orders/list')
        req.contextPath = '/app'
        req.addHeader('Accept-Version', '2.0')

        when:
        StatelessRouting.markStateless(req)

        then:
        1 * urlMappings.matchAll('/api/orders/list', 'POST', '2.0') >> ([
            null,
            mapping(),
            controllerMatch(OrderApi),
            controllerMatch(Orders)
        ] as UrlMappingInfo[])
        StatelessRouting.isStateless(req)
    }

    def 'a request whose first match is another controller is not stateless'() {
        given:
        TestRoutes.useStatelessControllers(OrderApi)
        def req = new MockHttpServletRequest('GET', '/orders')

        when:
        StatelessRouting.markStateless(req)

        then:
        1 * urlMappings.matchAll(*_) >> ([controllerMatch(Orders), controllerMatch(OrderApi)] as UrlMappingInfo[])
        !StatelessRouting.isStateless(req)
    }

    def 'matches any version if the request names none'() {
        given:
        TestRoutes.useStatelessControllers(OrderApi)

        when:
        StatelessRouting.markStateless(new MockHttpServletRequest('GET', '/orders'))

        then:
        1 * urlMappings.matchAll('/orders', 'GET', UrlMapping.ANY_VERSION) >> new UrlMappingInfo[0]
    }

    def 'a request whose first match is a #target is not stateless'() {
        given:
        TestRoutes.useStatelessControllers(OrderApi)
        def req = new MockHttpServletRequest('GET', '/orders')
        urlMappings.matchAll(*_) >> ([first, controllerMatch(OrderApi)] as UrlMappingInfo[])

        when:
        StatelessRouting.markStateless(req)

        then:
        !StatelessRouting.isStateless(req)

        where:
        target     | first
        'redirect' | mapping(redirect: '/other')
        'view'     | mapping(view: 'orders')
        'URI'      | mapping(uri: '/other')
    }

    def 'an app with no stateless controllers matches no request'() {
        given:
        def req = new MockHttpServletRequest('GET', '/orders')

        when:
        StatelessRouting.markStateless(req)

        then:
        0 * urlMappings.matchAll(*_)
        !StatelessRouting.isStateless(req)
    }

    def 'a request to a stateless WebSocket endpoint is stateless, and is not matched'() {
        given:
        StatelessRouting.init(grailsApplication, contextWith(new StatelessFeed(path: '/feed')))
        def req = new MockHttpServletRequest('GET', '/app/feed')
        req.contextPath = '/app'

        when:
        StatelessRouting.markStateless(req)

        then:
        0 * urlMappings.matchAll(*_)
        StatelessRouting.isStateless(req)
    }

    def 'Grails sees the request while it matches, and the request context is restored after'() {
        given:
        TestRoutes.useStatelessControllers(OrderApi)
        def req = new MockHttpServletRequest('PUT', '/rest/orders/1')
        HttpServletRequest seen = null

        when:
        StatelessRouting.markStateless(req)

        then:
        1 * urlMappings.matchAll(*_) >> {
            seen = (RequestContextHolder.requestAttributes as ServletRequestAttributes).request
            new UrlMappingInfo[0]
        }
        seen.is(req)
        RequestContextHolder.requestAttributes == null
    }

    //-------------------
    // Implementation
    //-------------------
    private static boolean isStateless(String path) {
        def req = new MockHttpServletRequest('GET', path)
        StatelessRouting.markStateless(req)
        StatelessRouting.isStateless(req)
    }

    private static ApplicationContext contextWith(HoistWebSocketEndpoint... endpoints) {
        def beans = endpoints.collectEntries { [it.path, it] }
        [getBeansOfType: { Class type, boolean includeNonSingletons, boolean allowEagerInit -> beans }] as ApplicationContext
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
