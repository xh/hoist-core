/*
 * This file belongs to Hoist, an application development toolkit
 * developed by Extremely Heavy Industries (www.xh.io | info@xh.io)
 *
 * Copyright © 2026 Extremely Heavy Industries Inc.
 */
package io.xh.hoist.entra

import com.microsoft.aad.msal4j.ClientCredentialParameters
import com.microsoft.aad.msal4j.ConfidentialClientApplication
import com.microsoft.aad.msal4j.IClientCredential
import com.microsoft.aad.msal4j.IConfidentialClientApplication
import grails.async.Promise
import groovy.transform.CompileStatic
import groovy.transform.NamedParam
import groovy.transform.NamedVariant
import io.xh.hoist.BaseService
import io.xh.hoist.cache.Cache
import io.xh.hoist.config.ConfigService
import io.xh.hoist.directory.DirectoryService
import io.xh.hoist.exception.HttpException
import io.xh.hoist.http.JSONClient
import io.xh.hoist.util.ErrorOr
import org.apache.hc.client5.http.classic.methods.HttpGet
import org.apache.hc.core5.net.URIBuilder

import java.util.concurrent.Callable
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeoutException
import java.util.regex.Pattern

import static grails.async.Promises.task
import static io.xh.hoist.util.DateTimeUtils.SECONDS
import static java.util.Collections.emptyMap
import static java.util.concurrent.TimeUnit.MILLISECONDS

/**
 * Service to query a Microsoft Entra ID tenant for users, groups, and group memberships via the
 * Microsoft Graph API.
 *
 * <p>An optional alternative to {@link io.xh.hoist.ldap.LdapService} for applications whose
 * corporate directory lives in Entra ID (formerly Azure AD). Both services can resolve
 * directory-group role memberships for {@link io.xh.hoist.role.provided.DefaultRoleService},
 * via the common {@link DirectoryService} interface. Groups are identified by their Entra ID
 * object ID (GUID), which is unique and stable through group renames.
 *
 * <p>Queries use app-only (client credentials) auth. The backing Entra ID app registration must
 * hold the following Microsoft Graph <b>application</b> permissions, granted with admin consent:
 * <ul>
 *   <li>`GroupMember.Read.All` - group lookups and transitive membership resolution.</li>
 *   <li>`User.Read.All` - user lookups.</li>
 * </ul>
 *
 * <p>Requires the following soft configs:
 * <ul>
 *   <li>`xhEntraIdConfig` - query settings and master switch. See {@link EntraIdConfig} for
 *       all supported options and their defaults.</li>
 *   <li>`xhEntraTenantId` - tenant ID (GUID) of the Entra ID tenant.</li>
 *   <li>`xhEntraClientId` - client ID (GUID) of the app registration.</li>
 * </ul>
 *
 * <p>Plus one of three credentials for the app registration:
 * <ul>
 *   <li>`xhEntraClientPfx` (+ `xhEntraClientPfxPassword`) - a base64-encoded PKCS#12 (.pfx)
 *       bundle holding the certificate uploaded to the app registration, its chain (if any),
 *       and its private key. The recommended credential type for production - see
 *       {@link EntraClientCredentials}.</li>
 *   <li>`xhEntraClientSecret` - a client secret. Simpler to provision, but Microsoft
 *       recommends against secrets for production use.</li>
 *   <li>A client assertion - a JWT from an external identity provider that the app registration
 *       trusts (workload identity federation, e.g. SPIFFE/SPIRE). Supplied in code rather than
 *       config - see {@link #setClientAssertionProvider}.</li>
 * </ul>
 * A client assertion provider takes precedence over a certificate, and a certificate over a secret.
 *
 * <p>The tenant ID and client ID are standalone configs so that other server-side subsystems
 * can share them. Deployments can also override them per environment via instance configs /
 * environment variables. Apps whose clients need them pre-auth (e.g. for OAuth login) should
 * relay them via their AuthenticationService's `getClientConfig()`.
 *
 * <p>Results are cached per query for `xhEntraIdConfig.cacheExpireSecs`. Queries run with
 * `strictMode = false` will log and absorb failures, so callers can receive partial results.
 * Graph throttling (HTTP 429) and server errors are retried a bounded number of times before
 * the query fails.
 */
