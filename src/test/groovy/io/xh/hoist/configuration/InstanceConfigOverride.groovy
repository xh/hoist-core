/*
 * This file belongs to Hoist, an application development toolkit
 * developed by Extremely Heavy Industries (www.xh.io | info@xh.io)
 *
 * Copyright © 2026 Extremely Heavy Industries Inc.
 */

package io.xh.hoist.configuration

import io.xh.hoist.util.InstanceConfigUtils

/** Sets instance configs for a spec. Call {@link #clear} in `cleanup()`. */
class InstanceConfigOverride {

    private final Map<String, String> originals = [:]

    void set(String key, String value) {
        if (!originals.containsKey(key)) originals[key] = configs[key]
        configs[key] = value
        clearMemoized()
    }

    void clear() {
        originals.each { k, v -> v == null ? configs.remove(k) : configs.put(k, v) }
        originals.clear()
        clearMemoized()
    }

    private static Map<String, String> getConfigs() { readStatic('configs') as Map }

    // `getInstanceConfig` is @Memoized, with its cache held by a generated closure.
    private static void clearMemoized() {
        def name = InstanceConfigUtils.declaredFields*.name.find { it.startsWith('memoizedMethodClosure') },
            closure = readStatic(name),
            field = closure.class.superclass.declaredFields.find { it.name == 'cache' } ?:
                closure.class.declaredFields.find { it.name == 'cache' }
        field.accessible = true
        field.get(closure).clearAll()
    }

    private static Object readStatic(String name) {
        def field = InstanceConfigUtils.getDeclaredField(name)
        field.accessible = true
        field.get(null)
    }
}
