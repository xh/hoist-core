# Hoist Core v46 Upgrade Notes

> **From:** v45.x → v46.0.0 | **Released:** 2026-12-21 | **Difficulty:** 🟢 LOW

## Overview

Hoist Core v46 moves to Grails 8.1.1, which brings Spring Boot 4.1.3, Groovy 5.1.4 and Jackson 3.2.
It also tightens request authentication: the auth whitelist now matches paths exactly. There are no
removed or renamed APIs, and no database schema changes.

The most significant app-level impacts are:

- **Grails 8.1.1 required** - Apps must set `grailsVersion=8.1.1` and refresh their lockfiles. An
  app that stays on Grails 8.0 fails at startup.
- **Exact-match auth whitelist** - Each custom entry in `BaseAuthenticationService.whitelistURIs`
  must be the full path below the context path. An entry that is only the end of a path no longer
  matches, so its endpoint requires authentication.
- **Grails 8.1 behavior changes** - GORM sorts on an association now keep rows where the
  association is null. Environment variables now take precedence over config files in
  `config.getProperty`. Review both.
- **`xhDbConnectionMonitor` opens a new database connection** - Each run now also logs in to the
  database outside the connection pool. Review this against your database's lockout and
  connection-limit policies.

v46 also includes these changes, which need no app change:

- `HoistInterceptor` now runs its role check for every request that maps to a controller. Before,
  it skipped any request that looked like a WebSocket handshake or an actuator call.
- `/xhWebSocket` connections that pass a send limit now close, so the client can reconnect. Before,
  they could stay open and receive nothing.
- Grid export can render several grids into one Excel workbook. See
  [hoist-react pairing](#7-optional-multi-sheet-grid-export-with-hoist-react-v93) below.

## Prerequisites

Before starting, ensure:

- [ ] **The app is on hoist-core v45.x** - see the [v45 upgrade notes](./v45-upgrade-notes.md).
- [ ] **Access to the app's deployment environment variables** - needed to review step 5.

## Upgrade Steps

### 1. Bump `hoistCoreVersion` and `grailsVersion`

hoist-core v46 is compiled against GORM 8.1. On Grails 8.0, the app fails at startup with a
`NoSuchMethodError` on `GormRegistry.findCurrentTenantTransactionManager()`.

**File:** `gradle.properties`

Before:
```properties
grailsVersion=8.0.0
hoistCoreVersion=45.1.0
```

After:
```properties
grailsVersion=8.1.1
hoistCoreVersion=46.0.0
```

If the app pins `jacksonVersion` or another library that the Grails BOM manages, check that the pin
is still newer than the BOM's version. If it is not, remove it. The Grails 8.1.1 BOM manages
Jackson 3.2.4, so hoist-core dropped its own `jacksonVersion=3.1.7` pin.

```bash
grep -n "Version=" gradle.properties
```

If the app locks its dependencies, refresh the lockfiles:

```bash
./gradlew resolveAndLockAll --write-locks
```

Check that the lockfiles now show `org.apache.grails:grails-core:8.1.1` and
`io.xh:hoist-core:46.0.0`:

```bash
grep -n "org.apache.grails:grails-core:\|io.xh:hoist-core:" gradle.lockfile
```

### 2. Use full paths in `whitelistURIs`

`BaseAuthenticationService.isWhitelist()` used to accept a request if its URI *ended with* a
whitelist entry. It now removes the context path from the request URI and requires an exact match
with an entry. This closes a hole where an unintended URI could end with a whitelisted suffix.

**Find affected files:**
```bash
grep -rn "whitelistURIs\|isWhitelist" grails-app/ src/
```

For each entry that the app adds, use the full path that the client requests, below the context
path. Do not include the context path itself.

**File:** `grails-app/services/{your/package}/security/AuthenticationService.groovy`

Before:
```groovy
AuthenticationService() {
    super()
    whitelistURIs.push('/webhookTrigger')
}
```

After:
```groovy
AuthenticationService() {
    super()
    whitelistURIs.push('/gitHub/webhookTrigger')
}
```

Toolbox already uses a full path (`/gitHub/webhookTrigger`), so it needed no change.

Notes:

- The match ignores the query string, but not a trailing slash. `/gitHub/webhookTrigger/` does not
  match `/gitHub/webhookTrigger`.
- An entry can no longer cover several endpoints, e.g. `/trigger` for both `/a/trigger` and
  `/b/trigger`. Add one entry for each path. For pattern-based rules, override `isWhitelist()`.
- An app that overrides `isWhitelist()` keeps its own logic. Check that the override does not call
  `super.isWhitelist()` in a way that relied on suffix matching.
- Hoist's own entries (`/ping`, `/xh/login`, `/xh/logout`, `/xh/ping`, `/xh/version`,
  `/xh/authConfig`) are already full paths.

**Verify:** With no session, request each whitelisted endpoint. It must not get an auth challenge
or a 401. The Admin Console shows the active list in the `whitelistURIs` stat of
`AuthenticationService`, under **Servers & Data > Instances > Services**.

### 3. Review GORM sorts on an association

Grails 8.1 turns on `grails.gorm.leftJoinAssociationSort` by default. A query that sorts on a
property of an association, such as `sort: 'author.name'`, now uses a left join. Rows where the
association is null are now in the results. Before, the inner join dropped them.

**Find affected code:**
```bash
grep -rnE "sort[:(]? *['\"][a-zA-Z]+\.[a-zA-Z]+|order\(['\"][a-zA-Z]+\.[a-zA-Z]+" grails-app/ src/
```

For each match, decide if the query must still exclude rows with no association. If it must, add
an explicit `isNotNull` criterion on the association, for example:

```groovy
Book.createCriteria().list {
    isNotNull('author')
    author { order('name') }
}
```

