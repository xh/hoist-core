/*
 * This file belongs to Hoist, an application development toolkit
 * developed by Extremely Heavy Industries (www.xh.io | info@xh.io)
 *
 * Copyright © 2026 Extremely Heavy Industries Inc.
 */

package io.xh.hoist.configuration

import groovy.transform.CompileStatic
import io.xh.hoist.util.InstanceConfigUtils
import org.springframework.boot.EnvironmentPostProcessor
import org.springframework.boot.SpringApplication
import org.springframework.boot.context.config.ConfigDataEnvironmentPostProcessor
import org.springframework.core.Ordered
import org.springframework.core.env.ConfigurableEnvironment
import org.springframework.core.env.MapPropertySource

import static org.springframework.core.env.StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME

/**
 * Applies instance config entries with a dotted key, such as `grails.cors.allowedOriginPatterns`,
 * as application config. They outrank `application.groovy` and `runtime.groovy`, but not
 * environment variables or system properties.
 */
@CompileStatic
class InstanceConfigEnvironmentPostProcessor implements EnvironmentPostProcessor, Ordered {

    static final String SOURCE_NAME = 'hoistInstanceConfig'

    // After Boot loads application.groovy and runtime.groovy, before beans bind their config.
    int getOrder() {
        ConfigDataEnvironmentPostProcessor.ORDER + 1
    }

    void postProcessEnvironment(ConfigurableEnvironment env, SpringApplication app) {
        def keys = apply(env, InstanceConfigUtils.fileConfigs)
        if (keys) println "InstanceConfigUtils [INFO] | Applied ${keys.size()} application configs | ${keys.join(', ')}"
    }

    /** Add the dotted entries of `configs` to `env`, returning their keys. */
    static Set<String> apply(ConfigurableEnvironment env, Map<String, String> configs) {
        Map<String, Object> props = configs.findAll { k, v -> k.contains('.') } as Map<String, Object>
        if (!props) return [] as Set

        def sources = env.propertySources,
            source = new MapPropertySource(SOURCE_NAME, props)
        if (sources.contains(SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME)) {
            sources.addAfter(SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME, source)
        } else {
            sources.addFirst(source)
        }
        props.keySet()
    }
}
