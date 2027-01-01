package io.xh.hoist.telemetry.metric

import groovy.transform.CompileStatic

/**
 * Internal storage type for {@link MetricsService#configureCounter} - holds the description
 * captured at init time so it can be surfaced in the admin metrics view.
 * @internal
 */
@CompileStatic
class CounterSpec {
    String name
    String description
    Map<String, String> tags
}