@CompileStatic
class EntraIdService extends BaseService implements DirectoryService {

    ConfigService configService

    static clearCachesConfigs = [
        'xhEntraIdConfig', 'xhEntraTenantId', 'xhEntraClientId', 'xhEntraClientSecret',
        'xhEntraClientPfx', 'xhEntraClientPfxPassword'
    ]

    private static final Pattern GUID_PATTERN =
        Pattern.compile(/(?i)^[0-9a-f]{8}-([0-9a-f]{4}-){3}[0-9a-f]{12}$/)
    private static final Map<String, String> ADVANCED_QUERY_HEADERS = ['ConsistencyLevel': 'eventual']
    private static final int MAX_PAGE_SIZE = 999
    private static final int MAX_RETRIES = 2
    private static final long RETRY_DELAY_MS = 2000

    /** Max lookups run concurrently by {@link #parallelLookup} - see that method for context. */
    private static final int MAX_PARALLEL_LOOKUPS = 25

    /** Cached marker for a user lookup that found no match. */
    private static final String NO_MATCH = 'NO_MATCH'

    private Cache<String, Object> queryCache = createCache(
        name: 'queryCache',
        expireTime: { config.cacheExpireSecs * SECONDS }
    )

    private IConfidentialClientApplication _msalClient
    private EntraClientCredentials _credentials
    private Callable<String> _clientAssertionProvider

    // MSAL runs on the JVM common pool by default, which hung token requests would exhaust.
    private final ExecutorService msalExecutor = Executors.newVirtualThreadPerTaskExecutor()
    private JSONClient _jsonClient

    void init() {
        if (enabled) warmAccessToken()
        super.init()
    }

    /**
     * Authenticate with client assertions - JWTs issued to this app by an external identity
     * provider that its Entra ID app registration trusts via a federated credential. This is
     * Microsoft's "workload identity federation", as used with SPIFFE/SPIRE. MSAL exchanges each
     * assertion for a Graph access token at the Entra ID token endpoint - the assertion itself is
     * never sent to Graph.
     *
     * <p>A registered provider takes precedence over a configured certificate or client secret, so
     * register it only in environments where its token source is available.
     *
     * <p>Hoist services initialize before app services, so this service starts without a provider
     * and acquires its first token when this method is called. An app that resolves directory
     * groups for roles must call this method before its `RoleService` initializes. Otherwise,
     * roles based on those groups can be missing until the next role refresh.
     *
     * @param provider returns a non-expired JWT, with the audience that the federated credential
     *      expects (typically `api://AzureADTokenExchange`). MSAL calls it each time it requests a
     *      new access token, on a background thread. It must be thread-safe, return promptly, and
     *      not depend on the current user or request. Pass null to revert to the configured
     *      credential.
     */
    void setClientAssertionProvider(Callable<String> provider) {
        synchronized (this) {
            _clientAssertionProvider = provider
            _msalClient = null
            _credentials = null
        }
        // Outside the lock, so that a slow token source does not block other callers.
        if (enabled) warmAccessToken()
    }

    /**
     * True if configured for use - all query methods below will throw if called when false.
     */
    boolean getEnabled() {
        config.enabled
    }

    //------------------------
    // Users
    //------------------------
    /**
     * Lookup a single user by object ID or userPrincipalName.
     * @return matching user, or null if not found.
     */
    EntraUser lookupUser(String idOrUpn) {
        withDebug(["Looking up user", [user: idOrUpn]]) {
            ensureEnabled()
            String key = "user|${idOrUpn.toLowerCase()}"
            def cached = queryCache.get(key)
            // Type check, not identity - a replicated cache would return deserialized copies.
            if (cached != null) return cached instanceof String ? null : cached as EntraUser

            def data = graphGetObject(
                "/users/${URLEncoder.encode(idOrUpn, 'UTF-8').replace('+', '%20')}",
                ['$select': EntraUser.keys.join(',')]
            )
            def ret = data ? EntraUser.create(data) : null
            if (ret) {
                cacheUser(ret)
            } else {
                // Cache misses too - unmatched identifiers should not re-hit Graph per call.
                queryCache.put(key, NO_MATCH)
            }
            return ret
        }
    }