To keep the Grails 8.0 behavior for the whole app, turn the setting off:

**File:** `grails-app/conf/application.groovy`

```groovy
grails.gorm.leftJoinAssociationSort = false
```

Toolbox has no sorts on an association, so this change has no effect there.

### 4. Review JSON input that Jackson 3.2 parses

Grails 8.1.1 manages Jackson 3.2.4. Hoist's `JSONParser` and `JSONSerializer` use it. Jackson 3.2
checks input more strictly than 3.1 and can reject JSON that 3.1 accepted, such as malformed or
non-standard input from an external system. Jackson 3.2 is also not a long-term support release.

There is no code to change. Test the app's endpoints and integrations that parse JSON from outside
sources: `parseRequestJSON()` callers, `JSONClient` calls to third-party APIs, and stored JSON
configs or blobs.

### 5. Review environment variables in deployment

In Grails 8.1, `config.getProperty()` gives environment variables precedence over
`application.groovy` and `application.yml`. Spring's relaxed binding maps an environment variable
to a config key, e.g. `GRAILS_SERVERURL` to `grails.serverURL`. An environment variable that the
app used to ignore can now change its config.

In each deployment environment (Docker, Kubernetes, CI), list the variables that look like config
keys:

```bash
env | grep -E "^(GRAILS|SPRING|SERVER|HIBERNATE|DATASOURCE|MANAGEMENT|LOGGING)_"
```

Remove any variable that does not set the value you want. Hoist instance config variables
(`APP_{APPCODE}_{KEY}`) are not config keys and are not affected.

### 6. Review the new `xhDbConnectionMonitor` connection test

`xhDbConnectionMonitor` still times a trivial query through the connection pool. It now also opens
a new connection outside the pool, with the pool's own driver, URL and credentials, and closes it
at once. The monitor fails as soon as the database rejects a new login, e.g. after a password
change. The pool can hide that problem for hours. The metric still times the pooled query only, so
existing thresholds keep their meaning.

The test is on by default. Before you deploy, check these points with your DBA:

- **Failed logins and lockout.** Each instance logs in once per monitor run. After the database
  rejects a login, each instance waits `testNewConnectionRetryMins` (default 60) before it tries
  again. A database that locks an account after a small number of failed logins (e.g. Oracle's
  `FAILED_LOGIN_ATTEMPTS`) can still lock the app's account in a large cluster. A lock also blocks
  other apps that share the account.
- **Connection limit.** The new connection needs one free slot under the database user's connection
  limit. If the pool can use every slot, the monitor fails when the pool is full.
- **Connect timeout.** Set a connect timeout in the pool `dbProperties`, so a new connection cannot
  hang if the database does not answer.

To change the test, edit the monitor's **Params** in the Admin Console, on the
**Monitors** tab, for `xhDbConnectionMonitor`. Raise the wait between retries:

```json
{"testNewConnectionRetryMins": 240}
```

Or turn the test off:

```json
{"testNewConnection": false}
```

Keep any existing params, such as `tableName`, in the same JSON object. To retry at once after a
DBA unlocks the account, clear caches on `MonitorDefinitionService` in the Admin Console, under
**Servers & Data > Instances > Services**.

The monitor skips the test, and reports why in its message, if the primary DataSource is not a
driver-based Tomcat JDBC pool. See [Monitoring](../monitoring.md) for details.

### 7. Optional: multi-sheet grid export with hoist-react v93

hoist-core v46 adds multi-sheet Excel workbooks to grid export. The `xh/export` endpoint accepts a
`sheets` list and renders one sheet per grid. hoist-react v93 calls it from
`GridExportService.exportWorkbookAsync()`.

- To use `exportWorkbookAsync()`, the app needs `@xh/hoist` v93 or later **and** hoist-core v46 or
  later. Its changelog entry names hoist-core 45.2, but this feature first ships in hoist-core
  46.0.0. See the
  [hoist-react v93 upgrade notes](https://github.com/xh/hoist-react/blob/develop/docs/upgrade-notes/v93-upgrade-notes.md).
- hoist-core v46 does not require hoist-react v93. Single-grid exports from earlier hoist-react
  versions work as before.
- Server-side code, such as a job that emails a report, can call
  `GridExportImplService.renderWorkbook()` to get the bytes of a workbook. Its Groovydoc documents
  the sheet payload.

## Verification Checklist

After completing all steps:

- [ ] `./gradlew compileGroovy` succeeds
- [ ] `./gradlew test` passes
- [ ] The lockfiles show Grails 8.1.1 and hoist-core 46.0.0
- [ ] The application starts without errors, and `/ping` returns 200
- [ ] The Admin Console loads and works
- [ ] Authentication works (login and logout)
- [ ] Each custom whitelisted endpoint works with no session
- [ ] Screens and reports that sort on an association show the expected rows
- [ ] Client WebSocket connections show in the Admin Console, on the **Clients** tab
- [ ] `xhDbConnectionMonitor` reports OK in the Admin Console
- [ ] No suffix-style whitelist entries remain: `grep -rn "whitelistURIs" grails-app/ src/`

## Reference

- [Grails 8.1 upgrade guide](https://grails.apache.org/docs/8.1.0/guide/upgrading.html)
- [Grails 8.1.1 release notes](https://github.com/apache/grails-core/releases/tag/v8.1.1)
- [hoist-react v93 upgrade notes](https://github.com/xh/hoist-react/blob/develop/docs/upgrade-notes/v93-upgrade-notes.md)
- [Authentication](../authentication.md) - `whitelistURIs` and `isWhitelist()`
- [Monitoring](../monitoring.md) - `xhDbConnectionMonitor`
- [Toolbox on GitHub](https://github.com/xh/toolbox) - canonical example of a Hoist app
