package io.xh.hoist.monitor

import groovy.transform.CompileStatic
import io.xh.hoist.json.JSONFormat

@CompileStatic
enum MonitorStatus implements JSONFormat {
    INACTIVE, UNKNOWN, OK, WARN, FAIL

    Object formatForJSON() {
        return toString()
    }

    int getSeverity() {
        return ordinal()
    }

}
