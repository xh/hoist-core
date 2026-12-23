# Directory Services (LDAP & Microsoft Entra ID)

## Overview

Hoist can query an external corporate directory for users, groups, and group memberships. The
framework ships two directory service implementations:

- **`LdapService`** - queries one or more LDAP servers, typically Microsoft Active Directory.
- **`EntraIdService`** - queries a Microsoft Entra ID tenant via the Microsoft Graph API.

Both implement the narrow **`DirectoryService`** interface, which models what Hoist's built-in
role management requires. A directory service supports three concerns in the Hoist ecosystem:

1. **Authorization** - [`DefaultRoleService`](./authorization.md) resolves "directory group"
   role memberships through an enabled `DirectoryService`. This is the primary integration.
2. **User identity** - the `usernameAttribute` config keys map directory records to Hoist
   usernames, so directory results line up with [`HoistUser.username`](./authentication.md).
3. **Authentication support** - `LdapService.authenticate()` validates a username and password
   with an LDAP bind, to support form-based login as a backup to SSO.

Each service also has a richer, provider-specific query API for direct application use.
An application enables a directory service with its soft-config. Neither is required - apps
without an external directory can skip both and assign roles to users directly.

## Source Files

| File | Location | Role |
|------|----------|------|
| `DirectoryService` | `src/main/groovy/io/xh/hoist/directory/` | Common interface for group resolution |
| `LdapService` | `grails-app/services/io/xh/hoist/ldap/` | LDAP / Active Directory implementation |
| `LdapConfig` | `src/main/groovy/io/xh/hoist/ldap/` | Typed view of the `xhLdapConfig` soft-config |
| `LdapObject`, `LdapPerson`, `LdapGroup` | `src/main/groovy/io/xh/hoist/ldap/` | Typed LDAP query results - extend to add attributes |
| `EntraIdService` | `grails-app/services/io/xh/hoist/entra/` | Microsoft Entra ID implementation |
| `EntraIdConfig` | `src/main/groovy/io/xh/hoist/entra/` | Typed view of the `xhEntraIdConfig` soft-config |
| `EntraUser`, `EntraGroup` | `src/main/groovy/io/xh/hoist/entra/` | Typed Graph query results, with a fixed field set |
| `ErrorOr` | `src/main/groovy/io/xh/hoist/util/` | Value-or-error holder for batch results |

See the Groovydoc on these classes for full signatures and per-method detail.

## Architecture

### The DirectoryService Interface

`DirectoryService` is deliberately narrow. It models only what role resolution and its Admin
Console UI require:

| Method | Purpose |
|--------|---------|
| `getEnabled()` | True if the service is configured for use |
| `getDirectoryGroupsDescription()` | Hint text shown as placeholder in the Admin Console group picker |
| `loadUsersForDirectoryGroups(groups, strictMode)` | Resolve group identifiers to member usernames, nested groups included |
| `describeDirectoryGroups(groups)` | Display info (`displayName`) for groups already assigned to roles |
| `searchDirectoryGroups(namePart)` | Search groups by partial name, for the Admin Console group picker |

Two contract points apply to all implementations:

- **Disabled services throw.** The group resolution methods throw if called when `enabled` is
  false. Callers must check the `enabled` flag first. `DefaultRoleService` does this check and
  degrades gracefully, so a misconfigured app keeps a usable roles Admin Console.
- **Per-group failures are data, not exceptions.** The batch methods return
  `Map<String, ErrorOr<...>>`. Each entry holds either a result value or a String error
  description (for example `'Directory Group not found'`). One bad group does not fail the
  batch. `ErrorOr` serializes to JSON as the bare value or error String, so API responses stay
  simple for the client.

The `strictMode` flag on `loadUsersForDirectoryGroups` controls infrastructure failures. When
true, implementations throw on any partial failure. When false, they log the failure and
return an error description for the groups they could not load. `DefaultRoleService` uses
non-strict mode until it holds a complete result, then strict mode, so a directory outage
never replaces good cached role data with partial data.

### Provider Selection

`DefaultRoleService` selects one enabled implementation via the `directoryGroupProvider` key
in its `xhRoleModuleConfig` soft-config:

