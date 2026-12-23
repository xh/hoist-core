# Authorization

## Overview

Hoist's authorization system enforces role-based access control across all controller endpoints.
`HoistInterceptor` checks every request against annotations that declare which roles are required.
Applications supply a `RoleService` to manage roles - either the built-in `DefaultRoleService`
(database-backed with Admin Console UI) or a custom role assignment strategy.

This system works in concert with [authentication](./authentication.md) - authentication
establishes *who* the user is, authorization determines *what* they can do.

## Source Files

| File | Location | Role |
|------|----------|------|
| `BaseRoleService` | `src/main/groovy/io/xh/hoist/role/` | Abstract role service contract |
| `DefaultRoleService` | `src/main/groovy/io/xh/hoist/role/provided/` | Database-backed implementation with Admin UI |
| `DefaultRoleAdminService` | `grails-app/services/io/xh/hoist/role/provided/` | Admin Console read operations (role listing with effective memberships) |
| `DefaultRoleUpdateService` | `grails-app/services/io/xh/hoist/role/provided/` | Role mutations (CRUD, `ensureRequiredRolesCreated`, `assignRole`) |
| `RoleAdminController` | `grails-app/controllers/io/xh/hoist/admin/` | Admin Console endpoints for role management |
| `RoleSpec` | `src/main/groovy/io/xh/hoist/role/provided/` | Typed specification for required role definitions |
| `Role` | `grails-app/domain/io/xh/hoist/role/provided/` | GORM domain - role definitions |
| `RoleMember` | `grails-app/domain/io/xh/hoist/role/provided/` | GORM domain - role memberships |
| `HoistInterceptor` | `grails-app/controllers/io/xh/hoist/` | Grails interceptor enforcing annotations |
| `@AccessRequiresRole` | `src/main/groovy/io/xh/hoist/security/` | Single role annotation |
| `@AccessRequiresAnyRole` | `src/main/groovy/io/xh/hoist/security/` | Any-of-roles annotation |
| `@AccessRequiresAllRoles` | `src/main/groovy/io/xh/hoist/security/` | All-of-roles annotation |
| `@AccessAll` | `src/main/groovy/io/xh/hoist/security/` | Open access annotation |
| `@Stateless` | `src/main/groovy/io/xh/hoist/security/` | Marks the controllers, actions and app WebSocket endpoints that serve stateless requests |
| `@Access` | `src/main/groovy/io/xh/hoist/security/` | Deprecated legacy annotation (equivalent to `@AccessRequiresAllRoles`) |

## Architecture

### Access Control Flow

When a request reaches the `HoistInterceptor` (after authentication in `HoistFilter`):

1. The interceptor resolves the controller action to a Java `Method` object.
2. It searches for an access annotation - first on the method, then on the controller class.
3. The first annotation found is evaluated against the current user's roles.
4. If the check passes, the request proceeds. If not, a `NotAuthorizedException` (403) is thrown.

Method-level annotations take precedence over class-level annotations, allowing a restrictive class
default with more permissive (or more restrictive) overrides on specific actions.

### Role Resolution

The `HoistUser.getRoles()` method delegates to `RoleService.getRolesForUser()` to determine which
roles a user has. This is called during annotation evaluation and is also serialized to the
hoist-react client for client-side role checks.

## Key Classes

### Access Annotations

Every controller endpoint **must** have one of these annotations (on either the method or the
class) or the request will fail:

#### `@AccessRequiresRole`

Requires the user to have a specific single role:

```groovy
@AccessRequiresRole('TRADE_MANAGER')
def executeTrade() { /* ... */ }
```

#### `@AccessRequiresAnyRole`

Requires the user to have at least one of the specified roles:

```groovy
@AccessRequiresAnyRole(['TRADER', 'TRADE_MANAGER', 'TRADE_VIEWER'])
def viewTrades() { /* ... */ }
```

#### `@AccessRequiresAllRoles`

Requires the user to have all of the specified roles:

```groovy
@AccessRequiresAllRoles(['REVIEWER', 'APPROVER'])
def approveReview() { /* ... */ }
```

#### `@AccessAll`

Allows any authenticated user, regardless of roles:

```groovy
@AccessAll
def healthCheck() { /* ... */ }
```

#### `@Stateless`

