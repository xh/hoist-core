# Request Flow

## Overview

Every HTTP request in a Hoist application passes through a well-defined pipeline before reaching
application code. This pipeline handles instance readiness, authentication, URL routing, role-based
access control, and exception handling — ensuring that by the time a controller action executes, the
user is authenticated and authorized.

Understanding this flow is essential for debugging request failures, implementing custom
authentication, and knowing where to add cross-cutting concerns.

## Source Files

| File | Location | Role |
|------|----------|------|
| `HoistCoreGrailsPlugin` | `src/main/groovy/io/xh/hoist/` | Plugin descriptor — registers filter, initializes Hazelcast |
| `HoistFilter` | `src/main/groovy/io/xh/hoist/` | Servlet filter — auth gating, instance readiness, top-level exception catching |
| `UrlMappings` | `grails-app/controllers/io/xh/hoist/` | URL pattern routing |
| `HoistInterceptor` | `grails-app/controllers/io/xh/hoist/` | Grails interceptor — role annotation checks |
| `BaseController` | `grails-app/controllers/io/xh/hoist/` | Base controller — JSON rendering, exception handling |

## Architecture

### Request Pipeline

```
HTTP Request
    │
    ▼
┌─────────────────────────────┐
│  1. HoistFilter             │  Servlet filter (highest precedence)
│     • ensureRunning()       │  Verify instance is ready to serve
│     • allowRequest()        │  Authenticate user (or whitelist)
│     • catch exceptions      │  Top-level exception safety net
└─────────────────────────────┘
    │
    ▼
┌─────────────────────────────┐
│  2. UrlMappings             │  Grails URL routing
│     • /rest/$controller     │  REST CRUD endpoints
│     • /$controller/$action  │  Standard controller endpoints
│     • /proxy/$name/$url     │  Proxy pass-through
└─────────────────────────────┘
    │
    ▼
┌─────────────────────────────┐
│  3. HoistInterceptor       │  Grails interceptor (matches all)
│     • Find controller method│  Resolve action to a Method
│     • Check @Access* ann.   │  Evaluate role annotations
│     • 404 if no method      │  NotFoundException for bad routes
│     • 403 if not authorized │  NotAuthorizedException for role failures
│     • catch exceptions      │  Renders errors directly to response
└─────────────────────────────┘
    │
    ▼
┌─────────────────────────────┐
│  4. Controller Action       │  Application code
│     • parseRequestJSON()    │  Read request body
│     • Business logic        │  Process the request
│     • renderJSON()          │  Write JSON response
└─────────────────────────────┘
```

## Key Classes

### HoistCoreGrailsPlugin

The plugin descriptor bootstraps the entire Hoist server-side framework. Its key responsibilities
during startup:

1. **Configures logging** — Creates a `LogbackConfig` (app-customizable) before anything else.
2. **Initializes Hazelcast** — Calls `ClusterService.initializeHazelcast()` to start the
   Hazelcast instance. This is required even for single-instance deployments, as Hoist's caching
   and distributed data structures are built on Hazelcast.
3. **Registers `HoistFilter`** — As a `FilterRegistrationBean` at `HIGHEST_PRECEDENCE + 40`,
   ensuring it runs before Grails' built-in filters.
4. **Optionally enables WebSocket** — If `hoist.enableWebSockets` is `true` in application config.
5. **Registers `ExceptionHandler`** — A Spring bean for consistent exception rendering.

On shutdown, it orchestrates cleanup in order: sets instance state to `STOPPING`, shuts down all
timers, then shuts down Hazelcast.

### HoistFilter

The outermost entry point for all HTTP requests. Registered as a Jakarta `Filter` at very high
precedence so it wraps even Grails' internal filters.

```groovy
void doFilter(ServletRequest request, ServletResponse response, FilterChain chain) {
    try {
        clusterService.ensureRunning()
        if (authenticationService.allowRequest(httpRequest, httpResponse)) {
            chain.doFilter(request, response)
        }
    } catch (Throwable t) {
        Utils.handleException(exception: t, renderTo: httpResponse, logTo: this)
    }
}
```

The filter performs three critical functions:

1. **Instance readiness** — `clusterService.ensureRunning()` verifies that the server instance is
   in a `RUNNING` state. If the instance is still starting up or shutting down, the request is
   rejected with an `InstanceNotAvailableException` before any other processing.

