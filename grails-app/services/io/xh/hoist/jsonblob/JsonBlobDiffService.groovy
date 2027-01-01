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

/**
 * Applies JSON blobs from another environment to this one, for the Admin Console's
 * "Compare Environments" tool. Creates, updates or deletes each blob to match.
 *
 * @internal - not intended for direct use by applications.
 */
@GrailsCompileStatic
class JsonBlobDiffService extends BaseService implements DataBinder {

    TrackService trackService

    @Transactional
    void applyRemoteValues(List<Map> records) {
        List<Map> auditEntries = []

        records.each {rec ->
            JsonBlob blob = JsonBlob.findByTypeAndOwnerAndNameAndArchivedDate(
                rec.type, rec.owner, rec.name, rec.archivedDate
            )
            Map vals = rec.remoteValue as Map
            String source = rec.source

            // Log before the write, so the last line names the record if a sync fails.
            logDebug('Applying JSON blob', [type: rec.type, owner: rec.owner, name: rec.name, source: source])

            // create new blob based on remote values
            if (!blob) {
                blob = new JsonBlob(vals)
                blob.lastUpdatedBy = authUsername
                blob.save(flush:true)
                auditEntries << auditEntry('Created', blob, source)
                return
            }

            // apply remote values to existing blob
            if (vals) {
                bindData(blob, vals)
                blob.lastUpdatedBy = authUsername
                blob.save(flush:true)
                auditEntries << auditEntry('Updated', blob, source)
                return
            }

            // delete local blob if applying null remote value
            if (!vals) {
                blob.delete(flush:true)
                auditEntries << auditEntry('Deleted', blob, source)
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
        return [
            msg: "$change JSON blob via environment sync",
            category: 'Audit',
            logData: true,
            data: [type: blob.type, owner: blob.owner, name: blob.name, source: source]
        ]
    }
}