Marks a controller, action or `HoistWebSocketEndpoint` class that serves stateless requests. A
stateless request reaches only these endpoints, and they accept no other request. Either refusal
returns a 401. This is not an access annotation: on a controller or action, use it together with one
of the above. See
[Stateless requests](./authentication.md#stateless-requests).

#### `@Access` (Deprecated)

Legacy annotation equivalent to `@AccessRequiresAllRoles`. Use the newer, more explicit annotations
instead.

### Typical Controller Pattern

```groovy
@AccessRequiresRole('APP_USER')
class PositionController extends BaseController {

    // Inherits APP_USER requirement from class annotation
    def listPositions() { /* ... */ }

    // Overrides class annotation with stricter requirement
    @AccessRequiresRole('TRADE_MANAGER')
    def closePosition() { /* ... */ }

    // Open to all authenticated users despite class annotation
    @AccessAll
    def getVersion() { /* ... */ }
}
```

### BaseRoleService

Abstract base that applications must extend (directly or via `DefaultRoleService`). Defines the
contract for role assignment queries.

#### Abstract Methods

| Method | Returns | Description |
|--------|---------|-------------|
| `getAllRoleAssignments()` | `Map<String, Set<String>>` | Map of role name → assigned usernames |
| `getRolesForUser(username)` | `Set<String>` | All roles for a specific user |
| `getUsersForRole(role)` | `Set<String>` | All users with a specific role |

These methods are called frequently and should be fast - backed by caching if the underlying
data source is expensive.

### DefaultRoleService

A production-ready, self-contained implementation that stores roles and their memberships within the
application's own database. Provides full Admin Console support, directory group integration,
and role inheritance. This is a strong default for applications that do not have an external,
customer-mandated source for role assignments.

#### Features

- **Database storage** - Roles stored as `Role` and `RoleMember` GORM domain objects.
- **Admin Console UI** - Full CRUD for roles and memberships via the Hoist Admin Console.
- **Role inheritance** - Roles can include other roles as members, enabling hierarchical structures.
- **Directory group integration** - Roles can include groups from LDAP / Active Directory or
  Microsoft Entra ID, with group members resolved automatically.
- **Cluster-safe caching** - Role assignments are cached in a replicated `CachedValue` and
  refreshed on a configurable timer.

#### Using DefaultRoleService

The simplest approach - extend it as your app's `RoleService`:

```groovy
// In grails-app/services/com/myapp/RoleService.groovy
package com.myapp

import io.xh.hoist.role.provided.DefaultRoleService
import io.xh.hoist.role.provided.RoleSpec

class RoleService extends DefaultRoleService {

    protected void ensureRequiredConfigAndRolesCreated() {
        super.ensureRequiredConfigAndRolesCreated()

        // Create app-specific roles (no-op if they already exist)
        ensureRequiredRolesCreated([
            new RoleSpec(name: 'APP_USER', category: 'App', notes: 'Standard application access', roles: ['APP_ADMIN']),
            new RoleSpec(name: 'APP_ADMIN', category: 'App', notes: 'Full admin access'),
            new RoleSpec(name: 'TRADER', category: 'Trading', notes: 'Can execute trades')
        ])
    }
}
```

Alternatively, if no customization is needed, register `DefaultRoleService` directly as a Spring
bean via `grails-app/conf/spring/resources.groovy`:

```groovy
beans = {
    roleService(DefaultRoleService)
}
```

#### Role Inheritance

Roles can include other roles as members, creating an inheritance hierarchy. The `roles` field on a
role definition means "members of these listed roles also get this role":

```groovy
ensureRequiredRolesCreated([
    new RoleSpec(name: 'APP_USER',  category: 'App', roles: ['APP_ADMIN']),  // admins also get APP_USER
    new RoleSpec(name: 'APP_ADMIN', category: 'App'),
])
```

In this example, `APP_USER` lists `APP_ADMIN` in its `roles` field, meaning all `APP_ADMIN` members
automatically receive `APP_USER` as well.

#### Directory Group Integration

Roles can include groups from an external corporate directory - LDAP / Active Directory or
Microsoft Entra ID. `DefaultRoleService` resolves group membership through an enabled
`DirectoryService` implementation. See [`directory-services.md`](./directory-services.md) for
provider selection, configuration, and the group identifier forms (LDAP DNs vs. Entra ID
object IDs):

```groovy
ensureRequiredRolesCreated([
    new RoleSpec(name: 'APP_USER', directoryGroups: ['CN=AppUsers,OU=Groups,DC=company,DC=com'])
])
```

Applications with a different external source can override `getDirectoryService()` to return
their own implementation of the narrow `DirectoryService` interface. That single override backs
membership resolution, Admin Console display names, and group search alike.

#### Customization Points

`DefaultRoleService` has several properties and methods that subclasses can override:

| Property / Method | Default | Description |
|-------------------|---------|-------------|
| `getUserAssignmentSupported()` | `true` | Set to `false` to disable direct user-to-role assignment |
| `getDirectoryGroupsSupported()` | `true` | Set to `false` to disable directory group membership |
| `getDirectoryGroupsDescription()` | From the selected `DirectoryService` | Short string for Admin Console tooltip |
| `getDirectoryService()` | `LdapService` or `EntraIdService`, per `directoryGroupProvider` | Override to resolve groups from another source |

#### Configuration

`DefaultRoleService` creates and uses the `xhRoleModuleConfig` soft configuration:

```json
{
  "refreshIntervalSecs": 300,
  "directoryGroupProvider": "auto"
}
```

`refreshIntervalSecs` controls how often the role assignment cache is rebuilt from external sources
such as directory groups. Changes to roles made via the Admin Console trigger an immediate cache
rebuild, and the result is propagated to all cluster instances via the replicated `CachedValue`. The
timer interval primarily governs how quickly changes to external directory group memberships are
picked up.

`directoryGroupProvider` selects which directory service resolves directory groups - `ldap`,
`entraId`, or `auto`. See [`directory-services.md`](./directory-services.md#provider-selection).

#### Bootstrap Admin User

For local development, you can configure an initial admin user via an instance config environment
variable. Instance config env vars follow the naming convention `APP_[APP_CODE]_[KEY]`, where the
key is converted from camelCase to UPPER_SNAKE_CASE:

```bash
# For an app with code "myapp"
APP_MYAPP_BOOTSTRAP_ADMIN_USER=dev.user
```

This can also be set via a `.env` file or other mechanism that injects environment variables before
the app starts. See [`configuration.md`](./configuration.md) for full details on instance config
sources.

This user will always have the `HOIST_ADMIN`, `HOIST_ADMIN_READER`, and `HOIST_ROLE_MANAGER` roles,
even if no roles are configured in the database. This feature is restricted by the framework to
local development environments only (`isLocalDevelopment && !isProduction`) and has no effect in
production.

### Role and RoleMember Domains

#### Role

| Property | Type | Description |
|----------|------|-------------|
| `name` | `String` | Unique role name (primary key, case-insensitive) |
| `category` | `String` | Optional grouping for Admin Console display |
| `notes` | `String` | Optional description |
| `lastUpdated` | `Date` | Timestamp of last change |
| `lastUpdatedBy` | `String` | User who made the last change |
| `members` | `Set<RoleMember>` | Role memberships (cascade delete) |

Stored in table `xh_role`.

#### RoleMember

| Property | Type | Description |
|----------|------|-------------|
| `type` | `enum` | `USER`, `DIRECTORY_GROUP`, or `ROLE` |
| `name` | `String` | Username, directory group identifier, or role name |
| `dateCreated` | `Date` | When the membership was created |
| `createdBy` | `String` | Who created the membership |

Stored in table `xh_role_member`. Unique constraint on `(type, role, name)`.

### Built-in Roles

Hoist defines four built-in roles that `DefaultRoleService` creates automatically:

| Role | Purpose |
|------|---------|
| `HOIST_ADMIN` | Full access to the Hoist Admin Console |
| `HOIST_ADMIN_READER` | Read-only Admin Console access (lists `HOIST_ADMIN` in its `roles` field) |
| `HOIST_IMPERSONATOR` | Can impersonate other users (lists `HOIST_ADMIN` in its `roles` field) |
| `HOIST_ROLE_MANAGER` | Can manage roles and memberships in the Admin Console |

Note that `HOIST_ADMIN_READER` and `HOIST_IMPERSONATOR` both list `HOIST_ADMIN` in their `roles`
field. This means all `HOIST_ADMIN` users automatically receive these less-privileged roles as well,
so admins always have read-only access and impersonation capabilities. `HOIST_ROLE_MANAGER` is
intentionally independent - `HOIST_ADMIN` does *not* automatically grant role management, so this
capability must be explicitly assigned.

The `RoleAdminController` enforces an additional impersonation guard on write operations: `create`,
`update`, and `delete` actions verify that the **auth user** (not the apparent/impersonated user)
has `HOIST_ROLE_MANAGER`. This prevents an admin from impersonating a role manager to modify roles.

## Application Implementation

### Using DefaultRoleService

`DefaultRoleService` is a strong default - production-ready, self-contained within the app and
its database, and complete with an Admin Console UI for managing roles. Most applications should
extend it and create app-specific roles in `ensureRequiredConfigAndRolesCreated()`.

The `ensureRequiredRolesCreated()` method accepts a `List<RoleSpec>` where each `RoleSpec` specifies
the role's `name` and optional fields (`category`, `notes`, `users`, `directoryGroups`, `roles`).
It creates any missing roles with the supplied defaults - existing roles are never modified. A
deprecated overload accepting `List<Map>` is still supported for backward compatibility but should
be migrated to `RoleSpec`.

### Custom RoleService

Hoist is deliberately flexible about where role assignments come from. Some applications or customer
environments have an existing, preferred source of truth for roles - e.g. JWT claims from an OAuth
provider or a customer-provided API. In these cases, extend `BaseRoleService` directly and implement
the three abstract methods to query that external source:

```groovy
class RoleService extends BaseRoleService {

    private CachedValue<Map<String, Set<String>>> roleAssignments

    void init() {
        roleAssignments = createCachedValue(name: 'roleAssignments', replicate: true)
        createTimer(
            name: 'refreshRoles',
            runFn: this.&refresh,
            interval: 5 * MINUTES,
            primaryOnly: true
        )
    }

    Map<String, Set<String>> getAllRoleAssignments() {
        roleAssignments.get() ?: [:]
    }

    Set<String> getRolesForUser(String username) {
        allRoleAssignments.findAll { it.value.contains(username) }.keySet()
    }

    Set<String> getUsersForRole(String role) {
        allRoleAssignments[role] ?: [] as Set
    }

    private void refresh() {
        roleAssignments.set(loadRolesFromExternalSystem())
    }
}
```

## Common Patterns

### Checking Roles in Service Code

While annotations handle controller-level access, services can check roles directly via the user:

```groovy
class TradeService extends BaseService {

    void executeTrade(Trade trade) {
        if (!user.hasRole('TRADE_MANAGER')) {
            throw new NotAuthorizedException('Insufficient permissions to execute trades')
        }
        // Execute the trade...
    }
}
```

### Programmatic Role Assignment

`DefaultRoleService` supports programmatic assignment via `assignRole()`:

```groovy
class BootStrap {
    def roleService

    def init = {
        roleService.assignRole(someUser, 'APP_ADMIN')
    }
}
```

### Soft-Config Gates

`HoistUser` also has a `hasGate(String)` method - a lighter-weight access mechanism backed by
soft configuration rather than the role system. A gate is a `string`-type `AppConfig` that holds a
comma-delimited list of usernames, or `*` for all users:

```groovy
// Check if the current user has access to a gated feature
if (user.hasGate('myNewFeatureGate')) {
    // Feature enabled for this user
}
```

Gates are useful for restricting access to features that are under development or pending review,
without the overhead of creating and managing a dedicated role. They are checked against the
current user's username - if the config contains `*` or the user's username, the gate passes.

## Client Integration

The server sends role assignments to the hoist-react client as part of the identity response from
`IdentityService.getClientConfig()`. The client receives a `roles` set (or `apparentUserRoles` /
`authUserRoles` during impersonation) and can check roles via `XH.getUser().hasRole()`.

This enables client-side UI decisions (showing/hiding buttons, menus) while the server enforces
actual access control via annotations.

See [`authentication.md`](./authentication.md) for the full identity response structure.

## Common Pitfalls

### Relying on client-side role checks for security

Client-side role checks in hoist-react are for UI convenience only. The server's
`HoistInterceptor` is the actual security enforcement. Always annotate controller endpoints
regardless of client-side checks. Some `@AccessAll` framework endpoints enforce finer-grained rules
in their services - for example, who may manage ViewManager global views is configured on the
server via `xhJsonBlobConfig`. See [`jsonblob.md`](./jsonblob.md#access-control).

### Case sensitivity in usernames

`DefaultRoleService` lowercases usernames when storing `RoleMember` entries of type `USER`. The
`getRolesForUser()` lookup is also case-insensitive. However, custom `RoleService` implementations
should be careful to normalize case consistently.

### Stale directory group memberships

`DefaultRoleService` refreshes its cache on a timer (default 300 seconds). Role changes made via
the Admin Console trigger an immediate rebuild that propagates to all cluster instances. However,
changes to external directory group memberships are only picked up on the next timer cycle. For
development, reduce the `refreshIntervalSecs` in `xhRoleModuleConfig`, or use the Admin Console's
"Clear Caches" action to force a rebuild.

### Not creating required roles in `ensureRequiredConfigAndRolesCreated()`

If you reference roles in `@AccessRequiresRole` annotations but do not create them in
`ensureRequiredConfigAndRolesCreated()`, the application will start but no users will have those
roles. Always declare app-specific roles during service initialization.
