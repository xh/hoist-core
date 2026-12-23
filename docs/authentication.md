# Authentication

## Overview

Hoist's authentication system makes sure that every request that reaches application code has
an identified, active user. Applications implement their own authentication scheme (SSO,
OAuth, form-based, etc.) by extending two abstract services:

- **`AuthenticationService`** (extends `BaseAuthenticationService`) - defines how users prove
  their identity. Runs on every request via `HoistFilter`.
- **`UserService`** (extends `BaseUserService`) - defines how usernames resolve to `HoistUser`
  objects. Supplies user lists for impersonation and admin features.

The framework supplies `IdentityService` for access to the current user throughout a request,
the `HoistUser` trait as the user contract, and impersonation support for admin
troubleshooting.

This system works in concert with [authorization](./authorization.md) - authentication
establishes *who* the user is, authorization determines *what* they can do. Apps that back
their users with a corporate directory can also use a
[directory service](./directory-services.md) for user lookup, username mapping, and
password validation.

## Source Files

| File | Location | Role |
|------|----------|------|
| `BaseAuthenticationService` | `src/main/groovy/io/xh/hoist/security/` | Abstract auth service - app must extend |
| `BaseUserService` | `src/main/groovy/io/xh/hoist/user/` | Abstract user service - app must extend |
| `HoistUser` | `src/main/groovy/io/xh/hoist/user/` | Trait defining core user properties |
| `IdentityService` | `grails-app/services/io/xh/hoist/user/` | Current user access and impersonation |
| `HoistIdentity` | `src/main/groovy/io/xh/hoist/user/` | Immutable username + authUsername pair, stored on the session and per-thread |
| `IdentitySupport` | `src/main/groovy/io/xh/hoist/user/` | Interface with `getUser()` / `getUsername()` / `getAuthUser()` / `getAuthUsername()` - implemented by `BaseService` and `BaseController`, which delegate to `IdentityService` |

## Architecture

### Authentication Flow

```
Request arrives at HoistFilter
    │
    ├── authenticateStatelessRequest() returns a user? ── Yes ──→ Pass through, no session
    │
    ├── User already in session OR URL whitelisted? ── Yes ──→ Pass through
    │
    └── No ──→ Call completeAuthentication()
                   │
                   ├── App calls setUser(request, hoistUser) ──→ User stored in session
                   │     └── Returns true ──→ Request continues
                   │
                   ├── Returns true but no user set ──→ 401 NotAuthenticatedException
                   │
                   └── Returns false ──→ Response halted (e.g. OAuth redirect in progress)
```

### Identity Storage and Propagation