    /**
     * Lookup multiple users by object ID or userPrincipalName, in parallel.
     * @param idsOrUpns set of user object IDs or userPrincipalNames.
     * @param strictMode if true, this method will throw if any lookups fail, otherwise
     *      failed lookups will be logged and resolved as null. Identifiers that do not match a
     *      user resolve as null in either mode.
     */
    Map<String, EntraUser> lookupUsers(Set<String> idsOrUpns, boolean strictMode = false) {
        withDebug(["Looking up users", [ids: idsOrUpns, strictMode: strictMode]]) {
            parallelLookup(idsOrUpns) { String idOrUpn ->
                try {
                    lookupUser(idOrUpn)
                } catch (Exception e) {
                    if (strictMode) throw e
                    logError('Failure looking up user', [user: idOrUpn], e)
                    return null
                }
            }
        }
    }

    /**
     * Find users with the given field exactly equal to the given value. Supports reverse
     * lookups from identifiers other than the object ID / UPN - e.g. from a sAMAccountName or
     * SID (`onPremisesSamAccountName` / `onPremisesSecurityIdentifier`).
     *
     * @param field Graph user field to match - must be one of `EntraUser.queryKeys`. Flags and
     *      broad categories (e.g. `accountEnabled`, `userType`) are not supported - this
     *      identifier-lookup API does not support tenant-wide sweeps.
     * @param value value to match exactly (OData `eq`).
     */
    List<EntraUser> findUsers(String field, String value) {
        withDebug(["Finding users", [field: field, value: value]]) {
            ensureEnabled()
            if (!(field in EntraUser.queryKeys)) {
                throw new RuntimeException("Invalid EntraUser field '$field' for findUsers - must be one of ${EntraUser.queryKeys}")
            }
            String key = "usersBy|$field|$value"
            def cached = queryCache.get(key)
            if (cached != null) return cached as List<EntraUser>

            def ret = graphFindExact('/users', EntraUser.keys, field, value).collect { EntraUser.create(it) }
            queryCache.put(key, ret)
            // Also seed the per-user entries, so a reverse lookup warms the forward cache.
            ret.each { cacheUser(it) }
            return ret
        }
    }

    /**
     * Find the single user with the given field exactly equal to the given value. Intended for
     * identity work where exactly one match is expected - e.g. resolving a user from an
     * on-prem SID.
     *
     * <p>Returns null when no user matches. Throws when multiple users match, rather than
     * silently pick one. A multi-match indicates an ambiguous identity that callers must not
     * bind to - e.g. colliding sAMAccountNames across synced domains.
     *
     * @param field String-typed Graph user field to match - see {@link #findUsers}.
     * @param value value to match exactly (OData `eq`).
     */
    EntraUser findUser(String field, String value) {
        List<EntraUser> matches = findUsers(field, value)
        if (matches.size() > 1) {
            throw new RuntimeException("Found ${matches.size()} users with $field = '$value' - refusing to resolve an ambiguous identity.")
        }
        matches ? matches.first() : null
    }

    /**
     * Search for users by partial name, e.g. for a people picker. Returns users with a display
     * name, mail or userPrincipalName that matches the given term.
     *
     * <p>Display names match by word prefix, so 'smi' and 'john smi' both match 'John Smith'.
     * Mail and userPrincipalName match from their start only. Graph does not support mid-word
     * (contains) matching. Results are not cached.
     *
     * @param namePart partial name or address. Returns no users if blank.
     * @param maxResults max users to return, at least 1. Graph decides which users to return if
     *      more match.
     * @param enabledOnly true to exclude users with a disabled account.
     * @param filter OData `$filter` expression that users must also match, e.g.
     *      `userType eq 'Member' and mail ne null`. Graph applies it before the `maxResults` cap.
     *      Runs as an advanced query, so it can use operators that require one, such as `ne` and
     *      `endsWith`. Passed to Graph as is - double any single quotes within string values, and
     *      do not build it from unescaped user input.
     */
    @NamedVariant
    List<EntraUser> searchUsers(
        String namePart,
        @NamedParam int maxResults = 25,
        @NamedParam boolean enabledOnly = false,
        @NamedParam String filter = null
    ) {
        withDebug(["Searching users", [namePart: namePart, maxResults: maxResults, enabledOnly: enabledOnly, filter: filter]]) {
            ensureEnabled()
            if (maxResults < 1) throw new RuntimeException("Invalid maxResults '$maxResults' for searchUsers - must be at least 1")
            if (!namePart?.trim()) return [] as List<EntraUser>

            def params = [
                '$select': EntraUser.keys.join(','),
                '$search': searchClause(['displayName', 'mail', 'userPrincipalName'], namePart),
                '$top'   : Math.min(maxResults, MAX_PAGE_SIZE).toString(),
                '$count' : 'true'
            ]
            // Parenthesized, so that an `or` in the caller's filter cannot bypass enabledOnly.
            List<String> clauses = []
            if (enabledOnly) clauses << 'accountEnabled eq true'
            if (filter?.trim()) clauses << "($filter)".toString()
            if (clauses) params['$filter'] = clauses.join(' and ')
            graphGetList('/users', params, ADVANCED_QUERY_HEADERS, maxResults).collect { EntraUser.create(it) }
        }
    }

