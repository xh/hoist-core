/*
 * This file belongs to Hoist, an application development toolkit
 * developed by Extremely Heavy Industries (www.xh.io | info@xh.io)
 *
 * Copyright © 2026 Extremely Heavy Industries Inc.
 */

package io.xh.hoist.pref

import grails.compiler.GrailsCompileStatic
import grails.gorm.transactions.Transactional
import grails.web.databinding.DataBinder
import io.xh.hoist.BaseService
import io.xh.hoist.track.TrackService

/**
 * Applies preference definitions from another environment to this one, for the Admin Console's
 * "Compare Environments" tool. Creates, updates or deletes each definition to match.
 *
 * @internal - not intended for direct use by applications.
 */
@GrailsCompileStatic
class PrefDiffService extends BaseService implements DataBinder {

    TrackService trackService

    @Transactional
    void applyRemoteValues(List<Map> records) {
        List<Map> auditEntries = []

        records.each {rec ->
            Preference pref = Preference.findByName(rec.name)
            Map vals = rec.remoteValue as Map
            String source = rec.source

            // Log before the write, so the last line names the record if a sync fails.
            logDebug('Applying preference', [name: rec.name, source: source])

            // create new pref based on remote values
            if (!pref) {
                pref = new Preference(vals)
                pref.lastUpdatedBy = authUsername
                pref.save(flush:true)
                auditEntries << auditEntry('Created', pref, source)
                return
            }

            // apply remote values to existing pref
            if (vals) {
                bindData(pref, vals)
                pref.lastUpdatedBy = authUsername
                pref.save(flush:true)
                auditEntries << auditEntry('Updated', pref, source)
                return
            }

            // delete local pref if applying null remote value
            if (!vals) {
                pref.delete(flush:true)
                auditEntries << auditEntry('Deleted', pref, source)
                return
            }
        }

        trackService.trackAll(auditEntries)
    }

    //------------------------
    // Implementation
    //------------------------
    private Map auditEntry(String change, Preference pref, String source) {
        return [
            msg: "$change preference via environment sync",
            category: 'Audit',
            logData: true,
            data: [name: pref.name, source: source]
        ]
    }
}
