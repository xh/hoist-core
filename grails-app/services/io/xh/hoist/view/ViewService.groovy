/*
 * This file belongs to Hoist, an application development toolkit
 * developed by Extremely Heavy Industries (www.xh.io | info@xh.io)
 *
 * Copyright © 2026 Extremely Heavy Industries Inc.
 */

package io.xh.hoist.view

import grails.gorm.transactions.Transactional
import groovy.transform.CompileDynamic
import groovy.transform.CompileStatic
import io.xh.hoist.BaseService
import io.xh.hoist.exception.ExceptionHandler
import io.xh.hoist.exception.RoutineRuntimeException
import io.xh.hoist.jsonblob.JsonBlob
import io.xh.hoist.jsonblob.JsonBlobService
import io.xh.hoist.track.TrackService
import io.xh.hoist.util.Utils
import org.springframework.dao.OptimisticLockingFailureException

import static io.xh.hoist.json.JSONParser.parseObject
import static io.xh.hoist.util.GormUtils.withWriteConflictRetry

/**
 * Service to manage state for the Hoist React `ViewManager` component.
 *
 * Views are intended to store application-defined state - e.g. persisted grid or dashboard layouts.
 * They are persisted as JSONBlobs, with a `type` - e.g. "portfolioGrid" - defined by the app
 * developer to distinguish a library of views that should be loaded together into a view manager
 * for selection by the user.
 *
 * An optional `viewInstance` parameter can be used to distinguish between multiple view managers
 * used within a single app that should all display the same `type` of view, but maintain distinct
 * preferences as to the last-selected view.
 *
 * Provides read/update access to both saved views themselves as well as an additional state blob
 * to track user-specific preferences across views for the given type.
 */
@CompileStatic
class ViewService extends BaseService {

    JsonBlobService jsonBlobService
    TrackService trackService

    /** Name for system-managed sidecar blob to store user-specific state/preferences. */
    static final String STATE_BLOB_NAME = 'xhUserState';

    //----------------------------
    // ViewManager state + support
    //-----------------------------
    /**
     * Get all accessible views (without value) + user-specific state, along with whether the user
     * may create and manage global views of this type.
     */
    Map getAllData(String type, String viewInstance, String username = username) {
        def blobs = jsonBlobService.list(type, username).split { it.name == STATE_BLOB_NAME }
        def (rawState, views) = [blobs[0], blobs[1]]

        return [
            state         : getStateFromBlob(rawState ? rawState.first() : null, viewInstance),
            views         : views*.formatForClient(false),
            manageGlobal  : jsonBlobService.canWriteGlobal(type, username)
        ]
    }

    /**
     * Update user-specific state/preferences for this view type:
     *      - `currentView` - the last-selected view for this user, keyed by `viewInstance`
     *      - `userPinned` - map of view tokens to booleans, recording explicit pinning/unpinning of views by the user.
     *      - `autoSave` - boolean indicating whether the user has enabled auto-save for this view type.
     *
     * These user preferences are stored alongside and loaded/refreshed with views to keep them in
     * sync with the views themselves.
     *
     * Updates are partial merges, read and written in one transaction. Overlapping updates for the
     * same user and type, including two that both create the state blob, conflict in the database.
     * The losing update is retried against the winner's state, so both apply. Within a caller's
     * transaction there is no retry, and a conflict fails that transaction. See
     * {@link io.xh.hoist.util.GormUtils#withWriteConflictRetry}.
     */
    Map updateState(String type, String viewInstance, Map update, String username = username) {
        withWriteConflictRetry(JsonBlob) {
            def currBlob = jsonBlobService.find(type, STATE_BLOB_NAME, username, username),
                currValue = parseObject(currBlob?.value),
                newValue = [
                    currentView: currValue?.currentView ?: [:],
                    userPinned : currValue?.userPinned ?: [:],
                    autoSave   : currValue?.autoSave ?: false
                ]

            if (update.containsKey('currentView')) newValue.currentView[viewInstance] = update.currentView
            if (update.containsKey('userPinned')) (newValue.userPinned as Map).putAll(update.userPinned as Map)
            if (update.containsKey('autoSave')) newValue.autoSave = update.autoSave

            // Ensure that userPinned only contains tokens for views that exist
            if (newValue.userPinned) {
                Map userPinned = newValue.userPinned as Map
                userPinned.keySet().retainAll(jsonBlobService.listTokens(type, username))
            }

            def blob = jsonBlobService.createOrUpdate(type, STATE_BLOB_NAME, [value: newValue], username)
            if (!currBlob) ensureNotStale(blob)
            return getStateFromBlob(blob, viewInstance)
        }
    }