    //------------------------
    // Groups
    //------------------------
    /**
     * Lookup a single group by object ID.
     * @return matching group, or null if not found.
     */
    EntraGroup lookupGroup(String id) {
        withDebug(["Looking up group", [id: id]]) {
            lookupGroupInternal(id, true)
        }
    }

    /**
     * Lookup a number of groups by object ID, in parallel.
     * @param ids set of group object IDs.
     * @param strictMode if true, this method will throw if any lookups fail, otherwise
     *      failed lookups will be logged and resolved as null. Groups that do not exist
     *      resolve as null in either mode.
     */
    Map<String, EntraGroup> lookupGroups(Set<String> ids, boolean strictMode = false) {
        withDebug(["Looking up groups", [ids: ids, strictMode: strictMode]]) {
            parallelLookup(ids) { String id -> lookupGroupInternal(id, strictMode) }
        }
    }

    /**
     * Lookup all members of a single group, including members of any nested groups.
     * @param id group object ID.
     */
    List<EntraUser> lookupGroupMembers(String id) {
        withDebug(["Looking up group members", [id: id]]) {
            lookupGroupMembersInternal(id, true)
        }
    }

    /**
     * Lookup group members for a number of groups, in parallel. Graph resolves nested group
     * memberships server-side and includes them.
     * @param ids set of group object IDs.
     * @param strictMode if true, this method will throw if any lookups fail, otherwise
     *      failed lookups will be logged and resolved as null.
     */
    Map<String, List<EntraUser>> lookupGroupMembers(Set<String> ids, boolean strictMode = false) {
        withDebug(["Looking up group members", [ids: ids, strictMode: strictMode]]) {
            parallelLookup(ids) { String id -> lookupGroupMembersInternal(id, strictMode) }
        }
    }

    /**
     * Find all groups with a display name matching the given term. Matching is tokenized - each
     * word or separator-delimited segment of the display name matches by prefix, so e.g. 'admin'
     * matches both 'toolbox-admin' and 'Admin Users'. Graph does not support mid-token
     * (contains) matching.
     */
    List<EntraGroup> findGroups(String namePart) {
        withDebug("Finding groups with name matching $namePart") {
            ensureEnabled()
            // $search is an "advanced query" - requires the ConsistencyLevel header, and reads
            // an eventually-consistent index, so a just-created group may lag briefly.
            List<Map> raw = graphGetList(
                '/groups',
                [
                    '$select': EntraGroup.keys.join(','),
                    '$search': searchClause(['displayName'], namePart),
                    '$count' : 'true'
                ],
                ADVANCED_QUERY_HEADERS
            )
            raw.collect { EntraGroup.create(it) }
        }
    }

