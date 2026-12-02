/*
 * This file belongs to Hoist, an application development toolkit
 * developed by Extremely Heavy Industries ([www.xh.io](https://www.xh.io) | info@xh.io)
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
import spock.lang.AutoCleanup
import spock.lang.Shared
import spock.lang.Specification

/**
 * Tests how a failed request reports its URL. With `redactUrls`, it never reports the secrets the
 * URL may carry - apps commonly pass API keys as query parameters, and the exception message and
 * its cause both reach the client.
 */
class JSONClientSpec extends Specification {

    @Shared @AutoCleanup('stop') HttpServer server

    def setupSpec() {
        server = HttpServer.create(new InetSocketAddress('127.0.0.1', 0), 0)
        server.createContext('/') { exchange ->
            byte[] body = '{"message": "Not found"}'.bytes
            exchange.sendResponseHeaders(404, body.length)
            exchange.responseBody.withStream { it.write(body) }
        }
        server.start()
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

    def 'with redactUrls, an error response is reported without the query values of its URL'() {
        given:
        def url = "http://127.0.0.1:${server.address.port}/data?city=Paris&appid=SECRET"

        when:
        new UntracedClient().executeAsMap(new HttpGet(url))

        then:
        def e = thrown(ExternalHttpException)
        e.statusCode == 404
        e.message == "Failure calling http://127.0.0.1:${server.address.port}/data?city=***&appid=*** : 404"
        !JSONSerializer.serialize(e).contains('SECRET')
    }

    def 'with redactUrls, a transport error is reported without the query values of its URL'() {
        given:
        def url = 'http://api.example.com/data?appid=SECRET'

        when:
        new UntracedClient(new IOException("Request to $url failed")).executeAsMap(new HttpGet(url))

        then:
        def e = thrown(ExternalHttpException)
        e.statusCode == null
        e.message == 'Failure calling http://api.example.com/data?appid=*** : ' +
            'Request to http://api.example.com/data?appid=*** failed'
        e.cause.message == 'java.io.IOException: Request to http://api.example.com/data?appid=*** failed'
        !JSONSerializer.serialize(e).contains('SECRET')
    }

    def 'with redactUrls, a transport error that does not repeat the URL keeps its cause'() {
        given:
        def failure = new UnknownHostException('api.example.com')

        when:
        new UntracedClient(failure).executeAsMap(new HttpGet('http://api.example.com/data?appid=SECRET'))

        then:
        def e = thrown(ExternalHttpException)
        e.cause.is(failure)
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
