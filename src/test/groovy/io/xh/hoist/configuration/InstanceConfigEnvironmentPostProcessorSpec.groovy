/*
 * This file belongs to Hoist, an application development toolkit
 * developed by Extremely Heavy Industries (www.xh.io | info@xh.io)
 *
 * Copyright © 2026 Extremely Heavy Industries Inc.
 */

package io.xh.hoist.configuration

import grails.web.mapping.cors.GrailsCorsConfiguration
import org.springframework.boot.context.properties.bind.Bindable
import org.springframework.boot.context.properties.bind.Binder
import org.springframework.core.env.MapPropertySource
import org.springframework.core.env.StandardEnvironment
import org.springframework.core.env.SystemEnvironmentPropertySource
import spock.lang.Specification

import static org.springframework.core.env.StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME

/** Tests that {@link InstanceConfigEnvironmentPostProcessor} applies instance config as application config. */
class InstanceConfigEnvironmentPostProcessorSpec extends Specification {

    StandardEnvironment env = new StandardEnvironment()

    def setup() {
        setEnvVars([:])
        env.propertySources.addLast(new MapPropertySource('application.groovy', [
            'grails.cors.allowedOriginPatterns[0]': 'https://app.com',
            'grails.cors.allowedOriginPatterns[1]': 'https://app.org'
        ] as Map<String, Object>))
    }

    def 'a dotted instance config replaces the app config'() {
        when:
        apply('grails.cors.allowedOriginPatterns': 'https://a.com, https://*.b.com')

        then:
        cors().allowedOriginPatterns == ['https://a.com', 'https://*.b.com']
    }

    def 'the app config applies without an instance config'() {
        when:
        apply(dbHost: 'localhost')

        then:
        cors().allowedOriginPatterns == ['https://app.com', 'https://app.org']
    }

    def 'keys without a dot are not applied'() {
        when:
        def keys = apply(dbPassword: 'secret', 'server.port': '8081')

        then:
        keys == ['server.port'] as Set
        env.getProperty('dbPassword') == null
        env.getProperty('server.port') == '8081'
    }

    def 'an environment variable outranks the instance config'() {
        given:
        setEnvVars(GRAILS_CORS_ALLOWEDORIGINPATTERNS: 'https://env.com')

        when:
        apply('grails.cors.allowedOriginPatterns': 'https://a.com')

        then:
        cors().allowedOriginPatterns == ['https://env.com']
    }

    //-------------------
    // Implementation
    //-------------------
    private Set<String> apply(Map<String, String> configs) {
        InstanceConfigEnvironmentPostProcessor.apply(env, configs)
    }

    private GrailsCorsConfiguration cors() {
        Binder.get(env).bind('grails.cors', Bindable.ofInstance(new GrailsCorsConfiguration())).get()
    }

    private void setEnvVars(Map<String, Object> vars) {
        env.propertySources.replace(
            SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME,
            new SystemEnvironmentPropertySource(SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME, vars)
        )
    }
}