    /**
     * Find groups with the given field exactly equal to the given value. Use to map an on-prem AD
     * group to its Entra object ID, from its SID or sAMAccountName. To search by partial name, use
     * {@link #findGroups}.
     *
     * <p>A sAMAccountName is unique only within its AD domain. If the tenant syncs more than one
     * domain, prefer the SID, or check `onPremisesNetBiosName` on the returned groups.
     *
     * @param field Graph group field to match - must be one of `EntraGroup.queryKeys`.
     * @param value value to match exactly (OData `eq`).
     */
    List<EntraGroup> findGroupsByField(String field, String value) {
        withDebug(["Finding groups", [field: field, value: value]]) {
            ensureEnabled()
            if (!(field in EntraGroup.queryKeys)) {
                throw new RuntimeException("Invalid EntraGroup field '$field' for findGroupsByField - must be one of ${EntraGroup.queryKeys}")
            }
            String key = "groupsBy|$field|$value"
            def cached = queryCache.get(key)
            if (cached != null) return cached as List<EntraGroup>

            def ret = graphFindExact('/groups', EntraGroup.keys, field, value).collect { EntraGroup.create(it) }
            queryCache.put(key, ret)
            // Also seed the per-group entries, as findUsers does for users.
            ret.each { queryCache.put("group|${it.id}".toString(), it) }
            return ret
        }
    }

    /**
     * Find the single group with the given field exactly equal to the given value.
     *
     * <p>Returns null when no group matches. Throws when multiple groups match, rather than
     * silently pick one - see {@link #findUser}.
     *
     * @param field Graph group field to match - see {@link #findGroupsByField}.
     * @param value value to match exactly (OData `eq`).
     */
    EntraGroup findGroupByField(String field, String value) {
        List<EntraGroup> matches = findGroupsByField(field, value)
        if (matches.size() > 1) {
            throw new RuntimeException("Found ${matches.size()} groups with $field = '$value' - refusing to resolve an ambiguous group.")
        }
        matches ? matches.first() : null
    }

    //------------------------
    // DirectoryService
    //------------------------
    String getDirectoryGroupsDescription() {
        'Search by name, or enter a group object ID (GUID) directly.'
    }

    Map<String, ErrorOr<Set<String>>> loadUsersForDirectoryGroups(Set<String> groups, boolean strictMode) {
        ensureEnabled()
        if (!groups) return emptyMap()

        def conf = config
        String userAttr = conf.usernameAttribute
        boolean stripDomain = conf.stripUsernameDomain
        if (!(userAttr in EntraUser.usernameKeys)) {
            def msg = "Invalid xhEntraIdConfig.usernameAttribute '$userAttr' - must be one of ${EntraUser.usernameKeys}"
            if (strictMode) throw new RuntimeException(msg)
            logError(msg)
            return groups.collectEntries { [it, ErrorOr.error(msg)] }
        }

        parallelLookup(groups) { String id -> loadUsersForGroupInternal(id, userAttr, stripDomain, strictMode) }
    }

    Map<String, ErrorOr<Map>> describeDirectoryGroups(Set<String> groups) {
        ensureEnabled()
        lookupGroups(groups, false).collectEntries { id, group ->
            if (group) return [id, ErrorOr.of(group.formatForJSON())]
            [id, ErrorOr.error(isValidGroupId(id) ? 'Directory Group not found' : invalidGroupIdMessage(id))]
        } as Map<String, ErrorOr<Map>>
    }

    List<Map> searchDirectoryGroups(String namePart) {
        ensureEnabled()
        findGroups(namePart).collect { it.formatForJSON() }
    }

    //------------------------
    // Admin stats
    //------------------------
    Map getAdminStats() {[
        config: configForAdminStats('xhEntraIdConfig', 'xhEntraTenantId', 'xhEntraClientId'),
        enabled: enabled,
        authMode: _credentials?.authMode,
        certificate: _credentials?.certificateStats
    ]}

    List<String> getComparableAdminStats() { ['enabled', 'authMode', 'certificate'] }

    void clearCaches() {
        queryCache.clear()
        synchronized (this) {
            _msalClient = null
            _credentials = null
        }
        super.clearCaches()

        // Reload eagerly, as init() does at startup - keeps the stats above populated and
        // surfaces a bad credential now rather than on the next query.
        if (enabled) task { warmAccessToken() }
    }

