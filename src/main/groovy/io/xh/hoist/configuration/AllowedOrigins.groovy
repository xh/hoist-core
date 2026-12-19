/*
 * This file belongs to Hoist, an application development toolkit
 * developed by Extremely Heavy Industries (www.xh.io | info@xh.io)
 *
 * Copyright © 2026 Extremely Heavy Industries Inc.
 */

package io.xh.hoist.configuration

import groovy.transform.CompileStatic

import static io.xh.hoist.util.InstanceConfigUtils.getInstanceConfig

/**
 * Origins that may call this server from a browser, as set by the `allowedOrigins` instance config.
 * Applied to CORS requests and to all WebSocket handshakes.
 *
 * The config is a comma-separated list of origins or Spring origin patterns, e.g.
 * `https://app.example.com, https://*.example.org:[8080,8081]`. Any origin is allowed if it is not set.
 */
@CompileStatic
class AllowedOrigins {

    /** True if this instance sets its own list. */
    static boolean isConfigured() {
        getInstanceConfig('allowedOrigins')?.trim()
    }

    static List<String> getPatterns() {
        configured ? parse(getInstanceConfig('allowedOrigins')) : ['*']
    }

    /**
     * Split on commas, other than those within a pattern's `[port,port]` list. Accepts a YAML list,
     * which InstanceConfigUtils reads as a string in brackets.
     */
    static List<String> parse(String value) {
        value = value.trim()
        if (value.startsWith('[') && value.endsWith(']')) value = value[1..<-1]
        value.split(/,(?![^\[]*\])/).toList()*.trim().findAll()
    }
}