The HTTP session is the durable source of truth for identity. It holds a single `xhIdentity`
attribute - a `HoistIdentity` with the apparent username and the authenticated username. The
two differ only during impersonation. A [stateless request](#stateless-requests) is the exception:
its identity lives on the thread only.

Identity accessors do not read the session directly. They read a per-thread `HoistIdentity`
cache, which the framework installs at each thread entry point:

- `HoistFilter` - at HTTP request entry, from the session.
- `HoistWebSocketHandler` - on WebSocket lifecycle callbacks, from handshake-captured
  attributes. `HoistWebSocketEndpointHandler` does the same for app endpoints.
- `HoistPromiseFactory` - propagates the caller's identity into Grails `task {}` workers.
- `ClusterTask` - propagates identity across cluster boundaries for remote service calls.

Mutating operations (`login`, `logout`, `impersonate`, `endImpersonate`,
`noteUserAuthenticated`) update the session and the thread cache together.

The framework creates a session only when `noteUserAuthenticated()` stores a verified user.
All other session access uses `getSession(false)`, which returns `null` rather than create a
new session. This prevents denial-of-service attacks that exhaust server memory with sessions for
unauthenticated requests.

## Key Classes

### BaseAuthenticationService

The abstract service that applications extend to define their authentication scheme. The
framework calls `allowRequest()` on every request via `HoistFilter`. That method is not for
override - it checks for an existing session user or a whitelisted URL, calls the app's
`completeAuthentication()` when needed, and catches every exception. Failures are logged and
returned to the client as an opaque HTTP status, with no detail for unverified callers.

The app-facing contract:

| Method | Default | Override to... |
|--------|---------|----------------|
| `completeAuthentication(request, response)` | abstract | Implement the app's auth scheme - required |
| `login(request, username, password)` | returns `false` | Support interactive form-based login |
| `logout()` | returns `false` | Support explicit logout - clear app-specific auth state |
| `getClientConfig()` | empty map | Send auth config to the client before authentication |
| `authenticateStatelessRequest(request)` | returns `null` | Recognize and check a [stateless request](#stateless-requests) |
| `isWhitelist(request)` | exact match on `whitelistURIs` | Apply custom whitelist logic |

#### `completeAuthentication()`

The core method to implement:

```groovy
class AuthenticationService extends BaseAuthenticationService {

    protected boolean completeAuthentication(HttpServletRequest request,
                                             HttpServletResponse response) {
        // Example: read an SSO header and look up the user
        String ssoUsername = request.getHeader('X-SSO-User')
        if (ssoUsername) {
            def user = userService.find(ssoUsername)
            if (user) {
                setUser(request, user)
                return true
            }
        }
        // No auth info available - redirect to SSO login
        response.sendRedirect('/sso/login')
        return false
    }
}
```

Return values:

- `true` + `setUser()` called → request continues with the authenticated user.
- `true` + no `setUser()` → framework throws a 401 (authentication failed).
- `false` → the response is already handled (e.g. a redirect). Framework takes no action.

Call `setUser(request, hoistUser)` when a user is verified. It rejects inactive users with
`NotAuthorizedException` and stores the user in the session via
`IdentityService.noteUserAuthenticated()`.

#### Interactive login and logout

Apps with form-based login override `login()`. A common pattern validates the password with
an LDAP bind via [`LdapService.authenticate()`](./directory-services.md):

```groovy
boolean login(HttpServletRequest request, String username, String password) {
    if (ldapService.authenticate(username, password)) {
        def user = userService.find(username)
        if (user) {
            setUser(request, user)
            return true
        }
    }
    return false
}
```

SSO-based applications leave the `false` defaults in place. The framework's `/xh/login` and
`/xh/logout` endpoints call these methods via `IdentityService`, which supplies the current
request and clears the session identity after a confirmed logout.

#### Whitelisted URIs

`whitelistURIs` lists URIs that bypass authentication: `/xh/ping` (and its legacy `/ping`
alias), `/xh/login`, `/xh/logout`, `/xh/version`, and `/xh/authConfig`. Subclasses can add
entries in their constructor or `init()`. The list deliberately excludes the client's
`authStatus` check URI - SSO apps need that request to reach `completeAuthentication()` so
they can install a user on the session.

Each entry is a full path below the app's context path, such as `/webhooks/trigger`. The default
`isWhitelist()` compares the whole path, so `/trigger` does not match a request for
`/webhooks/trigger`.

#### Stateless requests

Some callers hold no session and authenticate each request on their own. Examples are another app
that calls this server with a token, and a service that presents an API key or a client certificate.
A session for each of these would cost memory on the server and bind the caller to one instance. It
would also let a cookie stand in for the credentials.

To serve them, override `authenticateStatelessRequest(request)` in `AuthenticationService`. Hoist
calls it for every request, before any other authentication. It returns one of three things:

- `null` for a request that is not stateless. Hoist then authenticates it by session.
- The username of the caller, for a stateless request with valid credentials.
- An exception, for a stateless request with missing or invalid credentials.

```groovy
class AuthenticationService extends BaseAuthenticationService {

    def apiKeyService

    protected String authenticateStatelessRequest(HttpServletRequest request) {
        def key = request.getHeader('X-Api-Key')
        if (!key) return null

        def client = apiKeyService.find(key)
        if (!client) throw new NotAuthenticatedException()
        if (!client.scopes.contains('orders.read')) throw new NotAuthorizedException()

        request.setAttribute('clientId', client.id)
        return client.username
    }
}
```

**Recognize these requests by a signal that the app's own client never sends,** such as a dedicated
header. Return `null` quickly for requests without it. Some signals are unsafe:

- `Authorization: Bearer`, if the app's own client sends its token that way, as an OAuth client
  often does. Every request of the app would then be stateless.
- A path prefix checked with `startsWith()`. `/api` also matches `/apiary`, and encoded or `..`
  paths can reach it. Match whole segments of the decoded path below the context path.

Hoist does not read the credentials itself. That stays in app code, so any scheme works. For a
stateless request:

- Hoist ignores any session on the request and creates none. The user applies to that request only,
  so any instance in the cluster can serve it. Controller code should not use the session either.
- An unknown username returns a 401 and an inactive user returns a 403. An exception returns its own
  status, with an empty body. Any exception that is not an `HttpException` returns a 500, so convert
  the exceptions of a token library. A failed `JSONClient` call to an identity provider passes on the
  provider's status, such as a 404, unless you convert it.
- Impersonation does not apply. An attempt to start it, to call `setUser()`, or to log out, throws.
- A CORS preflight needs no credentials. Grails answers it before Hoist authenticates.

Mark each controller or action that serves stateless requests with `@Stateless`, in addition to its
access annotation. A stateless request reaches only these endpoints, on any route, and they accept
no other request. Either refusal returns a 401.

[App WebSocket endpoints](./websocket.md#app-websocket-endpoints) are an exception. They have no
annotations, so a stateless request can open any of them. To limit this, refuse the handshake in
`authenticateStatelessRequest()`.

```groovy
@Stateless
@AccessAll
class OrderApiController extends BaseController {
    def list() { renderJSON(orderService.listFor(user)) }
}
```

### BaseUserService

Abstract service that applications extend to define user lookup and listing:

| Method | Contract |
|--------|----------|
| `find(username)` | Resolve a username to a `HoistUser`, or null. Called multiple times per request - must be fast |
| `list(activeOnly)` | Return all users, optionally active-only. Used by admin features and impersonation |
| `impersonationTargetsForUser(authUser)` | Users that `authUser` can impersonate. Default filters for safety |

Because `find()` runs multiple times per request, back it with a cache:

```groovy
class UserService extends BaseUserService {
    private Cache<String, AppUser> userCache

    void init() {
        userCache = createCache(name: 'users', expireTime: 5 * MINUTES)
    }

    HoistUser find(String username) {
        userCache.getOrCreate(username) {
            AppUser.findByUsername(username)
        }
    }

    List<AppUser> list(boolean activeOnly) {
        activeOnly ? AppUser.findAllByActive(true) : AppUser.list()
    }
}
```

The default `impersonationTargetsForUser()` returns an empty list for users who cannot
impersonate and blocks non-admins from impersonating `HOIST_ADMIN` users. Overrides should
call `super` first - it prevents privilege escalation.

### HoistUser

A Groovy trait that defines the core properties and behaviors of every user object.
Application user classes implement this trait. `HoistUser` implements `JSONFormat` with a
default `formatForJSON()` that serializes `username`, `email`, `displayName`, and `active`.

Required (abstract) properties:

| Property | Type | Description |
|----------|------|-------------|
| `username` | `String` | Unique identifier - must be lowercase, no spaces |
| `email` | `String` | User's email address |
| `isActive` | `boolean` | Whether the user is active |

Provided properties and methods:

| Member | Description |
|--------|-------------|
| `displayName` | Human-readable name - defaults to `username` |
| `roles` | All assigned roles, from `RoleService` |
| `hasRole()` / `hasAnyRole()` / `hasAllRoles()` | Role checks - see [authorization](./authorization.md) |
| `isHoistAdmin` / `isHoistAdminReader` / `canImpersonate` | Built-in role checks |
| `hasGate(name)` | Lightweight feature gate, backed by soft-config |

A gate is a `string`-type config that holds a comma-delimited list of usernames, or `*` for
all users. `hasGate()` reads it via `ConfigService.getStringList()`. Gates restrict access to
features under development without the overhead of a dedicated role.

The static helper `HoistUser.validateUsername()` checks the username convention - lowercase,
no spaces. The framework does not enforce this at authentication time. Apps must make sure
their usernames satisfy it, as usernames key user preferences, tracking, and role
assignments.

### IdentityService

The framework service for access to the current user. Not for override.

| Method | Returns | Description |
|--------|---------|-------------|
| `getUser()` | `HoistUser` | Current apparent user (the impersonated user, if active) |
| `getUsername()` | `String` | Current apparent username |
| `getAuthUser()` | `HoistUser` | Authenticated user (ignores impersonation) |
| `getAuthUsername()` | `String` | Authenticated username |
| `isImpersonating()` | `boolean` | Whether impersonation is active |

These methods return `null` on threads with no installed identity - for example, a timer's
background thread that no request initiated. See
[Identity Storage and Propagation](#identity-storage-and-propagation) for where the framework
installs identity automatically.

`getClientConfig()` returns identity information for the client. The shape depends on
impersonation state:

- **Normal:** `{user, roles}` - the authenticated user and their roles.
- **Impersonating:** `{apparentUser, apparentUserRoles, authUser, authUserRoles}` - both
  users, so the client can display impersonation state.

### Impersonation

Impersonation lets administrators "become" another user for troubleshooting. The impersonated
user's roles, preferences, and identity apply to all subsequent requests.

```groovy
// Start impersonation (requires HOIST_IMPERSONATOR role)
identityService.impersonate('jane.doe')

// During impersonation:
identityService.user               // → jane.doe's HoistUser
identityService.authUser           // → original admin's HoistUser
identityService.isImpersonating()  // → true

// End impersonation
identityService.endImpersonate()
```

Security controls:

- The user must have the `HOIST_IMPERSONATOR` role.
- Impersonation must be enabled via the `xhEnableImpersonation` soft-config (boolean).
- Non-admins cannot impersonate users with the `HOIST_ADMIN` role.
- All impersonation events are tracked via `TrackService` with `WARN` severity.

## Application Implementation

Applications must create two concrete services and a user class:

```groovy
// grails-app/services/com/myapp/AuthenticationService.groovy
class AuthenticationService extends BaseAuthenticationService {

    def userService

    protected boolean completeAuthentication(HttpServletRequest request,
                                             HttpServletResponse response) {
        String username = extractUsernameFromSSOHeaders(request)
        if (username) {
            def user = userService.find(username)
            if (user) {
                setUser(request, user)
                return true
            }
        }
        return true  // Let the framework throw a 401
    }
}
```

```groovy
// grails-app/services/com/myapp/UserService.groovy
class UserService extends BaseUserService {

    HoistUser find(String username) {
        AppUser.findByUsername(username)
    }

    List<AppUser> list(boolean activeOnly) {
        activeOnly ? AppUser.findAllByActive(true) : AppUser.list()
    }
}
```

```groovy
// grails-app/domain/com/myapp/AppUser.groovy
class AppUser implements HoistUser {
    String username
    String email
    String displayName
    boolean active

    boolean isActive() { active }
}
```

## Client Integration

The authentication system integrates with hoist-react's initialization flow:

1. The client calls `/xh/authConfig` to get `BaseAuthenticationService.getClientConfig()`.
2. The client calls `/xh/authStatus`. If the user has a valid session, the server returns
   identity info via `IdentityService.getClientConfig()`.
3. If no session exists, the server's `completeAuthentication()` handles the auth flow
   (redirect, challenge, etc.).
4. Once authenticated, the client receives roles, user info, and impersonation state.

## Common Pitfalls

### Slow `find()` implementation

`BaseUserService.find()` runs multiple times per request. A database query on every call will
severely impact performance. Always cache user lookups:

```groovy
// ✅ Do: cache user lookups
HoistUser find(String username) {
    userCache.getOrCreate(username) { AppUser.findByUsername(username) }
}

// ❌ Don't: query the database on every call
HoistUser find(String username) {
    AppUser.findByUsername(username)
}
```

### Duplicating the active-user check

`setUser()` rejects inactive users with `NotAuthorizedException`. Do not repeat this check in
`completeAuthentication()` - let the framework handle it.

### Leaking auth details to unauthenticated clients

`allowRequest()` deliberately returns opaque errors, with no stack traces or detailed
messages, to clients that are not authenticated. Do not override this method - put custom
logic in `completeAuthentication()`.

### Creating sessions on unauthenticated requests

Outside of `noteUserAuthenticated()`, `IdentityService` only reads existing sessions via
`getSession(false)`. Do not call `request.getSession(true)` in authentication code before you
verify the user. This prevents memory exhaustion from bots or scanners that hit
unauthenticated endpoints.