2. **Authentication gating** — The filter first resolves the request's controller and action with
   Grails' URL mappings, and keeps them on the request as a `HoistRoute`. It names the request's
   trace span from them. If the controller has `@Stateless`,
   `authenticationService.allowRequest()` calls `authenticateStatelessRequest()` and ignores any
   session. See [Stateless requests](./authentication.md#stateless-requests). For any other request, it
   first checks if the request already has an authenticated user (`identityService.findAuthUser(request)`) **or** if the
   request path is whitelisted (`isWhitelist(request)`). The path below the context path must match
   a whitelist entry exactly. Whitelisted endpoints (`/ping`, `/xh/login`, `/xh/logout`, `/xh/ping`,
   `/xh/version`, and `/xh/authConfig` by default) are allowed through without authentication. If
   neither condition is met, the filter calls `completeAuthentication()` to attempt authentication.
   If `allowRequest()` returns `false`, the request is halted (e.g., during an OAuth redirect). See
   [`authentication.md`](./authentication.md) for details.

3. **Top-level exception handling** — Any uncaught exception from the rest of the request pipeline
   (e.g., `ensureRunning()` failures, Grails internals) is caught here and rendered as a JSON
   error response. Note that `allowRequest()` handles its own exceptions internally (see
   [Exception Handling in the Pipeline](#exception-handling-in-the-pipeline)).

### UrlMappings

Defines URL patterns that route requests to controller actions:

| Pattern | Routes To | Purpose |
|---------|-----------|---------|
| `/` | `DefaultController` (if app-provided) | Root redirect |
| `/$controller/$action?/$id?(.$format)?` | Standard dispatch | General controller endpoints |
| `/rest/$controller/$id?` | `POST→create, GET→read, PUT→update, DELETE→delete` | REST CRUD |
| `/rest/$controller/bulkUpdate` | `bulkUpdate` action | Bulk update endpoint |
| `/rest/$controller/bulkDelete` | `bulkDelete` action | Bulk delete endpoint |
| `/rest/$controller/lookupData` | `lookupData` action | Lookup data for dropdowns |
| `/proxy/$name/$url**` | `ProxyImplController` | API proxy pass-through |
| `/ping` | `XhController.ping` | Legacy health check alias |
| `404` | `XhController.notFound` | Fallback for unmatched routes |

The REST URL pattern uses HTTP method dispatch — the same URL maps to different actions based on
whether the request is `GET`, `POST`, `PUT`, or `DELETE`.

### HoistInterceptor

A Grails interceptor that matches all requests (`matchAll()`) and enforces role-based access control
before any controller action executes.

The interceptor's `before()` method:

1. **Checks `@Stateless`** — Throws `NotAuthenticatedException` (401) if the controller Grails
   routed to needs the other kind of authentication than the one `HoistFilter` resolved.
2. **Skips WebSocket handshakes and actuator endpoints** — WebSocket requests are identified by
   both the `upgrade: websocket` header and the configured WebSocket URI path. Neither is skipped
   if the request is mapped to a controller. These have their own security.
3. **Resolves the controller action** — Looks up the `Method` object for the requested action. If
   the method doesn't exist, throws `NotFoundException` (404).
4. **Evaluates access annotations** — Checks the method first, then the class, for one of the
   access annotations. The first annotation found is used:
   - `@AccessAll` — Any authenticated user can access.
   - `@AccessRequiresRole("ROLE")` — User must have the specified role. Takes a single `String`.
   - `@AccessRequiresAnyRole(["R1", "R2"])` — User must have at least one. Takes a `String[]`.
   - `@AccessRequiresAllRoles(["R1", "R2"])` — User must have all. Takes a `String[]`.
   - `@Access(["R1", "R2"])` — Deprecated; equivalent to `@AccessRequiresAllRoles`. Takes a `String[]`.
5. **Throws `NotAuthorizedException` (403)** — If the user lacks the required role(s).

**Every controller endpoint must have an access annotation** — either on the method or the class.
If none is found, the interceptor's behavior defaults to blocking the request (no annotation found
means no access check passed).

See [`authorization.md`](./authorization.md) for details on annotations and role management.

## Exception Handling in the Pipeline

Three places catch exceptions and route them to `ExceptionHandler`, according to where the
exception was thrown:

1. **`HoistFilter`** — Anything thrown outside Spring MVC dispatch: instance readiness
   (`ensureRunning()`), authentication, and Grails internals.
2. **`HoistExceptionResolver`** — Anything thrown within dispatch, whether an `Exception` or a JVM
   `Error`. Access-check failures from `HoistInterceptor.before()` (`NotFoundException`,
   `NotAuthorizedException`) and exceptions from controller actions both land here.
   `BaseController.handleException()` rethrows by default so the resolver sees action exceptions.
3. **`BaseController.runAsync()`** — Anything thrown on an asynchronous action's worker thread,
   which runs outside the dispatch the resolver observes.

One stage is deliberately different. `BaseAuthenticationService.allowRequest()` wraps the
authentication flow in its own try/catch. If authentication throws, the exception is logged but a
**deliberately opaque** HTTP status is returned — no JSON error body is rendered to the unverified
client, so nothing leaks before the user's identity is confirmed.

All three delegate to `Utils.handleException()`, which:
- Records the exception on the request's trace span, if tracing is enabled
- Determines the appropriate HTTP status code (e.g., 401, 403, 404, 500)
- Renders a JSON error response with `{ name, message, cause, isRoutine }` structure (falsy values
  — null, false, empty strings — are filtered out, so e.g. `isRoutine` only appears when `true`)
- Logs the error (respecting `RoutineException` — expected errors log at DEBUG, not ERROR)

## Common Pitfalls

### Missing access annotations

If a controller action lacks an `@AccessRequiresRole` (or similar) annotation and the controller
class also lacks one, the request will be blocked. Always annotate either the action method or the
controller class.

```groovy
// ✅ Do: Annotate the class for a default, override on specific methods
@AccessRequiresRole('APP_USER')
class MyController extends BaseController {

    @AccessRequiresRole('APP_ADMIN')
    def adminAction() { /* restricted */ }

    def regularAction() { /* inherits APP_USER from class */ }
}

// ❌ Don't: Leave endpoints without annotations
class MyController extends BaseController {
    def someAction() { /* no annotation — will be blocked */ }
}
```

### Assuming requests reach the controller

Requests can be rejected at any stage before reaching the controller. If debugging a request that
never hits your controller code, check:

1. Is the instance running? (`ensureRunning()` rejection)
2. Is the user authenticated? (`allowRequest()` returning `false`)
3. Is the URL mapping correct? (wrong URL pattern → 404 from `UrlMappings`)
4. Does the user have the right role? (`HoistInterceptor` → 403)

### WebSocket and actuator bypass

The `HoistInterceptor` explicitly skips WebSocket upgrade requests (matched by both the
`upgrade: websocket` header and the configured WebSocket URI path) and `/actuator/` endpoints.
A request that is mapped to a controller is never skipped, so its role check always runs.
WebSocket security is handled separately by the WebSocket framework. Actuator endpoints should be
secured at the deployment/infrastructure level.
