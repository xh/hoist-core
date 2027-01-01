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

@GrailsCompileStatic
class PrefDiffService extends BaseService implements DataBinder {

    TrackService trackService

    @Transactional
    void applyRemoteValues(List<Map> records) {
        List<Map> auditEntries = []

        records.each {rec ->
            Preference pref = Preference.findByName(rec.name as String)
            Map vals = rec.remoteValue as Map
            String source = rec.source

            // create new pref based on remote values
            if (!pref) {
                pref = new Preference(vals)
                pref.lastUpdatedBy = authUsername
                pref.save(flush:true)
                logInfo("Pref '${pref.name}' created")
                auditEntries << auditEntry('created', pref, source)
                return
            }

            // apply remote values to existing pref
            if (vals) {
                bindData(pref, vals)
                pref.lastUpdatedBy = authUsername
                pref.save(flush:true)
                logInfo("Pref '${pref.name}' updated")
                auditEntries << auditEntry('updated', pref, source)
                return
            }

            // delete local pref if applying null remote value
            if (!vals) {
                def name = pref.name
                pref.delete(flush:true)
                logInfo("Pref '${name}' deleted")
                auditEntries << auditEntry('deleted', pref, source)
                return
            }
        }

        trackService.trackAll(auditEntries)
    }

    //------------------------
    // Implementation
    //------------------------
    private Map auditEntry(String change, Preference pref, String source) {
        String link = change == 'deleted' ? 'to match' : 'from',
               msg = "${change.capitalize()} preference '${pref.name}' $link ${source ?: 'another environment'}"
        return [
            msg: msg,
            category: 'Audit',
            data: [change: change, name: pref.name, source: source]
        ]
    }
}