    //------------------------
    // Implementation
    //------------------------
    private EntraGroup lookupGroupInternal(String id, boolean strictMode) {
        try {
            ensureEnabled()
            validateGroupId(id)

            String key = "group|$id"
            def cached = queryCache.get(key)
            if (cached != null) return cached as EntraGroup

            def data = graphGetObject("/groups/$id", ['$select': EntraGroup.keys.join(',')])
            def ret = data ? EntraGroup.create(data) : null
            if (ret) queryCache.put(key, ret)
            return ret
        } catch (Exception e) {
            if (strictMode) throw e
            logError('Failure looking up group', [id: id], e)
            return null
        }
    }

    private List<EntraUser> lookupGroupMembersInternal(String id, boolean strictMode) {
        try {
            ensureEnabled()
            validateGroupId(id)

            String key = "groupMembers|$id"
            def cached = queryCache.get(key)
            if (cached != null) return cached as List<EntraUser>

            // The `/microsoft.graph.user` OData cast makes this an "advanced query", which
            // requires the ConsistencyLevel header and $count param. Note advanced queries read
            // an eventually-consistent index - very recent membership changes may lag briefly.
            def raw = graphGetList(
                "/groups/$id/transitiveMembers/microsoft.graph.user",
                ['$select': EntraUser.keys.join(','), '$top': MAX_PAGE_SIZE.toString(), '$count': 'true'],
                ADVANCED_QUERY_HEADERS
            )
            def ret = raw.collect { EntraUser.create(it) }
            queryCache.put(key, ret)
            return ret
        } catch (Exception e) {
            if (strictMode) throw e
            logError('Failure looking up group members', [id: id], e)
            return null
        }
    }

    /**
     * Resolve a single directory group to member usernames for the role management flow.
     * Returns a successful ErrorOr with member usernames, or a failed one when the group does
     * not exist or (in non-strict mode) when the lookup fails.
     */
    private ErrorOr<Set<String>> loadUsersForGroupInternal(String id, String userAttr, boolean stripDomain, boolean strictMode) {
        // A bad ID stored on a role is a problem with that group only, so never throw for it. An
        // exception in strict mode would block the refresh of all other groups.
        if (!isValidGroupId(id)) return ErrorOr.error(invalidGroupIdMessage(id))

        try {
            List<EntraUser> members = lookupGroupMembersInternal(id, true)
            Set<String> usernames = members.collect { it.getUsername(userAttr, stripDomain) } as Set
            // Exclude members without a value for the configured username attribute.
            usernames.remove(null)
            return ErrorOr.of(usernames)
        } catch (Exception e) {
            // Group-not-found is reported as data, not thrown - matching the LDAP-based flow,
            // where admins can see and correct a bad group ID stored on a role.
            if (isNotFound(e)) return ErrorOr.error('Directory Group not found')
            if (strictMode) throw e
            logError('Error resolving users for directory group', [id: id], e)
            return ErrorOr.error(e.message ?: 'Error resolving directory group')
        }
    }

    /** GET a single Graph object. Returns the parsed response Map, or null on a 404. */
    private Map graphGetObject(String path, Map<String, String> params) {
        try {
            executeGraphGet(buildUrl(path, params))
        } catch (Exception e) {
            if (isNotFound(e)) return null
            throw e
        }
    }

    /** GET all Graph objects with a field exactly equal to the given value. */
    private List<Map> graphFindExact(String path, List<String> keys, String field, String value) {
        // Filters on some fields, e.g. onPremisesSamAccountName, are "advanced queries" - as with
        // $search, they require the ConsistencyLevel header and $count param.
        // OData string literals escape embedded single quotes by doubling them.
        String escaped = value.replace("'", "''")
        graphGetList(
            path,
            [
                '$select': keys.join(','),
                '$filter': "$field eq '$escaped'".toString(),
                '$count' : 'true'
            ],
            ADVANCED_QUERY_HEADERS
        )
    }

    /** Graph `$search` expression that matches the term in any of the given fields. */
    private static String searchClause(List<String> fields, String term) {
        // Embedded double quotes and backslashes escape with a backslash.
        String escaped = term.replace('\\', '\\\\').replace('"', '\\"')
        fields.collect { "\"$it:$escaped\"" }.join(' OR ')
    }