    Map clearAllState() {
        jsonBlobService.deleteByNameAndOwner(STATE_BLOB_NAME, username)
    }


    //---------------------------
    // Individual View management
    //----------------------------
    /** Fetch the latest version of a view. */
    Map get(String token, String username = username) {
        jsonBlobService.get(token, username).formatForClient(true)
    }

    /** Create a new view.    */
    @Transactional
    Map create(Map data, String username = username) {
        def isShared = data.isShared,
            isGlobal = data.isGlobal,
            meta = isGlobal ? [group: data.group] : [group: data.group, isShared: isShared]

        def ret = jsonBlobService.create([
                type       : data.type,
                name       : data.name,
                description: data.description,
                owner      : isGlobal ? null : username,
                acl        : isGlobal || isShared  ? '*' : null,
                meta       : meta,
                value      : data.value
            ], username)

        if (data.containsKey('isPinned')) {
            updatePinned(ret.type, [ret.token], data.isPinned, username)
        }

        trackChange('Created View', ret)
        ret.formatForClient(true)
    }

    /**
     * Update a view's metadata.
     *
     * Supported keys in `data` include `name`, `description`, `group`, `isGlobal`, `isShared` and
     * `isPinned`. Groups are slash-delimited paths supporting unlimited nesting (e.g.
     * "Reports/Sales/Monthly"); this moves the single view in question into the given group. See
     * {@link #renameGroup} to rename or re-parent a group across all of the views within it.
     */
    @Transactional
    Map updateInfo(String token, Map data, String username = username) {
        JsonBlob ret = doUpdateInfo(token, data, username)

        if (data.containsKey('isPinned')) {
            updatePinned(ret.type, [ret.token], data.isPinned, username)
        }

        trackChange('Updated View Info', ret)
        ret.formatForClient(true)
    }

    /**
     * Bulk update view metadata - applies the same updates to each of the given views.
     * Supports the same keys in `data` as {@link #updateInfo}. Any `isPinned` change is applied to
     * all successfully updated views, in one state update per view type.
     *
     * Updates are applied best-effort: failures on individual views are logged and reported via
     * a single exception, thrown after all views have been attempted and reporting the token and
     * reason for each view that could not be updated.
     */
    void bulkUpdateInfo(List<String> tokens, Map data, String username = username) {
        Map<String, Exception> failures = [:]
        List<JsonBlob> updated = []
        tokens.each { String token ->
            try {
                updated << doUpdateInfo(token, data, username)
            } catch (Exception e) {
                failures[token] = e
                logError('Failed to update View info', [token: token], e)
            }
        }

        if (updated) {
            // Pinned state is stored per view type, so update each type's state blob just once.
            if (data.containsKey('isPinned')) {
                updated.groupBy { it.type }.each { String type, List<JsonBlob> blobs ->
                    updatePinned(type, blobs*.token, data.isPinned, username)
                }
            }
            trackChange('Bulk Updated View Info', [count: updated.size()])
        }

        if (failures) {
            String detail = failures.collect { token, e -> "$token: ${e.message}" }.join('; ')
            throw bulkFailure(
                "Failed to update ${failures.size()} of ${tokens.size()} view(s) - $detail",
                failures.values() as List<Exception>
            )
        }
    }

    /** Update a view's value */
    Map updateValue(String token, Map value, String username = username) {
        def ret = jsonBlobService.update(token, [value: value], username);
        if (ret.owner == null) {
            trackChange('Updated Global View definition', ret);
        }
        ret.formatForClient(true)
    }

    /** Bulk Delete views */
    void delete(List<String> tokens, String username = username) {
        List<Exception> failures = []
        tokens.each {
            try {
                jsonBlobService.archive(it, username)
            } catch (Exception e) {
                failures << e
                logError('Failed to delete View', [token: it], e)
            }
        }
        def successCount = tokens.size() - failures.size()
        if (successCount) {
            trackChange('Deleted Views', [count: successCount])
        }

        if (failures) {
            throw bulkFailure(
                "Failed to delete ${failures.size()} view(s) - ${failures.first().message}",
                failures
            )
        }
    }


