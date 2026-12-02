/*
 * This file belongs to Hoist, an application development toolkit
 * developed by Extremely Heavy Industries (www.xh.io | info@xh.io)
 *
 * Copyright © 2026 Extremely Heavy Industries Inc.
 */

package io.xh.hoist.http

import groovy.transform.CompileStatic

import jakarta.servlet.http.HttpServletResponse

@CompileStatic
class HttpUtils {

    private static final String REDACTED = '***'

    static setResponseCache(HttpServletResponse response, int minutes) {
        minutes = Math.max(0, minutes)

        long maxAgeSecs = 60 * minutes

        String cacheControl = (minutes == 0 ? 'no-cache' : 'public, max-age=' + maxAgeSecs)
        response.setHeader('Cache-Control', cacheControl)

        long expiresMs = System.currentTimeMillis() + (maxAgeSecs * 1000)
        response.setDateHeader('Expires', expiresMs);
    }

    /**
     * Render a URI for exception messages, logs and trace tags, without the secrets it may carry.
     *
     * Query parameter names are kept and their values replaced with `***`, as APIs commonly take
     * keys and tokens as query parameters under names no list of sensitive terms could anticipate
     * (e.g. `appid`, `apiKey`, `sig`). A parameter with no `=` is replaced whole. User info
     * (`user:password@`) and the fragment are dropped. The path is kept as is.
     */
    static String redactUrl(URI uri) {
        if (uri == null) return null

        def ret = new StringBuilder()
        if (uri.scheme) ret.append(uri.scheme).append(':')
        if (uri.host) {
            ret.append('//').append(uri.host)
            if (uri.port >= 0) ret.append(':').append(uri.port)
        } else if (uri.rawAuthority) {
            // Authority that java.net.URI could not parse as server-based - drop any user info.
            String authority = uri.rawAuthority
            ret.append('//').append(authority.substring(authority.lastIndexOf('@') + 1))
        }
        if (uri.rawPath) ret.append(uri.rawPath)
        if (uri.rawQuery != null) {
            List<String> params = uri.rawQuery.split('&').collect { String param ->
                int idx = param.indexOf('=')
                idx < 0 ? REDACTED : param.substring(0, idx + 1) + REDACTED
            }
            ret.append('?').append(params.join('&'))
        }
        return ret.toString()
    }

    static List parseHostPort(String str) {
        if (str.contains(':')) {
            String[] parts = str.split(':')
            return [parts[0], parts[1] as Integer]
        } else {
            return [str, null]
        }
    }

}
