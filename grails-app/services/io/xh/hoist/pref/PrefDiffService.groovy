/*
 * This file belongs to Hoist, an application development toolkit
 * developed by Extremely Heavy Industries (www.xh.io | info@xh.io)
 *
 * Copyright © 2026 Extremely Heavy Industries Inc.
 */

package io.xh.hoist.pref

import grails.gorm.transactions.Transactional
import grails.web.databinding.DataBinder
import io.xh.hoist.BaseService

class PrefDiffService extends BaseService implements DataBinder {

    def trackService

    @Transactional
    void applyRemoteValues(List records) {
        List<Map> auditEntries = []

        records.each {rec ->
            def pref = Preference.findByName(rec.name),
                vals = rec.remoteValue

            // create new pref based on remote values
            if (!pref) {
                pref = new Preference(vals)
                pref.lastUpdatedBy = authUsername
                pref.save(flush:true)
                logInfo("Pref '${pref.name}' created")
                auditEntries << auditEntry('created', pref, rec)
                return
            }

            // apply remote values to existing pref
            if (vals) {
                bindData(pref, vals)
                pref.lastUpdatedBy = authUsername
                pref.save(flush:true)
                logInfo("Pref '${pref.name}' updated")
                auditEntries << auditEntry('updated', pref, rec)
                return
            }

            // delete local pref if applying null remote value
            if (!vals) {
                def name = pref.name
                pref.delete(flush:true)
                logInfo("Pref '${name}' deleted")
                auditEntries << auditEntry('deleted', pref, rec)
                return
            }
        }

        trackService.trackAll(auditEntries)
    }

    //------------------------
    // Implementation
    //------------------------
    private Map auditEntry(String change, Preference pref, Map rec) {
        String link = change == 'deleted' ? 'to match' : 'from',
               msg = "${change.capitalize()} preference '${pref.name}' $link ${rec.source ?: 'another environment'}"
        return [
            msg: msg,
            category: 'Audit',
            data: [change: change, name: pref.name, source: rec.source]
        ]
    }
}