| Value | Behavior |
|-------|----------|
| `auto` (default) | Use whichever single implementation is enabled |
| `ldap` | Always use `LdapService` |
| `entraId` | Always use `EntraIdService` |

When both services are enabled under `auto`, the framework logs an ERROR and uses
`LdapService`. This makes sure an app that experiments with Entra ID does not silently move
its role memberships to the new source. Set `directoryGroupProvider` explicitly to resolve
the conflict.

Applications with a different external source can override
`DefaultRoleService.getDirectoryService()` to return their own `DirectoryService` - see
[`authorization.md`](./authorization.md#directory-group-integration).

### Group Identifiers

The two providers identify groups differently. The stored identifier on a role is
provider-specific:

- **LDAP** - the full Distinguished Name (DN), for example
  `CN=AppUsers,OU=Groups,DC=company,DC=com`.
- **Entra ID** - the group object ID, a GUID that is stable through group renames.

The Admin Console shows a display name for each assigned group and searches the directory by
name, so admins do not have to work with raw DNs or GUIDs directly.

## Configuration

### LDAP

`LdapService` requires three soft-configs:

**`xhLdapConfig`** (json) - connection and query settings. Key entries:

| Key | Default | Description |
|-----|---------|-------------|
| `enabled` | `false` | Master switch |
| `servers` | `[]` | List of `{host, baseUserDn, baseGroupDn}` entries, queried in order |
| `usernameAttribute` | `samaccountname` | Person attribute mapped to the Hoist username |
| `timeoutMs` | `60000` | Per-query timeout |
| `cacheExpireSecs` | `300` | Query result cache duration |
| `useMatchingRuleInChain` | `false` | Use the AD-specific server-side operator for nested group membership, instead of recursive queries |
| `skipTlsCertVerification` | `false` | Disable TLS certificate checks (dev only) |

- **`xhLdapUsername`** (string) - DN of the user to bind as when querying.
- **`xhLdapPassword`** (pwd) - password for the query user.

See `LdapConfig` for the full option set and defaults.

### Entra ID

`EntraIdService` uses app-only (client credentials) auth against Microsoft Graph. It requires
an Entra ID app registration with these Microsoft Graph **application** permissions, granted
with admin consent:

- `GroupMember.Read.All` - group lookups and transitive membership resolution.
- `User.Read.All` - user lookups.

These soft-configs supply the connection:

**`xhEntraIdConfig`** (json) - query settings and master switch. Key entries:

| Key | Default | Description |
|-----|---------|-------------|
| `enabled` | `false` | Master switch |
| `usernameAttribute` | `userPrincipalName` | Graph user field mapped to the Hoist username |
| `stripUsernameDomain` | `false` | Strip the domain, so `jdoe@example.com` maps to `jdoe` |
| `timeoutMs` | `10000` | Timeout for each Graph or login request, applied to each page of a paged result |
| `cacheExpireSecs` | `300` | Query result cache duration |
| `graphBaseUrl` | `https://graph.microsoft.com/v1.0` | Graph URL, including the API version |
| `graphScope` | `https://graph.microsoft.com/.default` | OAuth scope requested for Graph access tokens |
| `loginBaseUrl` | `https://login.microsoftonline.com` | Entra ID login service, without the tenant ID |

- **`xhEntraTenantId`** (string) - tenant ID (GUID) of the Entra ID tenant.
- **`xhEntraClientId`** (string) - client ID (GUID) of the app registration.

Plus one of three credentials for the app registration. A client assertion provider takes
precedence over a certificate, and a certificate takes precedence over a client secret:

- **`xhEntraClientPfx`** (pwd) + **`xhEntraClientPfxPassword`** (pwd) - a base64-encoded
  PKCS#12 (`.pfx`/`.p12`) bundle holding the certificate uploaded to the app registration,
  its chain (if any), and its private key, plus the bundle's password (unset for a
  passwordless bundle). The recommended credential type -
  [Microsoft's guidance](https://learn.microsoft.com/en-us/entra/identity-platform/how-to-add-credentials)
  is to use certificates rather than client secrets in production. With a certificate, the
  private key never leaves the server: MSAL signs a short-lived JWT client assertion with it,
  and Entra verifies the signature against the uploaded certificate.
- **`xhEntraClientSecret`** (pwd) - a client secret. Simpler to provision, but a shared
  password sent with every token request. Not used when a certificate is configured.
- **A client assertion** - a JWT from an external identity provider that the app registration
  trusts, such as SPIFFE/SPIRE. The app supplies it in code, not in config. No secret or
  certificate is stored. See
  [Client assertions](#client-assertions-workload-identity-federation).

#### Bundle requirements

The value of `xhEntraClientPfx` must satisfy all of the following. How the bundle gets
produced - enterprise PKI, ACME, `openssl`, a cloud KMS export - does not matter.

| Requirement | Detail |
|---|---|
| **PKCS#12 container** | `.pfx`/`.p12`. Not JKS, not BCFKS, not bare PEM - the keystore type is fixed. |
| **RSA key** | The client assertion is signed **RS256**. An EC/ECDSA key loads without complaint and then fails at token acquisition with `InvalidKeyException: No installed provider supports this key`. Use an RSA key. |
| **Exactly one private key entry** | A bundle with two or more is rejected outright: `more than one certificate alias found in input stream`. Export a single identity, not a whole keystore. |
| **Private key included** | A bundle holding only certificates fails with `certificate not loaded from input stream`. |
| **Base64 of the raw bundle bytes** | Standard base64. Line wrapping and surrounding whitespace are tolerated, so a wrapped value from any encoder is safe to paste. |
| **Password optional** | Set `xhEntraClientPfxPassword` to the bundle's password, or leave it unset for a passwordless bundle. |
| **Chain optional** | Intermediates may be included but are not required - Entra validates against the uploaded certificate, not a trust path. |

PKCS#12 is the standard container for exactly this material in transit, and its base64 form
travels safely through secret managers and environment variables as a single-line string.
Parsing is handled by MSAL and the JDK's built-in PKCS#12 support - Hoist adds no certificate
parsing of its own. Enterprise PKI teams commonly issue `.pfx` bundles directly; to build one
from PEM material instead:

```bash
openssl pkcs12 -export -in cert.pem -inkey key.pem | base64   # value for xhEntraClientPfx
```

Note MSAL sends the certificate (the `x5c` header) with each token request by default, so
Subject Name + Issuer-based trust and thumbprint-free certificate rotation work without
further configuration.

#### Uploading the certificate to the app registration

The matching **public** certificate must also be uploaded to the app registration - Entra
verifies the assertion signature against it, and its SHA-1 thumbprint must match the bundle's
(see [below](#verifying-the-deployed-certificate)). Upload in the Azure portal under
**App registrations > Certificates & secrets > Certificates**, or with the Azure CLI:

```bash
az ad app credential reset --id <client-id> --cert @cert.pem --append \
  --display-name "<name>" --years 2
```

> [!CAUTION]
> Pass `--append`. Without it, `az ad app credential reset` clears every existing credential
> on the registration, including the client secret any other consumer is authenticating with.

#### Verifying the deployed certificate

To confirm the app is using the certificate you expect, compare the `thumbprint` reported by
the service's Admin Console stats against the registration's certificate list - the portal's
"Thumbprint" column, or `customKeyIdentifier` from
`az ad app show --id <client-id> --query 'keyCredentials[].customKeyIdentifier'`. Both are the
certificate's SHA-1 hash, so a match confirms the deployed bundle and the uploaded certificate
are the same one.

#### Client assertions (workload identity federation)

Some deployments give each workload an identity from an external provider and do not issue client
secrets or certificates. `EntraIdService` supports this through Microsoft's
[workload identity federation](https://learn.microsoft.com/en-us/entra/workload-id/workload-identity-federation):

1. Hoist asks MSAL for a Graph access token.
2. If MSAL has no valid cached token, it calls the app's provider for a JWT.
3. MSAL posts the JWT to the Entra token endpoint as the `client_assertion`.
4. Entra validates the JWT against the app registration's federated credential, and returns an
   ordinary Graph access token.

The external JWT never goes to Microsoft Graph.

Call `EntraIdService.setClientAssertionProvider()` to supply the JWT. Do this in `BootStrap`,
before the app's other services initialize:

```groovy
if (workloadTokenService.enabled) {
    workloadTokenService.initialize()
    entraIdService.setClientAssertionProvider {
        workloadTokenService.getToken('api://AzureADTokenExchange')
    }
}
parallelInit(services)
```

- **Order matters.** `DefaultRoleService` resolves directory groups in its `init()`. If the provider
  is not registered by then, roles based on directory groups can be missing until the next role
  refresh.
- **Initialize a plugin's token service by name.** Hoist initializes only its own services, and the
  usual `BootStrap` filter selects only services in the app's own package.
- **Register the provider only where its token source exists.** Other environments, such as local
  development, can then use a certificate or client secret.

The provider must return a non-expired JWT on every call. MSAL calls it on a background
thread, so it must be thread-safe, return promptly, and not depend on the current user or request.
Hoist waits up to 20 seconds for each access token, including the call to the provider.

Entra must also trust the token. These requirements are outside Hoist:

- The issuer signs tokens with **RS256**, the only algorithm that Microsoft
  [documents as supported](https://learn.microsoft.com/en-us/entra/workload-id/workload-identity-federation-considerations).
  SPIRE uses ES256 by default - see Microsoft's
  [SPIRE tutorial](https://learn.microsoft.com/en-us/entra/workload-id/workload-identity-federation-spiffe-spire).
- Entra can reach the issuer's OIDC discovery and key endpoints. The published signing keys include
  `"use": "sig"`. For SPIRE, set `set_key_use = true` on its OIDC discovery provider.
- The app registration has a **federated credential** that matches the token's `iss`, `sub` and
  `aud` claims exactly. The recommended audience is `api://AzureADTokenExchange`.

The Graph application permissions listed above are still required.

#### Custom endpoints

The default URLs suit the global Microsoft cloud. Change them in `xhEntraIdConfig` for two cases:

- **A national cloud.** Set all three keys to the endpoints of that cloud. Microsoft lists them in
  [national cloud deployments](https://learn.microsoft.com/en-us/graph/deployments).
- **A gateway in front of Graph.** Set `graphBaseUrl` to a gateway that serves the same API, for
  example one that filters results. Also set `graphScope` if the gateway requires a token for its
  own app registration. Otherwise, it receives a normal Graph token.

A gateway must rewrite the `@odata.nextLink` URLs in Graph responses to point to itself. Graph
returns a large result in pages and links each page to the next with a full URL. A query fails if
that link points to any origin other than that of `graphBaseUrl`. Without this check, later pages
would bypass the gateway.

The gateway must also pass through the `ConsistencyLevel` request header, which group member
lookups and all find and search methods require. It must pass through Graph status codes too.

> [!CAUTION]
> A gateway must return a 404 only when Graph does. `EntraIdService` reads any 404 as "group not
> found", so a gateway that returns a 404 for a routing problem removes the roles that users get
> from directory groups. For its own failures, the gateway must return a different error status.

#### Shared IDs and startup

The tenant ID and client ID are standalone configs. Other server-side subsystems can share
them, and deployments can override them per environment via instance configs / environment
variables (e.g. `APP_MYAPP_XH_ENTRA_TENANT_ID`). See
[`configuration.md`](./configuration.md) for the instance config override mechanism. Apps
whose clients need these values pre-auth (e.g. for OAuth login) should relay them via their
`AuthenticationService.getClientConfig()` - see
[`authentication.md`](./authentication.md).

The service acquires a Graph access token at startup when enabled, so credential problems
appear in the log immediately. A failure there does not block startup - queries retry token
acquisition on demand. If no credential is configured yet, the service logs a notice and gets
its first token when the app registers a client assertion provider.

## Username Mapping

Both services map directory records to Hoist usernames through their `usernameAttribute`
config key. This mapping is what connects directory group members to
[`HoistUser.username`](./authentication.md) values in the role system:

- Mapped values are lowercased, to match the Hoist convention that usernames are lowercase.
- Group members with no value for the attribute are excluded from role resolution.
- `LdapService.lookupUser()` and `LdapService.authenticate()` also match their username
  argument against this attribute, so user lookup, authentication, and role resolution all
  agree on what a username means.
- For Entra ID, the default `userPrincipalName` is an email-format sign-in name. Set
  `stripUsernameDomain: true` when Hoist usernames are the local part only. This also works
  for cloud-only accounts, which have no on-premises `sAMAccountName`.

## Role Management Integration

`DefaultRoleService` is the primary consumer. The integration works as follows:

1. On the primary cluster instance, a timer collects every distinct directory group assigned
   to any role and resolves them in one `loadUsersForDirectoryGroups` call. The timer runs at
   startup and every `refreshIntervalSecs` (default 300). Role changes made in the Admin
   Console trigger an immediate refresh.
2. Resolved memberships merge with direct user assignments and role inheritance to produce
   the effective role assignments, replicated across the cluster.
3. The Admin Console uses `describeDirectoryGroups` to show display names,
   `searchDirectoryGroups` to back its group picker, and per-group error descriptions to show
   inline warnings on groups that fail to resolve.

Because per-group failures return as data, a deleted group or a directory outage shows up as
a warning icon on the affected group rows - the roles UI stays functional and the rest of the
app's role assignments stay intact.

## Direct Query APIs

Beyond the `DirectoryService` contract, each service has provider-specific query methods for
application use. Consult the Groovydoc for signatures - highlights:

**`LdapService`**

- `lookupUser(username)`, `lookupGroups(dns)`, `lookupGroupMembers(dns)` - single and batch
  lookups. Nested group members are included.
- `findGroups(sNamePart)` - search groups by partial account name or CN (substring match).
- `searchOne(filter, objType, strictMode)` / `searchMany(...)` - general LDAP queries that
  return typed results. Pass `LdapPerson`, `LdapGroup`, or an application subclass. Subclass
  `LdapObject` types and override `getKeys()` to fetch additional attributes.
- `authenticate(username, password)` - validate credentials with an LDAP bind. This supports
  a form-based login strategy (see
  [`BaseAuthenticationService.login()`](./authentication.md)) and does not itself create an
  authenticated session.

**`EntraIdService`**

- `lookupUser(idOrUpn)` / `lookupUsers(idsOrUpns)` - accepts object IDs or userPrincipalNames.
- `findUsers(field, value)` - exact-match lookup on a field in `EntraUser.queryKeys`, for
  reverse lookups from other identifiers (e.g. an on-prem SID or sAMAccountName). The
  `findUser` singular variant supports identity binding - it returns the one match or null,
  and throws rather than pick from an ambiguous multi-match.
- `searchUsers(namePart, maxResults: 25, enabledOnly: false, filter: null)` - partial-name search
  for people pickers, over display name, mail and userPrincipalName. Display names match by word
  prefix. The other two fields match from their start only. Results are not cached. Pass an OData
  `$filter` expression as `filter` to narrow the search before the `maxResults` cap applies, such
  as `userType eq 'Member' and mail ne null`. It runs as an advanced query. Escape any user input
  in it.
- `lookupGroup(id)`, `lookupGroups(ids)`, `lookupGroupMembers(id | ids)` - lookups by group
  object ID. Graph resolves nested memberships server-side.
- `findGroupsByField(field, value)` - exact-match lookup on a field in `EntraGroup.queryKeys`.
  Use it to map an on-prem AD group to its Entra object ID, from its SID or sAMAccountName. The
  `findGroupByField` singular variant returns the one match or null, and throws on a multi-match.
  A sAMAccountName is unique only within its AD domain, so prefer the SID if the tenant syncs more
  than one domain.
- `findGroups(namePart)` - search groups by display name. Matching is tokenized - each word or
  separator-delimited segment of the name matches by prefix.
- Results return as typed `EntraUser` / `EntraGroup` objects with a fixed set of Graph
  fields. The service does not currently support custom subclasses - apps that need other
  Graph fields can query Graph directly.

## Performance & Robustness

- **Caching** - both services cache query results for `cacheExpireSecs` (default 300). Config
  changes clear the caches automatically.
- **Bounded parallelism** - batch lookups run in parallel, in batches of at most 25. Typical
  workloads (a modest number of distinct groups across all roles) run in a single
  fully-parallel batch. The bound is a backstop against thread and connection storms from
  very large group sets.
- **LDAP partial results** - non-strict queries log and skip a server that fails to respond,
  so callers can receive partial results across a multi-server config.
- **Graph retries** - Entra ID requests retry a bounded number of times on throttling
  (HTTP 429) and server errors, with backoff. Paged results follow Graph `nextLink` paging.
- **Nested groups** - LDAP resolves nested membership with recursive queries, or with the
  AD-specific `matchingRuleInChain` operator when configured. Graph resolves transitive
  membership server-side, from an eventually-consistent index - very recent membership
  changes can lag briefly.

## Common Pitfalls

### Both providers enabled without an explicit selection

With `directoryGroupProvider: 'auto'` and both services enabled, the framework logs an ERROR
and uses LDAP. Set the provider explicitly before you enable a second directory service.

### Switching providers orphans stored group identifiers

Roles store provider-specific group identifiers (LDAP DNs or Entra ID GUIDs). When an app
moves from one provider to the other, existing directory group assignments will not resolve.
The Admin Console flags them with per-group warnings. Re-enter the groups under the new
provider's identifier form.

Do this before you switch, because users lose the roles that they get from unresolved groups.
A role can hold both identifier forms at once. An identifier that the active provider does not
recognize does not affect other groups. Start with `HOIST_ADMIN`, so that admins keep access.

### Invalid `usernameAttribute`

The attribute must be one of the fields whitelisted for username use
(`LdapObject.usernameKeys` / `EntraUser.usernameKeys`) - other fields, even valid query
fields, are rejected. Role resolution reports an invalid value as a per-group error
description.
`LdapService.lookupUser()` and `authenticate()` throw on an invalid value.

### Missing admin consent or expired credential (Entra ID)

Graph rejects app-only queries when the required application permissions lack admin consent,
and token acquisition fails when the client secret or certificate expires. Both appear in the
startup log - `EntraIdService` warms its token at startup for exactly this reason. Client
secrets have a maximum lifetime of 24 months - track and rotate them. For certificates, the
service's Admin Console stats report the configured certificate's subject, thumbprint, and
expiry date, and an app registration can hold multiple certificates at once - upload the new
one before the old expires for zero-downtime rotation.

### Rejected certificate bundle (Entra ID)

A bundle that does not meet the [requirements above](#bundle-requirements) fails in one of two
places, and the second is the confusing one:

- **At startup, naming the config** - `Unable to load certificate credential from
  xhEntraClientPfx`, wrapping the underlying cause. `more than one certificate alias found in
  input stream` means the bundle carries multiple private key entries; `certificate not loaded
  from input stream` means it carries none. A wrong `xhEntraClientPfxPassword` surfaces here too.
- **At token acquisition, naming nothing useful** - `InvalidKeyException: No installed provider
  supports this key: sun.security.ec.ECPrivateKeyImpl`. This is an EC/ECDSA key. It loads
  cleanly and only fails when MSAL tries to sign the RS256 assertion, so the error points at the
  JCA provider rather than at the real problem. Re-issue the certificate with an RSA key.

### Rejected client assertion (Entra ID)

Entra rejects an assertion that does not match the app registration's federated credential. The
error appears in the log when `EntraIdService` requests a token. Check these causes:

- The `iss`, `sub` or `aud` claim differs from the federated credential. The match is exact and
  case-sensitive.
- The issuer does not sign with RS256, or its published keys omit `"use": "sig"`.
- The federated credential is new. It takes time to propagate, so an early request can fail.

### Per-request directory lookups on the auth path

Do not resolve directory identity from the live directory on every request. Look up what the
app needs once per session and store it on the app's user object. The query caches soften
repeated lookups, but a directory outage that outlasts `cacheExpireSecs` will then fail
lookups - and an auth path that requires them fails with it. The framework's own role
resolution is not exposed to this - it retains its last good result through an outage.

### Stale group memberships

Directory group membership changes appear only on the next role refresh cycle
(`refreshIntervalSecs`, default 300 seconds), and query caches hold results for
`cacheExpireSecs`. For development, lower these values, or use the Admin Console "Clear
Caches" action to force a refresh.
