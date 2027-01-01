/*
 * This file belongs to Hoist, an application development toolkit
 * developed by Extremely Heavy Industries (www.xh.io | info@xh.io)
 *
 * Copyright © 2026 Extremely Heavy Industries Inc.
 */
package io.xh.hoist.jsonblob

import grails.compiler.GrailsCompileStatic
import grails.gorm.transactions.Transactional
import grails.web.databinding.DataBinder
import io.xh.hoist.BaseService
import io.xh.hoist.track.TrackService

@GrailsCompileStatic
class JsonBlobDiffService extends BaseService implements DataBinder {

    TrackService trackService

    @Transactional
    void applyRemoteValues(List<Map> records) {
        List<Map> auditEntries = []

        records.each {rec ->
            JsonBlob blob = JsonBlob.findByTypeAndOwnerAndNameAndArchivedDate(rec.type, rec.owner, rec.name, rec.archivedDate)
            Map vals = rec.remoteValue as Map
            String source = rec.source

            // create new blob based on remote values
            if (!blob) {
                blob = new JsonBlob(vals)
                blob.lastUpdatedBy = authUsername
                blob.save(flush:true)
                logInfo("JsonBlob '${blob.name}' created")
                auditEntries << auditEntry('created', blob, source)
                return
            }

            // apply remote values to existing config
            if (vals) {
                bindData(blob, vals)
                blob.lastUpdatedBy = authUsername
                blob.save(flush:true)
                logInfo("JsonBlob '${blob.name}' updated")
                auditEntries << auditEntry('updated', blob, source)
                return
            }

            // delete local blob if applying null remote value
            if (!vals) {
                def name = blob.name
                blob.delete(flush:true)
                logInfo("JsonBlob '${name}' deleted")
                auditEntries << auditEntry('deleted', blob, source)
                return
            }
        }

        trackService.trackAll(auditEntries)
    }

    //------------------------
    // Implementation
    //------------------------
    // A blob name is unique only within its type and owner, so the data carries all three.
    private Map auditEntry(String change, JsonBlob blob, String source) {
        String link = change == 'deleted' ? 'to match' : 'from',
               msg = "${change.capitalize()} JSON blob '${blob.name}' $link ${source ?: 'another environment'}"
        return [
            msg: msg,
            category: 'Audit',
            data: [change: change, type: blob.type, owner: blob.owner, name: blob.name, source: source]
        ]
    }
}
