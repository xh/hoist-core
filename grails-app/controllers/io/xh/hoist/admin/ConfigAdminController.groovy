package io.xh.hoist.admin

import io.xh.hoist.config.AppConfig
import io.xh.hoist.security.AccessRequiresRole

@AccessRequiresRole('HOIST_ADMIN_READER')
class ConfigAdminController extends AdminRestController {

    static restTarget = AppConfig
    static trackChanges = true

    def lookupData() {
        renderJSON(
                valueTypes: AppConfig.TYPES,
                groupNames: AppConfig.list().collect{it.groupName}.unique().sort()
        )
    }

    protected void preprocessSubmit(Map submit) {
        submit.lastUpdatedBy = authUsername
    }

}
