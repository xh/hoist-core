/*
 * This file belongs to Hoist, an application development toolkit
 * developed by Extremely Heavy Industries (www.xh.io | info@xh.io)
 *
 * Copyright © 2026 Extremely Heavy Industries Inc.
 */

package io.xh.hoist.http

import com.sun.net.httpserver.HttpServer
import io.xh.hoist.exception.ExternalHttpException
import io.xh.hoist.json.JSONSerializer
import org.apache.hc.client5.http.classic.methods.HttpGet
import org.apache.hc.client5.http.classic.methods.HttpUriRequestBase
import org.apache.hc.client5.http.impl.classic.CloseableHttpClient
import org.apache.hc.client5.http.impl.classic.CloseableHttpResponse
import org.apache.hc.client5.http.impl.classic.HttpClients
import spock.lang.Shared
import spock.lang.Specification

/**
 * Tests how a failed request reports its URL. With `redactUrls`, the exception message omits the
 * query string, where an API may take a token or key, and the exception carries no cause.
 */
class JSONClientSpec extends Specification {

    @Shared HttpServer server

    def setupSpec() {
        server = HttpServer.create(new InetSocketAddress('127.0.0.1', 0), 0)
        server.createContext('/') { exchange ->
            byte[] body = '{"message": "Not found"}'.bytes
            exchange.sendResponseHeaders(404, body.length)
            exchange.responseBody.withStream { it.write(body) }
        }
        server.start()
    }

    def cleanupSpec() {
        server?.stop(0)
    }

    def 'by default, an error response is reported with its full URL'() {
        given:
        def url = "http://127.0.0.1:${server.address.port}/data?city=Paris&appid=SECRET"

        when:
        new UntracedClient(null, false).executeAsMap(new HttpGet(url))

        then:
        def e = thrown(ExternalHttpException)
        e.message == "Failure calling $url : 404"
    }

    def 'with redactUrls, an error response is reported without the query string of its URL'() {
        given:
        def url = "http://127.0.0.1:${server.address.port}/data?city=Paris&appid=SECRET"

        when:
        new UntracedClient().executeAsMap(new HttpGet(url))

        then:
        def e = thrown(ExternalHttpException)
        e.statusCode == 404
        e.message == "Failure calling http://127.0.0.1:${server.address.port}/data : 404"
        e.cause == null
        !JSONSerializer.serialize(e).contains('SECRET')
    }

    def 'with redactUrls, a transport error is reported without the query string of its URL'() {
        given:
        def url = 'http://api.example.com/data?appid=SECRET'

        when:
        new UntracedClient(new IOException("Request to $url failed")).executeAsMap(new HttpGet(url))

        then:
        def e = thrown(ExternalHttpException)
        e.statusCode == null
        e.message == 'Failure calling http://api.example.com/data : ' +
            'Request to http://api.example.com/data failed'
        e.cause == null
        !JSONSerializer.serialize(e).contains('SECRET')
    }

    // Skips the trace span, which needs Hoist's telemetry services, and can fail as a transport error would.
    static class UntracedClient extends JSONClient {
        final Throwable failure

        UntracedClient(Throwable failure = null, boolean redactUrls = true) {
            super(HttpClients.createDefault(), null, redactUrls)
            this.failure = failure
        }

        @Override
        protected CloseableHttpResponse executeRaw(CloseableHttpClient client, HttpUriRequestBase method) {
            if (failure) throw failure
            return client.execute(method)
        }
    }
}
