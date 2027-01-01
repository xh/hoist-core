package io.xh.hoist.admin

import io.xh.hoist.monitor.Monitor
import io.xh.hoist.monitor.MonitorMetricType
import io.xh.hoist.security.AccessRequiresRole

@AccessRequiresRole('HOIST_ADMIN_READER')
class MonitorAdminController extends AdminRestController {

    static restTarget = Monitor
    static trackChanges = true

    def lookupData() {
        renderJSON(metricTypes: MonitorMetricType.values()*.name())
    }

    protected void preprocessSubmit(Map submit) {
        submit.lastUpdatedBy = authUsername
    }
}
