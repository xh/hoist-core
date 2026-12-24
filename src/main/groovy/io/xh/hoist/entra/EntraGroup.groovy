/*
 * This file belongs to Hoist, an application development toolkit
 * developed by Extremely Heavy Industries (www.xh.io | info@xh.io)
 *
 * Copyright © 2026 Extremely Heavy Industries Inc.
 */
package io.xh.hoist.entra

import io.xh.hoist.json.JSONFormat

/**
 * A group returned by {@link EntraIdService} queries against Microsoft Graph.
 *
 * <p>Properties map directly to Graph `group` resource fields. The set of fields requested and
 * populated is fixed - EntraIdService does not currently support custom subclasses. Apps that
 * need additional Graph fields should query Graph directly.
 */
class EntraGroup implements JSONFormat {

    /** Entra ID object ID (GUID) - unique and stable through renames. */
    String id

    String displayName
    String description
    String mail

    /** True for security groups, false for e.g. Microsoft 365 groups. */
    Boolean securityEnabled

    /** Graph group type markers, e.g. 'Unified' for Microsoft 365 groups. Empty for security groups. */
    List<String> groupTypes

    /** On-prem AD sAMAccountName, populated only for groups synced from on-prem AD. */
    String onPremisesSamAccountName

    /**
     * On-prem AD security identifier (SID) in its string form (`S-1-5-21-...`), populated only
     * for groups synced from on-prem AD.
     */
    String onPremisesSecurityIdentifier

    /** DNS name of the on-prem AD domain, e.g. 'corp.example.com'. Populated only for synced groups. */
    String onPremisesDomainName

    /** NetBIOS name of the on-prem AD domain, e.g. 'CORP'. Populated only for synced groups. */
    String onPremisesNetBiosName

    /**
     * True if the group currently syncs from on-prem AD, false if it synced previously but no
     * longer does, null if it never has (cloud-only).
     */
    Boolean onPremisesSyncEnabled

    static EntraGroup create(Map data) {
        def ret = new EntraGroup()
        keys.each { ret[it] = data[it] }
        ret
    }

    /**
     * Graph fields suitable as the `field` argument to `EntraIdService.findGroupsByField`.
     * Excludes `onPremisesDomainName` and `onPremisesNetBiosName`, which Graph cannot filter on.
     */
    static List<String> getQueryKeys() {
        ['id', 'displayName', 'mail', 'onPremisesSamAccountName', 'onPremisesSecurityIdentifier']
    }

    /** Graph field names requested via `$select` and mapped onto properties of this class. */
    static List<String> getKeys() {
        [
            'id', 'displayName', 'description', 'mail', 'securityEnabled', 'groupTypes',
            'onPremisesSamAccountName', 'onPremisesSecurityIdentifier', 'onPremisesDomainName',
            'onPremisesNetBiosName', 'onPremisesSyncEnabled'
        ]
    }

    Map formatForJSON() {
        keys.collectEntries { [it, this[it]] }
    }
}
