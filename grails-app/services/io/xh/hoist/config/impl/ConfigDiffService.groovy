/*
 * This file belongs to Hoist, an application development toolkit
 * developed by Extremely Heavy Industries (www.xh.io | info@xh.io)
 *
 * Copyright © 2026 Extremely Heavy Industries Inc.
 */

package io.xh.hoist.config.impl

import grails.compiler.GrailsCompileStatic
import grails.gorm.transactions.Transactional
import grails.web.databinding.DataBinder
import io.xh.hoist.BaseService
import io.xh.hoist.config.AppConfig
import io.xh.hoist.track.TrackService

/**
 * Internal support service backing the Admin Console's config diff/import workflow — applies
 * a batch of remote `AppConfig` values onto the local database (creating, updating, or
 * deleting rows to match the supplied snapshot).
 *
 * @internal - not intended for direct use by applications.
 */
@GrailsCompileStatic
class ConfigDiffService extends BaseService implements DataBinder {

    TrackService trackService

    @Transactional
    void applyRemoteValues(List<Map> records) {
        List<Map> auditEntries = []

        records.each {rec ->
            AppConfig config = AppConfig.findByName(rec.name as String)
            Map vals = rec.remoteValue as Map
            String source = rec.source

            // create new config based on remote values
            if (!config) {
                config = new AppConfig(vals)
                config.lastUpdatedBy = authUsername
                config.save(flush: true, failOnError: true)
                logInfo("Config '${config.name}' created")
                auditEntries << auditEntry('created', config, source)
                return
            }

            // apply remote values to existing config
            if (vals) {
                bindData(config, vals)
                config.lastUpdatedBy = authUsername
                config.save(flush: true, failOnError: true)
                logInfo("Config '${config.name}' updated")
                auditEntries << auditEntry('updated', config, source)
                return
            }

            // delete local config if applying null remote value
            if (!vals) {
                def name = config.name
                config.delete(flush:true)
                logInfo("Config '${name}' deleted")
                auditEntries << auditEntry('deleted', config, source)
                return
            }
        }

        trackService.trackAll(auditEntries)
    }

    //------------------------
    // Implementation
    //------------------------
    private Map auditEntry(String change, AppConfig config, String source) {
        String link = change == 'deleted' ? 'to match' : 'from',
               msg = "${change.capitalize()} config '${config.name}' $link ${source ?: 'another environment'}"
        return [
            msg: msg,
            category: 'Audit',
            data: [change: change, name: config.name, source: source]
        ]
    }
}