    /** GET a Graph collection, following `@odata.nextLink` paging until exhausted or at the limit. */
    private List<Map> graphGetList(
        String path,
        Map<String, String> params,
        Map<String, String> headers = [:],
        int limit = Integer.MAX_VALUE
    ) {
        List<Map> ret = []
        String url = buildUrl(path, params)
        while (url && ret.size() < limit) {
            Map page = executeGraphGet(url, headers)
            def value = page.value
            if (value instanceof List) ret.addAll(value as List<Map>)
            url = page['@odata.nextLink']
            if (url && !isSameOrigin(config.graphBaseUrl, url)) {
                throw new RuntimeException("Refused a Graph paging link to '${URI.create(url).host}' - it does not match the scheme, host and port of xhEntraIdConfig.graphBaseUrl. A gateway in front of Graph must rewrite '@odata.nextLink' URLs.")
            }
        }
        // Guarded, as take() allocates for the full limit up front.
        return ret.size() > limit ? ret.take(limit) : ret
    }

    /** True if both URLs are absolute, with the same scheme, host, and (explicit or default) port. */
    protected static boolean isSameOrigin(String a, String b) {
        String originA = getOrigin(a)
        return originA && originA == getOrigin(b)
    }

    /** Normalized `scheme://host:port` of an absolute http(s) URL, or null if not one. */
    private static String getOrigin(String url) {
        def uri = URI.create(url)
        String scheme = uri.scheme?.toLowerCase()
        if (!uri.host || !(scheme in ['http', 'https'])) return null
        int port = uri.port != -1 ? uri.port : (scheme == 'https' ? 443 : 80)
        return "$scheme://${uri.host.toLowerCase()}:$port"
    }

    private static String trimSlash(String url) {
        url.endsWith('/') ? url[0..-2] : url
    }

    private String buildUrl(String path, Map<String, String> params) {
        def builder = new URIBuilder(trimSlash(config.graphBaseUrl) + path)
        params.each { k, v -> builder.addParameter(k, v) }
        builder.build().toString()
    }

    private Map executeGraphGet(String url, Map<String, String> headers = [:]) {
        int attempt = 0
        while (true) {
            try {
                return withTrace(['Querying Graph', [url: url]]) {
                    def get = new HttpGet(url)
                    get.setHeader('Authorization', "Bearer ${acquireAccessToken()}")
                    headers.each { k, v -> get.setHeader(k, v) }
                    jsonClient.executeAsMap(get, config.timeoutMs)
                }
            } catch (HttpException e) {
                // Bounded retry on throttling (429) and server errors, with linear backoff.
                def status = e.statusCode
                if ((status == 429 || status >= 500) && attempt++ < MAX_RETRIES) {
                    logWarn('Graph request failed - will retry', [url: url, status: status, attempt: attempt])
                    sleep(RETRY_DELAY_MS * attempt)
                    continue
                }
                throw e
            }
        }
    }

    /**
     * Acquire a Graph token eagerly, so that config and credential problems surface in the log
     * right away and not on the first role-resolution refresh. A failure is logged and not thrown -
     * queries will retry token acquisition on demand.
     */
    protected void warmAccessToken() {
        try {
            if (!hasCredential()) {
                logInfo('No Entra ID credential available yet', 'waiting for xhEntraClientPfx, xhEntraClientSecret, or a call to setClientAssertionProvider()')
                return
            }
            acquireAccessToken()
            logInfo('Acquired Microsoft Graph access token', [tenantId: tenantId, authMode: credentials.authMode])
        } catch (Exception e) {
            logError('Failed to acquire Microsoft Graph access token', e)
        }
    }

    private synchronized boolean hasCredential() {
        _clientAssertionProvider ||
            configService.getPwdIfSet('xhEntraClientPfx') ||
            configService.getPwdIfSet('xhEntraClientSecret')
    }

    private String acquireAccessToken() {
        // msal4j caches tokens in-memory and renews on demand - safe to call per-request.
        def params = ClientCredentialParameters.builder([config.graphScope] as Set<String>).build()
        try {
            return msalClient.acquireToken(params).get(tokenTimeoutMs, MILLISECONDS).accessToken()
        } catch (TimeoutException e) {
            throw new RuntimeException("Timed out after ${tokenTimeoutMs}ms waiting for a Microsoft Graph access token", e)
        }
    }