    //------------------
    // Group management
    //------------------
    /**
     * Rename a view group, cascading to every view at or nested under the renamed path.
     *
     * Groups are slash-delimited paths, so this both renames a group in place and re-parents it
     * along with its entire subtree - e.g. renaming "Reports/Sales" to "Archive/Sales" also takes
     * "Reports/Sales/Monthly" with it.
     *
     * The scope of the rename is explicit and limited to a single group namespace: either the
     * global views, or the views owned by the requesting user (including any they have shared with
     * others). Groups are namespaced per owner, so the same path can exist independently in each
     * and renaming one never affects the other.
     *
     * @return count of views whose group path was rewritten, as `count`.
     */
    Map renameGroup(String type, String from, String to, boolean isGlobal, String username = username) {
        int count = jsonBlobService.renameGroup(type, isGlobal ? null : username, from, to, username)

        trackChange('Renamed View Group', [
            type    : type,
            from    : from,
            to      : to,
            isGlobal: isGlobal,
            count   : count
        ])
        return [count: count]
    }


    //--------------------
    // Implementation
    //---------------------
    /**
     * Apply metadata updates to a single view, returning the updated blob.
     *
     * Note that any `isPinned` change is *not* applied here - that state lives in a per-type
     * sidecar blob and is updated once per call by `updateInfo` / `bulkUpdateInfo`.
     *
     * Transactional so that the `meta` merge is read and written in one session, including when
     * called per view from the non-transactional `bulkUpdateInfo`.
     */
    @Transactional
    private JsonBlob doUpdateInfo(String token, Map data, String username) {
        JsonBlob existing = jsonBlobService.get(token, username)
        Map meta = parseObject(existing.meta) ?: [:],
            core = [:]

        data.each { k, v ->
            if (['name', 'description'].contains(k)) {
                core[k] = v
            } else if (['group'].contains(k)) {
                meta[k] = v
            }
        }

        if (data.containsKey('isGlobal') || data.containsKey('isShared')) {
            if (data.isGlobal) {
                meta = meta.findAll { it.key != 'isShared' }
                core.owner = null
                core.acl = '*'
            } else if (data.isShared) {
                meta.isShared = data.isShared
                core.owner = username
                core.acl = '*'
            } else {
                meta.isShared = false
                core.owner = existing.owner ?: username
                core.acl = null
            }
        }

        Map payload = [*: core, meta: meta]
        return jsonBlobService.update(token, payload, username)
    }

    /**
     * Fail as a conflict if `createOrUpdate` updated a state blob that `updateState` did not read.
     * That happens when another request creates the blob between the two reads - possible under
     * READ COMMITTED isolation. The update was merged into empty state, so it would erase the
     * other request's state. Failing lets the retry re-read and merge into it.
     */
    // Dynamic, as the session passed to withSession differs by datastore.
    @CompileDynamic
    private void ensureNotStale(JsonBlob blob) {
        // After a flush, a blob created in this transaction is at version 0, and an existing blob
        // that was changed is at version 1 or more.
        JsonBlob.withSession { it.flush() }
        if (blob.version) {
            throw new OptimisticLockingFailureException("View state for '${blob.owner}' was created by another request")
        }
    }

    /**
     * Exception summarizing failures from a best-effort bulk operation. Routine (expected) failures
     * such as a name collision or access error are preserved as such, so they are not reported to
     * the client as a 500 or logged as a server error.
     */
    private Exception bulkFailure(String msg, List<Exception> failures) {
        ExceptionHandler exceptionHandler = Utils.exceptionHandler
        return failures.every { exceptionHandler.isRoutine(it) } ?
            new RoutineRuntimeException(msg) :
            new RuntimeException(msg, failures.first())
    }

    /** Record the user's explicit pinned state for one or more views of a single type. */
    private void updatePinned(String type, List<String> tokens, Object isPinned, String username) {
        updateState(
            type,
            'default',
            [userPinned: tokens.collectEntries { [(it): isPinned] }],
            username
        )
    }

    private trackChange(String msg, Object data) {
        trackService.track(
            msg: msg,
            category: 'Views',
            data: data instanceof JsonBlob ?
                [name: data.name, token: data.token, isGlobal: data.owner == null] :
                data
        )
    }

    private Map getStateFromBlob(JsonBlob blob, String viewInstance) {
        def rawState = parseObject(blob?.value),
            ret = [
                userPinned: rawState?.userPinned ?: [:],
                autoSave  : rawState?.autoSave ?: false
            ]
        Map currentView = rawState?.currentView as Map
        if (currentView?.containsKey(viewInstance)) {
            ret.currentView = currentView[viewInstance]
        }
        return ret
    }


}
