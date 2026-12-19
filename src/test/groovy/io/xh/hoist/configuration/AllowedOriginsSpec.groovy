/*
 * This file belongs to Hoist, an application development toolkit
 * developed by Extremely Heavy Industries (www.xh.io | info@xh.io)
 *
 * Copyright © 2026 Extremely Heavy Industries Inc.
 */

package io.xh.hoist.configuration

import spock.lang.Specification

/** Tests parsing of the `allowedOrigins` instance config, and its use for CORS by {@link RuntimeConfig}. */
class AllowedOriginsSpec extends Specification {

    InstanceConfigOverride instanceConfig = new InstanceConfigOverride()

    def cleanup() {
        instanceConfig.clear()
    }

    def 'any origin is allowed when the config is not set'() {
        expect:
        !AllowedOrigins.configured
        AllowedOrigins.patterns == ['*']
    }

    def 'parses #value'() {
        expect:
        AllowedOrigins.parse(value) == expected

        where:
        value                                         | expected
        'https://a.com'                               | ['https://a.com']
        ' https://a.com , https://b.com:8080,'        | ['https://a.com', 'https://b.com:8080']
        'https://*.a.com:[8080,8081],https://b.com'   | ['https://*.a.com:[8080,8081]', 'https://b.com']
        '[https://a.com, https://b.com]'              | ['https://a.com', 'https://b.com']
        '[https://*.a.com:[8080,8081], https://b.com]' | ['https://*.a.com:[8080,8081]', 'https://b.com']
        '[https://a.com]'                             | ['https://a.com']
        'https://*.a.com:[8080,8081]'                 | ['https://*.a.com:[8080,8081]']
    }

    def 'CORS takes its patterns from the config, and keeps its own without one'() {
        expect:
        !runtimeConfig().grails.cors.containsKey('allowedOriginPatterns')

        when:
        instanceConfig.set('allowedOrigins', 'https://a.com, https://b.com')

        then:
        AllowedOrigins.patterns == ['https://a.com', 'https://b.com']
        runtimeConfig().grails.cors.allowedOriginPatterns == ['https://a.com', 'https://b.com']

        when:
        instanceConfig.set('allowedOrigins', ' ')

        then:
        !runtimeConfig().grails.cors.containsKey('allowedOriginPatterns')
    }

    private ConfigObject runtimeConfig() {
        new ConfigSlurper().parse('io.xh.hoist.configuration.RuntimeConfig.defaultConfig(this)')
    }
}