    /**
     * Max time to wait for an access token, including any call to a client assertion provider.
     * Shorter than the 30 second limit on service init, so a timeout there is logged by this service.
     */
    protected long getTokenTimeoutMs() {
        20 * SECONDS
    }

    private synchronized IConfidentialClientApplication getMsalClient() {
        if (!_msalClient) {
            String tenantId = getTenantId(),
                clientId = configService.getStringIfSet('xhEntraClientId')
            if (!tenantId || !clientId) {
                throw new RuntimeException('EntraIdService enabled but tenant/client not configured - check xhEntraTenantId and xhEntraClientId app configs.')
            }
            _msalClient = createMsalClientBuilder("${trimSlash(config.loginBaseUrl)}/${tenantId}", clientId, credentials.credential).build()
        }
        return _msalClient
    }

    /** Configure the MSAL client - extracted so that tests can supply a stub HTTP client. */
    protected ConfidentialClientApplication.Builder createMsalClientBuilder(String authority, String clientId, IClientCredential credential) {
        // Zero is unlimited for MSAL, which rejects null and negative values.
        int timeoutMs = Math.max(0L, config.timeoutMs ?: 0L).intValue()
        ConfidentialClientApplication
            .builder(clientId, credential)
            .authority(authority)
            .executorService(msalExecutor)
            .connectTimeoutForDefaultHttpClient(timeoutMs)
            .readTimeoutForDefaultHttpClient(timeoutMs)
    }

    /**
     * Credential for the app registration - see {@link EntraClientCredentials} for precedence.
     * Built once and held until {@link #clearCaches} or a new provider is registered, so the
     * PKCS#12 bundle is parsed on first use rather than on every read of the admin stats below.
     */
    private synchronized EntraClientCredentials getCredentials() {
        _credentials ?= EntraClientCredentials.create(
            configService.getPwdIfSet('xhEntraClientPfx'),
            configService.getPwdIfSet('xhEntraClientPfxPassword'),
            configService.getPwdIfSet('xhEntraClientSecret'),
            _clientAssertionProvider
        )
    }

    private String getTenantId() {
        configService.getStringIfSet('xhEntraTenantId')
    }

    private synchronized JSONClient getJsonClient() {
        _jsonClient ?= new JSONClient()
    }

    /**
     * Run a per-key lookup with bounded parallelism - batches of up to MAX_PARALLEL_LOOKUPS
     * keys run concurrently, with each batch awaited in full before the next begins. The bound
     * is sized to run typical workloads in a single fully-parallel batch. It is also a backstop
     * against unbounded thread and connection fan-out from very large key sets.
     */
    private <T> Map<String, T> parallelLookup(Set<String> keys, Closure<T> lookupFn) {
        Map<String, T> ret = [:]
        keys.toList().collate(MAX_PARALLEL_LOOKUPS).each { batch ->
            Map<String, Promise<T>> tasks =
                batch.collectEntries { String key -> [key, task { lookupFn(key) }] }
            tasks.each { k, v -> ret.put(k, v.get()) }
        }
        ret
    }

    /** Cache a fetched user under both its identifiers, so id- and UPN-based lookups share an entry. */
    private void cacheUser(EntraUser user) {
        String idKey = "user|${user.id.toLowerCase()}"
        queryCache.put(idKey, user)
        if (user.userPrincipalName) {
            String upnKey = "user|${user.userPrincipalName.toLowerCase()}"
            queryCache.put(upnKey, user)
        }
    }

    private void ensureEnabled() {
        if (!enabled) throw new RuntimeException('EntraIdService not enabled - check xhEntraIdConfig app config.')
    }

    private void validateGroupId(String id) {
        if (!isValidGroupId(id)) throw new RuntimeException(invalidGroupIdMessage(id))
    }

    private static boolean isValidGroupId(String id) {
        id && GUID_PATTERN.matcher(id).matches()
    }

    private static String invalidGroupIdMessage(String id) {
        "Invalid Entra ID group identifier '$id' - expected the group's object ID (GUID)."
    }

    private boolean isNotFound(Exception e) {
        e instanceof HttpException && e.statusCode == 404
    }

    private EntraIdConfig getConfig() {
        configService.getObject(EntraIdConfig)
    }
}
