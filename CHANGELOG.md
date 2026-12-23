# Changelog

<!--
  New entries go in a fragment in changelog.d/, not in this file. A release assembles them here.
  Entry conventions: docs/changelog-format.md - read it before adding or editing entries.

  The three rules that account for most review feedback:

  1. Every bullet needs an explicit grammatical subject. No "Provides support for ..." or "Misc.
     improvements to ...".
  2. Open with a past-tense verb (Added / Fixed / Removed / Renamed) when reporting an action on the
     codebase, or with the symbol itself (`Foo.bar` now ...) when a living API changed behavior.
  3. Plain ASCII punctuation only. Use " - " for in-sentence breaks, never an em dash.
-->

## 47.0-SNAPSHOT - unreleased

## 46.0.0 - 2026-12-21

### 💥 Breaking Changes

* Update any custom entry in `BaseAuthenticationService.whitelistURIs` to a full path below the
  context path, such as `/webhooks/trigger`. Hoist now requires an exact match, so an entry that is
  only the end of a path has no effect.
* Update `grailsVersion` to `8.1.1`. See the
  [Grails 8.1 upgrade guide](https://grails.apache.org/docs/8.1.0/guide/upgrading.html).
* Review GORM sorts on an association (e.g. `sort: 'author.name'`). Grails 8.1 now includes rows
  where the association is null.

### 🎁 New Features

* `xhDbConnectionMonitor` now also opens a new database connection outside the connection pool. The
  monitor now fails as soon as the database rejects new logins, e.g. after a password change.
  Before, the pool could hide the problem for hours. Set the new `testNewConnection` param to
  `false` to skip this step.
* Added multi-sheet Excel workbooks to grid export. `xh/export` accepts a `sheets` list in place of
  top-level `meta` and `rows`, and renders one sheet per grid. Sheets get Excel-safe unique names,
  unique table names, and an optional `tabColor`. If the sheets' combined cell count exceeds
  `streamingCellThreshold`, every sheet is streamed. Single-grid exports are unchanged.
* Added `GridExportImplService.renderWorkbook()`, which returns a workbook's bytes for server-side
  callers such as a job that emails a report. Its Groovydoc documents the sheet payload.

### 🐞 Bug Fixes

* Fixed `/xhWebSocket` connections that stayed open but received nothing after passing a send limit.
* Fixed a thread losing its current user when it closes another user's WebSocket channel.
* Fixed security issues in request authentication and authorization.

### 📚 Libraries

* Grails `8.0.0 → 8.1.1`, incl. Spring Boot `4.1.1 → 4.1.3` and Groovy `5.1.3 → 5.1.4`
* Jackson `3.1.7 → 3.2.4`

## 45.1.0 - 2026-12-08

### 🎁 New Features

* Added a `redactUrls` option to `JSONClient`, only for APIs whose URLs must carry sensitive
  information such as a token or key. When set, exception messages and the `url.full` trace tag
  show the URL without its query string, user info or fragment, via the new
  `HttpUtils.redactUrl()`, and exceptions carry no cause.

### 🐞 Bug Fixes

* Fixed spurious `HzAdminStats` warnings and missing Hibernate stats for cache regions on secondary
  datasources.
* Silenced ERROR logging from mina-core 2.2.10+ for socket resets, which logged a benign `Connection
  reset` message on most uncached `LdapService` queries.

## 45.0.1 - 2026-11-30

### 🎁 New Features

* `telemetryPrefix` is no longer added to a name that already starts with it.

### 🐞 Bug Fixes

* Fixed a replicated `CachedValue` dropping a value replayed from an instance that had since left
the cluster.

### ⚙️ Technical

* Moved changelog entries to fragments. Each pull request adds its entries to a file in
  `changelog.d/`, and a release assembles them into `CHANGELOG.md` with `bin/changelog release`. See
  `docs/changelog-format.md`.

### 🤖 AI Docs + Tooling

* Added [`dependency-locking.md`](docs/dependency-locking.md), a guide to Gradle dependency locking
  for apps. It covers setup and the changes that need new lockfiles, including the ones that build
  clean on stale locks.

## 45.0.0 - 2026-11-20

### 💥 Breaking Changes (upgrade difficulty: 🟢 LOW)

See [`docs/upgrade-notes/v45-upgrade-notes.md`](docs/upgrade-notes/v45-upgrade-notes.md) for
detailed, step-by-step upgrade instructions with before and after code examples.

* Requires `hoist-react >= 91`, which supplies the Hoist Docs MCP server. Upgrade hoist-react first.
* Remove the `installHoistCoreTools` snippet from `build.gradle`, and the `hoist-core` entry from
  `.mcp.json`. The task fails on this release, since its artifact is no longer published.

### 🐞 Bug Fixes

* Fixed `DefaultRoleService` to grant the local development `bootstrapAdminUser` all roles that
  inherit from its admin roles, such as `HOIST_IMPERSONATOR`.

### 🤖 AI Docs + Tooling

* Moved MCP docs and symbol tooling to [Hoist Docs](https://github.com/xh/hoist-docs)
  (`@xh/hoist-docs`), one MCP server for hoist-core and hoist-react. Apps add it as a `client-app`
  dev dependency; the agent launches it over stdio, and it answers for the app's
  `hoistCoreVersion` from the index that version publishes to Maven (below). The same package also
  runs over HTTP behind an MCP gateway. Tools keep their output; their names drop the `hoist-core-`
  prefix - pass `library: "core"` to the `hoist-*` tools.
* Hoist Docs is built on the MCP TypeScript SDK v2 (`@modelcontextprotocol/server`), which
  implements the 2026-07-28 MCP spec - stateless serving and `server/discover` - while still
  serving clients on the 2025 `initialize` handshake. It replaces this repo's server on the MCP
  Java SDK, with no JVM or jar download needed to run it.
* Removed the stdio MCP server, the `hoist-core-docs` and `hoist-core-symbols` CLIs, `bootstrap.sh`,
  and the `io.xh:hoist-core-mcp` artifact, which is no longer published.
* Each build now publishes its Hoist Docs index beside the jar, as the `docs-index` artifact
  (`hoist-core-<version>-docs-index.json.gz`), built by `io.xh:hoist-docs-builder`. Hoist Docs
  fetches it for an app's exact `hoistCoreVersion`, snapshots included.

### 📚 Libraries

* OpenTelemetry `1.67.0 → 1.68.0`
* MSAL4J `1.26.0 → 1.26.1`

## 44.1.0 - 2026-11-13

### 🐞 Bug Fixes

* Fixed the Admin Console role list, which failed to load if a role had a member role that did not
  exist.

### ⚙️ Technical

* Raised the default Hibernate second-level cache size from 5000 to 10000 entries.
* Improved exception handling to route previously missed throwables (e.g. a failed `assert` in a controller action) to the common `ExceptionHandler`, and consolidated the request-path handling for consistent unwrapping of wrapped causes and logging tied to the correct controller and action.
* Disabled second-level caching on `TrackLog`, `JsonBlob`, `Monitor`, and `LogLevel`, which are only ever read via queries, and on the `Preference.userPreferences` collection, which is never navigated.
* Added Hibernate's own hit, miss, and put counts to the Hibernate Cache rows in the Admin Console cluster objects view.
* Fixed the default Hibernate config to enable statistics under the correct property key.
* Improved the performance of the Admin Console role list for apps with many roles and members.
* Removed unneeded transitive dependencies from the runtime classpath (`poi-ooxml-lite`, OkHttp, Kotlin).

## 44.0.0 - 2026-10-29

### 💥 Breaking Changes (upgrade difficulty: 🟢 LOW)

See [`docs/upgrade-notes/v44-upgrade-notes.md`](docs/upgrade-notes/v44-upgrade-notes.md) for
detailed, step-by-step upgrade instructions with before and after code examples.

* Removed the obsolete `jasypt` dependency. Apps that import its `BasicPasswordEncryptor` must
  switch to the new `HoistPasswordEncryptor`, a drop-in replacement.
* Removed the unused `grails-quartz` plugin dependency. Apps that use the Quartz plugin directly
  must now declare `org.apache.grails:grails-quartz` themselves.
* Replaced the Apache Directory `api-all` bundle with its client-only artifacts, dropping the
  unused DSMLv2 engine and its `dom4j` and `xpp3` XML parsers.

### 🎁 New Features

* Added `ConnectionPoolMonitoringService.purgeConnections()` and a matching `HOIST_ADMIN` endpoint
  to close all pooled JDBC connections on one instance or across the cluster, without a restart.
  Idle connections close immediately and in-use connections close on return.
* Added `TestTraceService` and `TestMetricsService` to `hoist-core-test`. `HoistUnitTest` now
  registers them as `traceService` and `metricsService`, so specs of code that calls `span()` or
  `observe()` no longer need a stub.

### 🐞 Bug Fixes

* Fixed `BaseService.createTimer()` failing to call `onTimer()` when no `runFn` is given.
* Fixed `BaseService.subscribe()` throwing an NPE under Grails 8.
* Fixed `ClusterTask` failing with an `IllegalStateException` and logging an ERROR on the calling
  instance when sent to an instance still starting up. Such instances now return a routine
  `InstanceNotAvailableException` result.
* Hardened `ViewService` against concurrent updates to a user's ViewManager state, which could
  previously be silently lost when overlapping.
* Fixed directory group roles not applying to users whose LDAP or Entra ID username attribute has
  leading or trailing whitespace. Hoist now trims these values, and all `LdapObject` attribute
  values, when it reads them from the directory.

### ⚙️ Technical

* Enabled Gradle dependency locking. Builds now fail if resolution strays from the committed
  lockfiles - run `./gradlew resolveAndLockAll --write-locks` after changing a dependency.
  This covers hoist-core's own build only. To lock an application's build, see
  [Dependency locking in applications](docs/build-and-publish.md#dependency-locking-in-applications).
* Removed redundant direct declarations of `spring-boot-autoconfigure`,
  `spring-boot-starter-validation`, `commons-io`, `opentelemetry-exporter-common` and
  `opentelemetry-context`. All remain on the classpath transitively.

### 🤖 AI Docs + Tooling

* Updated the `hoist-core-mcp` server to Groovy `5.1`, the version of the source that it parses,
  and to MCP SDK `1.1.5`. Removed its unused Jackson 2 dependency. Its Jackson 3 version now comes
  from the same `jacksonVersion` property as the plugin.
* Renamed the IntelliJ MCP server in `.mcp.json` from `jetbrains` to `idea` to match hoist-react.
  `CLAUDE.md` now describes how to enable it.

### 📚 Libraries

* Dev-time embedded Tomcat `11.0.24 → 11.0.27` (security fixes)
* OpenTelemetry `1.65.0 → 1.67.0`, instrumentation `2.31.1 → 2.33.0`
* Kryo `5.6.2 → 5.7.1`
* Apache Directory API `2.1.7 → 2.1.9` (security fixes)
* OWASP Encoder `1.4.0 → 1.6.0`

## 43.0.1 - 2026-10-15

### 💥 Breaking Changes (upgrade difficulty: 🎉 TRIVIAL)

* Removed the unused `json-patch` dependency. Apps that use it must declare it directly.
* Hoist Core now supplies its Hazelcast and OpenTelemetry versions. Remove `hazelcast.version` and
  `opentelemetry.version` from app `gradle.properties` - a stale value overrides hoist-core's.

### 🐞 Bug Fixes

* Fixed Spring Boot metrics auto-configuration excludes to use Spring Boot 4 class names.

### 📚 Libraries

* Jackson `3.1.6 → 3.1.7` (security fixes)

## 43.0.0 - 2026-10-13

### 💥 Breaking Changes (upgrade difficulty: 🟠 MEDIUM - Grails 8 / Groovy 5 / Java 21 upgrade)

See [`docs/upgrade-notes/v43-upgrade-notes.md`](docs/upgrade-notes/v43-upgrade-notes.md) for
detailed, step-by-step upgrade instructions with before and after code examples, and the
[Grails 8 upgrade guide](https://grails.apache.org/docs/8.0.0/guide/upgrading.html) for general
Grails 7 to 8 changes.

* Hoist Core now requires Java 21, up from Java 17.
* Grails 8 requires Tomcat 11. Apps deployed with `xhio/xh-tomcat` must move to a `tc11` image.
* Grails 8 requires the Gradle 9 wrapper.
* Groovy 5 tightens closure and config resolution. This can break dynamic config and GORM DSL
  blocks - for example, a `dataSource` pool `properties` block, or a bare reference to a domain
  class's own constant inside `constraints`. These failures appear at startup, not at compile
  time.
* `grails-mail` and `grails-quartz` moved into grails-core. Hoist Core declares both, so apps can
  remove their own declarations, or update the coordinates and remove the explicit versions.
* Groovy 5 no longer resolves `HoistUser.validateUsername()` through the trait name, or unqualified
  within a domain class's `constraints`. Call it via the implementing class instead - for example
  `User.validateUsername(username)`. The old forms fail at runtime, not at compile time.
* Hoist Core now uses Jackson 3 for `JSONSerializer` and `JSONParser`. JSON output and parsing are
  unchanged. Apps with custom Jackson serializers or modules may require small API changes - see
  Hoist's own serializers (e.g. [`LocalDateSerializer`](src/main/groovy/io/xh/hoist/json/serializer/LocalDateSerializer.java))
  or the [Jackson 3 migration guide](https://github.com/FasterXML/jackson/blob/main/jackson3/MIGRATING_TO_JACKSON_3.md).
  `JSONParser` and `JSONSerializer` also no longer throw checked exceptions.
* Grails 8 no longer supports `grails.controllers.upload` and fails at startup if it is set.
  Hoist now sets its 20MB upload limits via `spring.servlet.multipart.maxFileSize` and
  `maxRequestSize`. Apps that override these limits in `application.groovy` must move them to the
  `spring.servlet.multipart` keys.
* Apps with the hoist-core MCP install snippet in `build.gradle` must update it to the current
  version (`hoist-core-install/v2`), as the previous version fails under Grails 8.

### 🎁 New Features

* `TrackService` now logs nested `data` values when `logData` is enabled. Nested maps are flattened
  to dotted keys (e.g. `timings.authenticating=1250`) and lists are logged as JSON strings.
  Previously these values were dropped. A `logData` list can name a top-level key to log all of its
  nested values, or a dotted key to log a single value. Maps nested more than five levels deep are
  logged as JSON strings.
* `TrackService` log lines now include `browser` and `device` for entries made within a request.
* Added `io.xh:hoist-core-test`, a new published artifact for unit testing Hoist apps with Spock.
  Its `HoistUnitTest` trait combines with the standard Grails testing traits (`ServiceUnitTest`,
  `ControllerUnitTest`) to register test versions of the Hoist framework services. Services and
  controllers that log, create caches or timers, read soft config, or check the current user can
  then be unit tested. It also provides `TestConfigService`, `TestUser`, `HoistJson` and
  `HoistAssertions`. See `docs/testing.md`.

### 🐞 Bug Fixes

* Fixed the `logData` option on `TrackService.track()` and client track calls being ignored. Only
  the `xhActivityTrackingConfig.logData` default was applied.
* `TrackService` no longer logs `data` payloads larger than `xhActivityTrackingConfig.maxDataLength`.
  Previously these payloads were dropped from the database but written to the log in full.
* `TrackService` no longer lets `data` keys overwrite core log fields such as user and category.
* `FieldFilter` negated operators (`!=`, `not like`, `not begins`, `not ends`) now pass blank
  values as Hibernate criteria, as they do in memory and in hoist-react. SQL's null handling
  dropped them before. The text operators also excluded blanks in memory, unlike `!=` and
  `excludes`.
* `FieldFilter` text operators (`like`, `begins`, `ends` and their negations) now match values
  literally in memory, as SQL `ilike` does. Before, values were used as regular expressions, so
  `.` matched any character and a value such as `(` threw. These operators also no longer fail on
  non-String record values.
* `Filter` classes now implement `equals(Object)` and `hashCode()`. Before, only `equals(Filter)`
  was defined, so equal filters were distinct in sets and map keys.
* `StringUtils.elide()` no longer elides a string whose length equals `len`.
* `Utils.asSanitizedJSON()` now redacts sensitive keys in maps nested within lists.
* `TypedConfigMap` now rejects a fractional number for an integral field. Before, the value was
  silently truncated, e.g. `2.7` became `2`.
* `LogSupport` logging methods no longer throw when called with no messages, e.g. `logInfo()`.
* `ExceptionHandler.getHttpStatus()` now returns 500 for an `HttpException` with a null status code,
  rather than throwing.
* `DefaultRoleUpdateService.bulkCategoryUpdate()` now returns the updated roles in the order given,
  rather than reversed.

### ⚙️ Technical

* Added a Spock unit test suite to hoist-core, with JaCoCo coverage reports. CI runs the tests on
  JDK 25 and reports results and coverage in the job summary.
* Renamed the framework message bundle to `grails-app/i18n/hoist-core.properties`. The previous
  name let an application's own `messages.properties` shadow it.
* Hoist Core sets `grails.gorm.default.nullable = false`, so domain properties stay required unless
  declared nullable, as in Grails 7.
* Grails `task {}` promises now run on an unbounded thread pool, as in Grails 7. Grails 8 defaults
  to Spring's `applicationTaskExecutor`, which is capped at 8 threads and deadlocks nested blocking
  tasks such as `BaseService.parallelInit()`.

### 📚 Libraries

* Grails `7.2 → 8.0`
* Groovy `4.0 → 5.1`
* Spring Boot `3.5 → 4.1`
* Spring Framework `6.2 → 7.0`
* Tomcat `10.1 → 11.0`
* Gradle `8.14 → 9.8`
* Jackson `2.21 → 3.1` (Jackson 2.22 remains on the classpath for third-party libraries)
* msal4j `1.25.1 → 1.26.0`
* owasp-encoder `1.3.1 → 1.4.0`
* opentelemetry `1.62.0 → 1.65.0`
* opentelemetry-jdbc `2.27.0 → 2.31.1`
* opentelemetry-proto `1.10.0 → 1.11.0`
* mina-core `2.2.8 → 2.2.9`

## 42.1.0 - 2026-10-01

### 🐞 Bug Fixes

* `TrackService` now drops any `elapsed` time over the new `xhActivityTrackingConfig.maxElapsedMins`
  limit (default 2, overridable per category via `maxElapsedMinsByCategory`). These times come from
  sleeping laptops or hidden browser tabs, and they skew activity stats and the `xh.client.load.*`
  metrics.

## 42.0.0 - 2026-09-29

### 💥 Breaking Changes (upgrade difficulty: 🟢 LOW - review global view write roles; most apps require no changes)

See [`docs/upgrade-notes/v42-upgrade-notes.md`](docs/upgrade-notes/v42-upgrade-notes.md) for
detailed, step-by-step upgrade instructions with before and after code examples.

* `JsonBlobService` now limits write access (update, archive, group rename) to a blob's `owner`.
  Previously `acl: '*'` granted every user write access to shared and global blobs, including
  ViewManager global views.
  * Global (null-owner) blobs require a role in the new `xhJsonBlobConfig.globalWriteRoles` config,
    keyed by blob `type` with `*` as fallback. Default: `{"*": ["HOIST_ADMIN"]}`. Mirror any custom
    `manageGlobal` role from the client here, or include the role `*` to restore prior behavior.
    Apps where only `HOIST_ADMIN` users manage global views need no changes.
  * `xhView/allData` now returns `manageGlobal`, so hoist-react v88+ derives `manageGlobal` from
    this config and apps need not specify the role on the client.
  * `update` no longer changes a blob's `type`, which is now fixed at creation.
* Removed `DefaultRoleService.doLoadUsersForDirectoryGroups`. Apps that resolve directory groups
  from a custom source now override `getDirectoryService` to return their own `DirectoryService`
  implementation. Apps that do not override the removed method require no changes.

### 🎁 New Features

* Added certificate-based authentication to `EntraIdService` as an alternative to a client
  secret, via the new `xhEntraClientPfx` (base64-encoded PKCS#12 bundle holding the
  certificate, its chain, and its private key) and `xhEntraClientPfxPassword` configs. When
  configured, the certificate takes precedence over `xhEntraClientSecret`.

### 🐞 Bug Fixes

* `EmailService` no longer expands blank address entries into bare `@domain` addresses (notably
  from a blank `xhEmailOverride`), matches `none` case-insensitively, and throws a clear error
  when no sender address resolves or an unqualified address has no `xhEmailDefaultDomain`.
* `DefaultRoleService.describeDirectoryGroups` and `searchDirectoryGroups` now resolve through the
  overridable `getDirectoryService`, so an app with a custom directory group source no longer sees
  "No enabled directory service in this application" reported for every group by the
  `roleAdmin/directoryGroupsInfo` endpoint, or an empty group search in the Admin Console.

### ⚙️ Technical

* `EmailService.sendEmail` now declares its arguments as named parameters. Existing calls need no
  changes.
    * ⚠️ An unrecognized argument name now throws an `AssertionError`, which `throwError: false`
      does not suppress.
* `ApplicationConfig.defaultConfig` now sets `server.compression.mimeTypes`, adding
  `application/x-ndjson` to Spring Boot's built-in list. The result is that `BaseController.renderNDJSON`
  responses are also compressed during development (as they already were when deployed behind xh-nginx).
* `ConfigService.ensureRequiredConfigsCreated` now seeds a `ConfigSpec` that has a `typedClass` but
  no `defaultValue` with an empty JSON object. Apps can omit `defaultValue` for typed configs. An
  explicit `defaultValue: [:]` continues to work.

## 41.0.0 - 2026-08-25

### 💥 Breaking Changes (upgrade difficulty: 🟢 LOW - most apps require no changes)

See [`docs/upgrade-notes/v41-upgrade-notes.md`](docs/upgrade-notes/v41-upgrade-notes.md) for
detailed, step-by-step upgrade instructions with before/after code examples.

* `DefaultRoleService.doLoadUsersForDirectoryGroups` now returns
  `Map<String, ErrorOr<Set<String>>>` rather than a `Map<String, Object>` holding either a `Set`
  of usernames or a `String` error per group. Apps that do not override or call this method
  require no changes. Apps that override it must wrap returned values with the new
  `ErrorOr.of(usernames)` / `ErrorOr.error(message)` factories, and any code that calls
  `loadUsersForDirectoryGroups` and checks results with `instanceof Set` must read the new
  `ErrorOr.success` / `value` / `error` properties instead.

### 🎁 New Features

* Added `EntraIdService` - a new service that queries a Microsoft Entra ID tenant for users,
  groups, and group memberships via the Microsoft Graph API. The service uses app-only (client
  credentials) auth and is an opt-in alternative to `LdapService` for applications whose corporate
  directory lives in Entra ID. Requires the new `xhEntraIdConfig`, `xhEntraTenantId`,
  `xhEntraClientId`, and `xhEntraClientSecret` configs, and an app registration with
  admin-consented `GroupMember.Read.All` and `User.Read.All` application permissions. The tenant
  and client IDs are standalone configs so that other subsystems can share them and deployments
  can override them per environment via instance configs.
* Added `DirectoryService` - a new interface that `LdapService` and `EntraIdService` both
  implement. It models the resolution of "directory groups" to their member users for
  `DefaultRoleService`, which now selects an enabled implementation to resolve directory-group
  role memberships. The optional `directoryGroupProvider` key in `xhRoleModuleConfig` makes the
  selection explicit when both services are enabled. Apps that use `LdapService` today do not
  need to change their configs or role data, but apps that override
  `doLoadUsersForDirectoryGroups` must make a small mechanical update - see Breaking Changes.
* `LdapService` gained support for a new `usernameAttribute` key in `xhLdapConfig` (default
  `samaccountname`) - the LDAP person attribute mapped to the Hoist username. It governs how
  directory group members resolve to usernames for role management and is now also matched by
  `lookupUser` and `authenticate`, which previously hardcoded `sAMAccountName`.
* Added `ErrorOr` - a small generic holder for the result of an operation that can either succeed
  with a value or fail with a String error description, used within batch results where per-entry
  failures are reported as data alongside successful entries. Serializes to JSON as the bare
  value or error String.
* `DefaultRoleService` gained `describeDirectoryGroups` and `searchDirectoryGroups`, with matching
  `roleAdmin/directoryGroupsInfo` and `roleAdmin/searchDirectoryGroups` endpoints. These let the
  Admin Console show a display name for each assigned directory group and search the directory by
  name - of particular value with Entra ID, where the stored group identifier is an opaque GUID.
* Added `AppConfig.NONE` - the placeholder value a bootstrapped but unset config holds, as
  validation requires a non-blank value. Previously a bare `'none'` string repeated across the
  framework. Apps can now declare `defaultValue: AppConfig.NONE` rather than retyping the literal.
* Added `ConfigService.getStringIfSet` and `getPwdIfSet` - both return null when a config holds that
  placeholder, so a caller can test for "not configured" with a single null check.

### 📚 Libraries

* msal4j `added @ 1.25.1`

## 40.5.0 - 2026-08-13

### 🎁 New Features

* `AppConfig.formatForJSON` now includes a `resolvedValue` and a `defaultValue` for each JSON config
  that has a typed class. The `defaultValue` holds the defaults that the code declares. These two
  fields support the hoist-react v87 config editor.
    * ⚠️ An app that bootstraps a typed config with `typedClass` now gets a WARN at startup unless
      it declares `defaultValue: [:]` in the `ConfigSpec`. Declare all defaults on the
      `TypedConfigMap` subclass.
* View groups are now paths that use a forward slash as the delimiter, e.g. `Reports/Sales/Monthly`.
  A path can have an unlimited number of levels. The hoist-react v87 `ViewManager` Manage dialog
  needs this release for its nested view groups and its bulk view edits. Earlier hoist-react clients
  continue to work without a change. This release adds these server-side APIs:
    * `ViewService.renameGroup` and the new `xhView/renameGroup` endpoint rename a group, or move it
      to a different parent. The change includes the full subtree and every view in it. The caller
      sets the scope: either global views, or views owned by the user performing the rename.
    * `JsonBlobService.renameGroup` writes a new `meta.group` value to all blobs of a given type in
      one owner namespace, in a single transaction. `ViewService` builds on this method.
    * `ViewService.bulkUpdateInfo` and the new `xhView/bulkUpdateInfo` endpoint apply the same
      metadata changes to more than one view in a single call.

### ⚙️ Technical

* `ExceptionHandler` now logs a Grails `ValidationException` at DEBUG, not at ERROR. This level
  agrees with the 400 status that the handler already sends to the client. A new `isRoutine()`
  method makes this check. Application code can also call `isRoutine()` on an exception that it
  catches before the response boundary.
* Hoist now bootstraps its own `xh` configs with `defaultValue: [:]`. The defaults for these configs
  are only on the related `TypedConfigMap` class.
    * ⚠️ In a new database, Hoist creates these config rows with the value `{}`. To read an `xh`
      config, use `configService.getObject(SomeConfig)` to get the typed defaults. A call to
      `configService.getMap('xhSomeConfig')` now returns an empty map. Existing databases do not
      change, because their rows already have values.

## 40.4.0 - 2026-08-03

### 🎁 New Features

* New `BaseController.renderNDJSON()` streams an `Iterable` or `Iterator` to the client as
  newline-delimited JSON (NDJSON) - suitable for very large datasets that should not be materialized
  in memory as a single JSON string. Pairs with `XH.fetchNdjson()` in hoist-react v87+.
* New `SpanRef.setErrorStatus()` marks a trace span as failed with an optional description, for
  failures that are neither an exception nor an HTTP response. Avoids the need to synthesize a
  throwable - and its fabricated stack trace - purely to flag a span.

### 🐞 Bug Fixes

* `JSONFormatCached` now holds its cached JSON in a `transient` field, so it is no longer serialized
  into Hazelcast structures (replicated `Cache`/`CachedValue`, `IMap`, Topics) or cross-instance
  call results. Apps caching `JSONFormatCached` subclasses in replicated structures were shipping -
  and holding in heap on every instance - a redundant copy of their own data. `getCachedJSON()` now
  also uses double-checked locking on a `volatile` field, so concurrent first-callers no longer each
  serialize the same object redundantly.

### ⚙️ Technical

* `ExceptionHandler` no longer attempts to render an error to an already-committed response,
  avoiding corrupted output and duplicate log entries when a streamed response fails mid-write.
* `ClientSpanData` now carries the `statusDescription` sent by client-relayed spans through to the
  exported span status, rather than discarding it. No behavioral change with current clients, which
  send an equivalent `exception` event.

## 40.3.0 - 2026-07-16

### 🎁 New Features

* Preference client config now includes a per-pref `isSet` flag, and a new `xh/unsetPrefs` endpoint
  clears a user's explicit value. Supports hoist-react v86.4.0, and remains backward compatible for
  earlier hoist-react clients.

## 40.2.0 - 2026-07-10

### ⚙️ Technical

* Disabled three unused Spring Boot auto-configurations (`HttpClientAutoConfiguration`,
  `RestClientAutoConfiguration`,
  `RestTemplateAutoConfiguration`) to avoid coupling to a specific Apache HttpClient version.
* Added `ClusterService.isHazelcastRunning` to report local Hazelcast member liveness, suitable for
  backing a Kubernetes liveness probe that can detect and restart a "zombie" instance whose
  Hazelcast member has died.

### 🐞 Bug Fixes

* Fixed `Cache.put()` passing the `Cache` instance itself (rather than the actual entry key) to
  `fireOnChange` on the non-cluster code path. This caused `CacheEntryChanged.key` to have the wrong
  type for `onChange` handlers on single-instance or `replicate: false` deployments. The cluster
  path via `CacheEntryListener` was already correct.
* Fixed `ClusterConfig.getMultiInstanceEnabled()` using identity comparison (`!==`) instead of value
  equality (`!=`) when checking the `multiInstanceEnabled` instance config against `'false'`. The
  identity check meant a config value of `"false"` was never reference-equal to the string literal,
  so multi-instance mode could never actually be disabled via instance config.

### 📚 Libraries

* Grails `7.1 → 7.2`
* Gradle `8.14.4 → 8.14.5`

## 40.1.0 - 2026-06-04

### ⚙️ Technical

* Reworked identity resolution onto an explicit per-thread `HoistIdentity` cache, installed at every
  framework thread-entry point (`HoistFilter`, `HoistWebSocketHandler`, async `task` workers via a
  new `HoistPromiseFactory`, and `ClusterTask`). Identity accessors (`identityService.username`/
  `authUsername`/etc.) no longer dereference the live servlet request or session on each call.
  Propagates identity into Grails `task {}` workers automatically, and makes
  `identityService` usable inside WebSocket message handlers.

## 40.0.3 - 2026-05-20

### 🐞 Bug Fixes

* Hardened `WebSocketService` channel-routing against malformed channel keys (e.g. presented by
  older clients that predate the current `{authUsername}|{instanceName}|{uuid}` format).
  `pushToChannel`, `pushToChannels`, and `hasChannel` now silently drop unparseable keys instead of
  throwing `ArrayIndexOutOfBoundsException` out of the private `instanceFromKey` helper.

## 40.0.2 - 2026-05-19

### 🐞 Bug Fixes

* Hardened request handling in `HoistFilter` so failures during trace-context restoration, span
  construction, or servlet error dispatches are all funneled through hoist's standard exception
  pipeline rather than escaping the filter unhandled. Resolves intermittent
  `IllegalStateException: The request object has been recycled` errors observed in production.

## 40.0.1 - 2026-05-14

### 💥 Breaking Changes (upgrade difficulty: 🟢 LOW - updates to new metrics APIs)

See [`docs/upgrade-notes/v40-upgrade-notes.md`](docs/upgrade-notes/v40-upgrade-notes.md) for
detailed, step-by-step upgrade instructions with before/after code examples.

* Removed `ObservedRun.timer(Timer)` and `ObservedRun.counter(Counter)` - the pre-built-instance
  variants. Use the by-name forms `timer(name: ...)` / `counter(name: ...)` and configure
  Timer-level options centrally via `MetricsService.configureTimer` / `registerTimer` (see below).
* `ObservedRun.span` / `BaseService.span` now use named args (e.g. `span(name: ..., tags: ...)`), or
  a bare name string (e.g. `span('processOrder')`).
* Renamed all Hoist built-in metrics from the `hoist.*` prefix to `xh.*` for brevity and consistency
  with framework span and telemetry tag names.
* Apps must add `opentelemetry.version=1.62.0` to their `gradle.properties`.

### 🎁 New Features

* Expanded `MetricsService` meter-registration API:
    * `configureTimer` / `registerTimer`, `configureCounter` / `registerCounter`, `registerGauge`,
      and `registerFunctionCounter`. The `configureXxx` variants record default tags and
      distribution config for a name; the `registerXxx` variants additionally register a concrete
      meter.
    * Each method accepts an optional `owner: BaseService` - used to namespace the metric name and
      tag it for attribution.
    * New `telemetryPrefix` property on `BaseService` - when set on a subclass, is auto-prepended
      (with a `.` separator) to meter and span names emitted through these methods (when passed as
      `owner`) and through `ObservedRun.span` / `.timer` / `.counter`.
* `ObservedRun.timer` and `.counter` now attach an `xh.outcome` tag with value `success` or
  `failure` based on whether the closure threw, making it trivial to slice timings and counts by
  success rate.
* Added new `/xh/recordMetrics` endpoint to support client-side metrics in `hoist-react >= 86.0`.

### 🐞 Bug Fixes

* Fixed regression in `LdapService.authenticate` introduced in v39.
* Fixed JDBC connection-pool metrics and admin connection-pool monitoring when `JdbcTraceService`
  is enabled.

### 📚 Libraries

* Grails `7.0.9 → 7.1.1`
* Hazelcast `5.6.0 → 5.7.0`
* commons-io `2.21.0 → 2.22.0`
* OpenTelemetry BOM `1.61.0 → 1.62.0`
* opentelemetry-jdbc `2.26.1-alpha → 2.27.0-alpha`

## 39.1.0 - 2026-05-12

### 🎁 New Features

* OTLP exports now include a `service.build.id` resource attribute alongside `service.version`.
* `RestController.update` now also accepts `PATCH` (in addition to `PUT`).
* `JSONClient` now exposes a single `timeoutMs` that bounds the total duration of every request,
  settable per-client (constructor) or per-call (optional method arg).

### 🐞 Bug Fixes

* User comments submitted via the exception dialog now merge onto the matching prior auto-logged
  client error instead of creating a duplicate row + duplicate email.
* Fixed `StandardMetricsService` JDBC pool metrics throwing NPE when JDBC tracing is enabled, and
  hardened `MetricsAdminService.listMetrics()` so a single throwing meter no longer breaks the Admin
  Console metrics view.

### 🤖 AI Docs + Tooling

* Improved fidelity and ergonomics of `hoist-core-symbols` / `hoist-core-docs` (CLI + MCP):
  cleaner Groovydoc rendering, constructors and nested classes indexed, FQN inputs accepted,
  `get-symbol` falls back to indexed members, `docs read` resolves bare filenames, MCP-aligned CLI
  verb aliases, and `$JAVA_HOME` launcher fallback.
* Improved `hoist-core-symbols` to ensure `.java` sources are indexed as expected.

## 39.0.1 - 2026-04-30

### 🐞 Bug Fixes

* Fixed `LdapService` cache key collision when multiple `xhLdapConfig.servers` entries share a
  `host` but search different `baseUserDn` / `baseGroupDn` subtrees - entries under the second (or
  later) server's base DN could be missed.

## 39.0.0 - 2026-04-30

### 💥 Breaking Changes (upgrade difficulty: 🟢 LOW - mostly mechanical)

See [`docs/upgrade-notes/v39-upgrade-notes.md`](docs/upgrade-notes/v39-upgrade-notes.md) for
detailed, step-by-step upgrade instructions, including a recommended migration to the new typed
`ConfigSpec` / `PreferenceSpec` / `RoleSpec` APIs and an optional opt-in to the new typed-config
system for app-defined JSON configs.

* Recommended pairing with `hoist-react >= 85.0` - both releases drop `alwaysSampleErrors` and add
  name-based `sampleRules` matching. No hard minimum bump; v84.x continues to work.
* Restructured the new telemetry packages - classes under `io.xh.hoist.telemetry` moved into
  `telemetry.metric` and `telemetry.trace` subpackages, with a few renames (notably
  `HoistSampler` → `ManualRateSampler`, and `AccessInterceptor` → `HoistInterceptor`.
* Removed `xhTraceConfig.alwaysSampleErrors` - the flag was inappropriate for head-based sampling.
  Mirrors the matching change in hoist-react v85. Use `sampleRules` to force-sample specific error
  patterns.
* Deprecated `Map`-based signatures of `ensureRequiredConfigsCreated()` /
  `ensureRequiredPrefsCreated()` / `ensureRequiredRolesCreated()`  in favor of typed `ConfigSpec` /
  `PreferenceSpec` / `RoleSpec`. Old form still works; removal scheduled for v42.

### 🎁 New Features

* **JDK 25 support** - hoist-core now builds on JDK 25. Published JAR continues to target Java 17
  bytecode, so apps on JDK 17+ need no action.
* Improved evolving APIs and configs for OTEL tracing:
    * `TraceService.withSpan` (and `ObservedRun.run`) now always pass a non-null `SpanRef` to the
      closure (a shared `SpanRef.NOOP` when tracing is disabled).
    * `sampleRules` in `xhTraceConfig` now match against the span's name via reserved `name` key.
    * Server startup is now traced via `xh.server.load` and `xh.server.hoistInit` spans.
    * Auto-instrumentation for JDBC via `opentelemetry-jdbc` - covers direct DataSource access and
      Hibernate/GORM (incl. multi-datasource setups). Enable via new `jdbcTracingEnabled`
      on `xhTraceConfig` (default `false`).
    * `kind=SERVER` request spans now capture HTTP error status, include authentication and routing
      time, and skip noisy requests (ping, websockets).
    * New span tags `xh.isPrimary` and `xh.impersonating`. The `user.name` tag now refers to the
      *authenticated* user.
    * New `BaseService.span(name, kind?, tags?)` shortcut - equivalent to `observe().span(...)`.
* OTLP export (metrics and traces) is now suppressed by default in local development; set the new
  `otlpEnabledInLocalDev` instance config to `'true'` to opt in. See
  [`docs/tracing.md`](docs/tracing.md#local-development-gating) for details, including the
  per-developer `deployment.environment.name` suffix applied when local-dev export is enabled.
* Timer percentile histograms - built-in `xh.client.load.totalTime` and
  `xh.client.load.authTime` now emit histogram buckets, surfacing p50/p90/p99 etc. in Prometheus and
  OTLP backends.
* Added new `ConfigService.getObject(Class)` API to read a JSON soft config as a `TypedConfigMap`
  subclass with declared property defaults applied. Wire it up via the new optional
  `typedClass:` field on `ConfigSpec` to make the class the single source of truth for the config's
  shape on both server and client. All built-in hoist-core JSON configs are now typed via this
  scheme. See [
  `docs/configuration.md`](docs/configuration.md#typed-configs-via-typedconfigmap).

### 🐞 Bug Fixes

* Fixed issue with new `TypedConfigMap` subclasses with default field initializers silently
  clobbering values loaded from soft config.
* Tightened defaults, coercions, and schema gaps across several built-in hoist-core configs,
  surfaced during the typed-config migration.
* `AppConfig` validation errors no longer render twice - removed a redundant `valueType`
  validator that re-ran the `value` check.

### 🤖 AI Docs + Tooling

* Added paired CLI tools `hoist-core-docs` and `hoist-core-symbols` exposing the MCP server's
  documentation and Groovy/Java symbol surface for environments that block MCP traffic. Bundled
  hoist-core docs and source files directly into the published fat JAR so the tools work fully
  offline once resolved through Maven Central or an internal Artifactory mirror. Added a new
  `hoist-core-read-doc` MCP tool. See [mcp/README.md](mcp/README.md) for the app-side Gradle
  snippet.
* Added [`coding-conventions.md`](docs/coding-conventions.md), the authoritative reference for
  server-side hoist-core coding conventions.

### 📚 Libraries

* Grails `7.0.5 → 7.0.9`
* Groovy `4.0.29 → 4.0.30`
* opentelemetry-jdbc `added @ 2.26.1-alpha`

## 38.0.0 - 2026-04-15

### 💥 Breaking Changes (upgrade difficulty: 🟢 LOW - minor nullable column adds)

See [`docs/upgrade-notes/v38-upgrade-notes.md`](docs/upgrade-notes/v38-upgrade-notes.md) for
detailed, step-by-step upgrade instructions with before/after code examples.

* Two new nullable `Boolean` columns must be added to the `xh_log_level` table:
  `suppress_stack_trace` and `include_start_messages`. Apps with `dbCreate: update` will have these
  added automatically. For manually managed schemas, review and run the following SQL, modified as
  needed for your database:
  ```sql
  ALTER TABLE xh_log_level ADD suppress_stack_trace BIT NULL;
  ALTER TABLE xh_log_level ADD include_start_messages BIT NULL;
  ```

### 🎁 New Features

* Added rule-based span sampling to `TraceService` via new `sampleRules` and `alwaysSampleErrors`
  options in `xhTraceConfig`. Rules match span tags with glob patterns to set per-span sample rates.
* Apps can now customize OTEL resource attributes by overriding `getOtelResourceAttributes()` on
  their `ClusterConfig` subclass. These attributes are applied to both traces and metrics exporters.
* Added `suppressStackTrace` and `includeStartMessages` fields to `LogLevel` domain, editable via
  the admin console Log Levels tab. Stacktraces for errors logged via LogSupport are now included by
  default; set `suppressStackTrace` to `true` to suppress for a logger prefix. Start messages for
  `withXxx` blocks are off by default; set `includeStartMessages` to `true`
  to enable. Both support specificity ordering for fine-grained overrides. Replaces the previous
  TRACE-level gating for stacktraces and finer-level gating for start messages.

### ⚙️ Technical

* Aligned span and metric tag names with OTEL semantic conventions (`source` → `xh.source`,
  `application` → `xh.application`, `instance` → `xh.instance`, `user` → `user.name`,
  `deployment.environment` → `deployment.environment.name`) and added new `xh.isPrimaryInstance`
  tag to all spans.
* Added `server.port`, `client.address`, and `user_agent.original` to SERVER spans; added
  `server.port` to CLIENT spans.
* Migrated CI workflows to shared GitHub Actions from hoist-dev-utils.

### 🤖 AI Docs + Tooling

* Fixed MCP server not invalidating its cached GitHub source archive for branch refs (e.g.
  `develop`), causing documentation to become stale over time.
* Added MCP resource support for full document downloads via `hoist-core://docs/{docId}` URIs,
  enabling AI coding agents to read complete documentation content in addition to keyword search.
* Improved `xh-upgrade-notes` skill.

### 📚 Libraries

* OpenTelemetry BOM `1.49.0 → 1.61.0`
* opentelemetry-proto `1.5.0-alpha → 1.10.0-alpha`

## 37.0.2 - 2026-03-30

### 🐞 Bug Fixes

* Fixed regression to new companion metrics for built-in monitors (i.e. 'hoist.monitor.xxx')

## 37.0.1 - 2026-03-25

### ⚙️ Technical

* Updated upgrade notes skill to properly register upgrade note.
* Enhanced MCP server to always rebuild jar for local hoist development.

## 37.0.0 - 2026-03-24

### 💥 Breaking Changes (upgrade difficulty: 🟢 LOW)

See [`docs/upgrade-notes/v37-upgrade-notes.md`](docs/upgrade-notes/v37-upgrade-notes.md) for
detailed, step-by-step upgrade instructions with before/after code examples.

* Recommended pairing with `hoist-react >= 83.0` (paired major release - tracing and metrics
  publishing features require client-side updates).
* Removed automatic namespace prefixing from `MetricsService`. Metrics are now registered under the
  exact name provided - apps should include any desired prefix (e.g. app code) in the metric name at
  registration time. The `namespace` key in `xhMetricsConfig` is no longer used.

### 🎁 New Features

* Added OpenTelemetry-based distributed tracing with end-to-end support across client and server.
    - See [`docs/tracing.md`](docs/tracing.md) for documentation.
    - Configured via `xhTraceConfig` soft config with OTLP export.
    - `TraceService` with `withSpan` and `createSpan` APIs for instrumenting business logic,
      automatic request spans, outbound HTTP propagation, and cluster context propagation.
    - `ObservedRun` composable builder via `BaseService.observe()` wraps a closure with any
      combination of tracing, logging, and Micrometer metrics in a single fluent call chain.
    - Client span relay via `ClientTraceService` - browser-generated spans are exported through the
      same server-side pipeline for coherent end-to-end traces.
    - Automatic trace context propagation across Grails `task {}` thread boundaries.
    - Exception JSON responses now include `traceId` when an active trace context is available,
      enabling client-side correlation with server traces.
* Added opt-in metrics publishing. Metrics export is now gated by the `xhMetricsPublished`
  config - a list of metric names to include in Prometheus/OTLP export sinks. An empty list (the
  default) means nothing is exported.
    * Recommended `hoist-react >= 83.0` for Admin Console support for editing this new config via
      the Servers > Metrics tab.
* Added `MetricsService.publishRegistry` - a `CompositeMeterRegistry` that gates all export sinks
  with the publish filter. Applications can add custom export registries (e.g. Datadog)
  via `publishRegistry.add()` and they will automatically respect the published metrics list.

### ⚙️ Technical

* Added `StandardMetricsService` to register built-in infrastructure metrics with
  `MetricsService`. Binds standard Micrometer meter binders for JVM, system, Tomcat, and JDBC.
* `LogSupportMarker` now captures `traceId` as a first-class property, populated automatically from
  the current span context at log time. The default `LogSupportConverter` appends trace correlation
  info (`traceId=...`) for ERROR-level and above.
* Refactored documentation indexing to better support both MCP (LLM) and the toolbox docviewer.
* Added `LogbackConfig.suppressStackTrace()` to filter out stack traces from noisy external loggers.
  The exception message is still logged; full stack traces are available at TRACE level.

### 🐞 Bug Fixes

* Fixed servlet container error dispatches (e.g. multipart upload exceeding `maxFileSize`)
  returning a misleading 404 instead of the actual error. Servlet container exceptions are now
  rendered using `ExceptionHandler` and the standard Hoist exception lifecycle.

### 🤖 AI Docs + Tooling

* Added an MCP (Model Context Protocol) server for AI coding agents. Provides searchable access to
  all Hoist Core documentation and Groovy/Java symbol introspection (classes, interfaces, methods,
  properties). Can run locally from source or as a published fat JAR from Maven Central.

## 36.3.1 - 2026-02-26

### 🎁 New Features

* Added `MetricsService` - a central Micrometer-based metrics infrastructure for Hoist applications.
  Exposes a `CompositeMeterRegistry` with automatic namespace prefixing and default tags, built-in
  support for Prometheus and OTLP export registries (configured via `xhMetricsConfig`), and
  cluster-wide Prometheus scrape. Built-in metrics are provided for JVM health, JDBC connection
  pool, WebSocket channels, client activity tracking, and Hoist monitor results. See [
  `docs/metrics.md`](docs/metrics.md).

### 🐞 Bug Fixes

* Fixed `LogReaderService` log search to correctly respect the `caseSensitive` parameter when
  reading forward from a start line. Previously, forward reads always performed case-insensitive
  matching regardless of the flag.

### ⚙️ Technical

* Added `MonitorSpec` typed class and `MonitorMetricType` enum for use with
  `ensureRequiredMonitorsCreated()`, replacing untyped `Map` arguments with a class that provides
  IDE autocomplete and compile-time validation.

## 36.2.0 - 2026-02-13

### ⚙️ Technical

* Added experimental support for Claude Code with project documentation (`AGENTS.md`), an
  `xh-upgrade-notes` skill for generating upgrade guides, and detailed upgrade notes for v34-v36.

## 36.1.0 - 2026-02-03

### 🎁 New Features

* Enabled underlying support for Spring Boot Actuator Endpoints.
    * Expose these endpoints in your application via configuration in your `application.groovy`
      file, e.g. `management.endpoints.web.exposure.include = "health,info,metrics"`
    * See
      the [Spring Docs](https://docs.spring.io/spring-boot/3.5/reference/actuator/endpoints.html)
      for more info on the available endpoints and how to configure and use them.

### ⚙️ Technical

* Added support for more efficient hoist-react client initialization by returning user identity info
  in the `xh/login` and `xh/authStatus` framework endpoints.

## 36.0.0 - 2026-01-27

### 💥 Breaking Changes (upgrade difficulty: 🟢 LOW, excepting apps using websocket APIs)

* See [`docs/upgrade-notes/v36-upgrade-notes.md`](docs/upgrade-notes/v36-upgrade-notes.md) for
  detailed, step-by-step upgrade instructions with before/after code examples.
* Deprecated `@Access` in favor of new `@AccessRequiresRole`, `@AccessRequiresAllRoles`, and
  `@AccessRequiresAnyRole` annotations. `@Access` continues to function but should be migrated - see
  upgrade notes for find-and-replace patterns.
* `getAllChannels()` now returns `Collection<Map>` (cluster-wide) instead of
  `Collection<HoistWebSocketChannel>` (local-only). Any app calling this method must update code
  that accesses channel properties (e.g. `.user`) - see upgrade notes.
* Apps leveraging both multi-instance clustering and websockets should also review the additional
  `WebSocketService` API changes below and understand the new cross-cluster behavior.
    * Replace `allChannels`-based broadcast patterns with `pushToAllChannels()` or
      `pushToLocalChannels()` to avoid message duplication.

### 🎁 New Features

* Upgraded `WebSocketService` to be multi-instance aware, allowing messages to be sent to any
  websocket channel in the cluster, regardless of the server instance to which the client is
  connected.
    * Existing methods `pushToChannel()` and `pushToChannels()` can now be called on any instance of
      the cluster, without needing to worry about the instance to which a channel is connected.
    * `hasChannel()` and `getAllChannels()` now check / return all channels in the cluster. Use new
      variants `hasLocalChannel()` and `getLocalChannels()` to target local instance only.
    * Added new methods `pushToAllChannels()` and `pushToLocalChannels()`.
* Introduced new security annotations:
    * `@AccessRequiresRole` - check a single role.
    * `@AccessRequiresAllRoles` - check a list of roles and require user to have all.
    * `@AccessRequiresAnyRole` - check a list of roles and require user to have at least one.
    * ⚠️ `@Access` has been deprecated and will be removed in a future version of Hoist.

### 🐞 Bug Fixes

* Fixed an issue preventing errors thrown from `ClusterService.submitToInstance()` from being
  reported with the intended details.

### 📚 Libraries

* Grails `7.0.4 → 7.0.5`

## 35.0.0 - 2026-01-05

### 💥 Breaking Changes (upgrade difficulty: 🟢 LOW - generic type change + DB column)

* See [`docs/upgrade-notes/v35-upgrade-notes.md`](docs/upgrade-notes/v35-upgrade-notes.md) for
  detailed, step-by-step upgrade instructions with before/after code examples.
* Updated the generic signature of `CacheEntry` from `CacheEntry<T>` to `CacheEntry<K, T>` to
  support non-string key types. Adjust any explicit declarations of this type to include the key
  type parameter.
* Added `clientAppCode` column to `TrackLog` for tracking activity across multiple client apps.
  Requires a new `client_app_code` column and index on the `xh_track_log` table - see upgrade notes
  for SQL.

### 🎁 New Features

* Enhanced `CacheEntry` to support a generic key type, allowing non-string keys in `Cache`.
* Added `clientAppCode` to `TrackLog` to disambiguate tracking activity for apps with multiple
  client apps. Populated by clients running `hoist-react >= 79`.

### 🐞 Bug Fixes

* Fixed support for deletion of large numbers of log files via POST (requires `hoist-react >= 79`).
* Improved sanitization of database connection attributes displayed in the Admin Console.

### ⚙️ Technical

* Synchronized logging behavior in `MemoryMonitoringService` and `ConnectionPoolMonitoringService`
    - info-level output now logged once per hour with debug-level between intervals. Added optional
      `writeToLog` configuration parameter (defaults to `true`).

### 📚 Libraries

* Grails `7.0.2 → 7.0.4`
* org.apache.poi `4.1.2 → 5.5.1`
* commons-io `2.20.0 → 2.21.0`

## 34.0.1 - 2025-11-24

### 💥 Breaking Changes (upgrade difficulty: 🟠 MEDIUM - Grails 7 / Gradle 8 / Tomcat 10 upgrade)

* Hoist Core v34 is a major framework upgrade, moving to Grails 7.0, Spring Boot 3.5, Groovy 4,
  Gradle 8.14, and Tomcat 10.1. With this release, Grails is officially part of the Apache
  Foundation. The changes below are required for all applications. See
  [`docs/upgrade-notes/v34-upgrade-notes.md`](docs/upgrade-notes/v34-upgrade-notes.md) for detailed,
  step-by-step upgrade instructions with before/after code examples.
* Update Docker base image to `xhio/xh-tomcat:next-tc10-jdk17` for Tomcat 10 / Jakarta EE support.
* Update Gradle wrapper to `8.14.3` via `gradle-wrapper.properties`.
* Restructure `build.gradle` to use the new Apache Grails plugin coordinates and BOM-based
  dependency management:
    * Buildscript dependencies use `org.apache.grails` (was `org.grails`).
    * Repository URL changed to `https://repo.grails.org/grails/restricted`.
    * Use `platform("org.apache.grails:grails-bom:$grailsVersion")` for version management.
* Clean up `gradle.properties` - remove version properties now managed by the Grails BOM (e.g.
  `groovyVersion`, `grailsGradlePluginVersion`, `grailsHibernatePluginVersion`,
  `gormVersion`, `logback.version`).
* Migrate logging configuration: delete `grails-app/conf/logback.groovy` and create a
  `LogbackConfig` class in `grails-app/init/` that extends `io.xh.hoist.LogbackConfig`. Override
  `configureLogging()` for any custom appenders or log levels.
* Update `javax.servlet` imports to `jakarta.servlet`. Typically only required in
  `AuthenticationService` and any custom servlet/filter code.
* Replace usage of the removed `request.JSON` property with `parseRequestJSON()` (returns Map) or
  `parseRequestJSONArray()` (returns List) from `BaseController`.

See the [Grails 7 upgrade guide](https://docs.grails.org/7.0.2/guide/upgrading.html#upgrading60x)
for additional background on the underlying framework changes.

### 🎁 New Features

* Enhanced exception handling in `JSONClient` to capture messages returned as raw strings.

### 🐞 Bug Fixes

* Improved exception handling in admin client for sibling instances during startup.

### 📚 Libraries

* Grails `6.2.3 → 7.0`
* Groovy `3.0.23 → 4.0`
* Spring Boot `2.7 → 3.5`
* Tomcat `9.0 → 10.1`
* Hazelcast `5.5.0 → 5.6.0`
* Gradle `7.6.4 → 8.14.3`

## 33.2.0 - 2025-11-10

### 🎁 New Features

* Added `not begins` and `not ends` operator support to `FieldFilter`.

## 33.1.0 - 2025-10-24

### 🎁 New Features

* Added `bcc` and `markImportant` support to `EmailService.sendEmail`.
* Added `CollectionUtils` with Java utilities for efficient collection creation.

### 🐞 Bug Fixes

* Restored display of Timers in Service AdminStats.

## 33.0.0 - 2025-09-26

### 💥 Breaking Changes (upgrade difficulty: 🟢 LOW - exception handling syntax )

* `ExceptionHandler.handleException()` no longer accepts named (map) args and is now internal.
  Apps should call the new static `Utils.handleException(exception:, renderTo:, logTo:,
  logMessage:)` instead. Existing named-arg calls to `ExceptionHandler` still compile but fail at
  runtime with `MissingMethodException`.

### ⚙️ Technical

* Improved app lifecycle, including cleaner shutdown support. Added
  `ClusterService.instanceState` property and enhanced `ClusterService.shutdownInstance`.
* Improved exception handling to avoid throwing secondary exceptions during system shutdown.

## 32.0.0 - 2025-08-28

### 💥 Breaking Changes (upgrade difficulty: 🟢 LOW - removed methods unlikely to be used, requires hoist-react v76)

### 🎁 New Features

* Enabled improved editing of Views visibility by hoist-react v76.
* Enhanced `JsonBlobService` to allow creating blobs with specific `owner`.
* Improved support for parsing browsers and devices by consulting the standard `Sec-Ch-UA` and
  `Sec-Ch-UA-Platform` HTTP headers as well as `User-Agent`.
* Removed an obsolete workaround for detecting iOS Homescreen apps.
* Added support for clearing basic view state via `restoreDefaultsAsync` in `hoist-react >= 76`.
* Improved performance of loading accessible `JsonBlob` objects for a user, including the common use
  case of loading available `ViewManager` views.

### 🐞 Bug Fixes

* Fixed issue with `JsonBlobService` when running with Sybase database.

## 31.1.0 - 2025-08-07

### ⚙️ Technical

* Improved `ViewManager` to remove deleted/archived views from user-specific lists of pinned views.
* Added support for recognizing the secure `Island` browser.

## 31.0.3 - 2025-06-27

### ⚙️ Technical

* Improved the performance of `Cache` lookups.

## 31.0.2 - 2025-06-09

### 🐞 Bug Fixes

* Fixed issue blocking email notifications of client errors.

## 31.0.1 - 2025-05-19

### 🐞 Bug Fixes

* Fixed issue blocking role membership updates when using the Hoist-provided `DefaultRoleService`.

## 31.0.0 - 2025-05-16

### 💥 Breaking Changes (upgrade difficulty: 🟢 LOW - requires Hoist React 73.x + possible event handling adjustment)

* Requires (and required by) `hoist-react >= 73` to support consolidation of client errors and
  feedback into activity tracking.
* Removed `xhFeedbackReceived` and `xhClientErrorReceived` events. Advanced usages that listen for
  either event should subscribe to `xhTrackReceived` instead and filter messages based on the
  `TrackLog.category` property.

### 🎁 New Features

* Consolidated client error reports and user feedback into the upgraded Activity Tracking module,
  enabling more integrated and powerful reporting on this data.

### ⚙️ Technical

* The `xh_feedback` and `xh_client_error` tables are obsolete and may be removed from the
  application database. Please note the content in these tables will no longer be available in your
  app - archive or migrate as appropriate if needed for historical queries.

## 30.0.0 - 2025-05-05

### 💥 Breaking Changes (upgrade difficulty: 🟢 LOW - DB column additions)

* Requires minor DB schema additions to support new `TrackLog` properties (see below).

### 🎁 New Features

* Added `tabId` and `loadId` properties to `TrackLog`. These new identifiers will be provided by
  clients running `hoist-react >= 73.0` and disambiguate tracking activity for users with multiple
  browser tabs and multiple full refreshes/restarts of a client app within the same tab.
    * ⚠ NOTE this requires two new columns in the `xh_track_log` table. Review and run the following
      SQL, modified as needed for the particular database you are using:
      ```sql
      ALTER TABLE `xh_track_log` ADD COLUMN `tab_id` VARCHAR(8) NULL;
      ALTER TABLE `xh_track_log` ADD COLUMN `load_id` VARCHAR(8) NULL;
      ```

### ⚙️ Technical

* Added support for new consolidated clients tab in hoist-react v73.
* Hardened `ClusterObjectReport` against issues with serialization.

## 29.2.0 - 2025-04-14

### 🎁 New Features

* Added relay of `appBuild`, `tabId`, and `loadId` from client WebSocket sessions, for viewing in
  the Hoist Admin Console's "Clients > Connections" tab.

## 29.1.0 - 2025-04-08

### 🎁 New Features

* Added a new default status monitor to alert on any reported discrepancies across replicated
  objects within a cluster.
* Defined new `BaseController.renderSuccess()` method for convenient rendering of successful
  responses without content (HTTP 204). This method is intended as a replacement for the deprecated
  pattern of calling `renderJSON(success:true)`.
* Added support for reporting the client app version in the Admin Console > WebSockets tab.

### ⚙️ Technical

* Improved the implementation of `BaseController.renderClusterJSON`: if the underlying service
  method does not return a value, a no content response (Status Code 204) will now be returned to
  the client.
* Improved logging of activity tracking entries to account for client-side debouncing. The dedicated
  logs for these items (e.g. `app-xxxxxx-track.log`) now display the actual event time, rather than
  the time they were recorded on the server.

## 29.0.0 - 2025-03-13

### 💥 Breaking Changes (upgrade difficulty: 🟢 LOW - update to remote execution syntax)

### 🎁 New Features

* Improved mechanism for running code on specific instances or across all instances in the cluster.
  The new API provides remote code with full identity/auth context, and simplifies syntax by
  removing the need for inner classes and explicit parameter capture. See
  `ClusterUtils.runOnInstance`, `ClusterUtils.runOnPrimary`, and `ClusterUtils.runOnAllInstances`.

### 🐞 Bug Fixes

* Fixed broken log file downloads from the Admin Console.

## 28.1.0 - 2025-02-13

### 🎁 New Features

* Added new endpoints to support searching the contents of `JSONBlob` entries, JSON-based user
  preferences, and JSON-based app configs. (A UI for this has been added to the Admin Console in
  `hoist-react >= 72.1`.)
* Added `xhLdapConfig.useMatchingRuleInChain` flag to enable use of `LDAP_MATCHING_RULE_IN_CHAIN`.

### ⚙️ Technical

* ⚠️Updated `LdapService` to no longer use `LDAP_MATCHING_RULE_IN_CHAIN` by default when resolving
  nested group memberships. The service now uses recursive lookups into child groups, which perform
  better under most conditions. A new `xhLdapConfig.useMatchingRuleInChain` config flag can be used
  to revert to the previous behavior.
* Improved handling of system shutdown - if an app's Hazelcast instance unexpectedly terminates, the
  entire app now shuts down with it.

### 📚 Libraries

* json-patch `added @ 1.13`
* json-path `added @ 2.9`

## 28.0.0 - 2025-01-27

### 💥 Breaking Changes (upgrade difficulty: 🟢 LOW - requires Java 17 and Hoist React 72.x)

* Requires Java 17.
* Requires `hoist-react >= 72`.
* Updated Groovy, Grails, and Hazelcast (minor/patch - see versions below).

### 🎁 New Features

* Added support for conditional persisting of activity tracking messages based on `TrackSeverity`.
  By default, all messages continue to have severity `INFO`, which is the default active level. Make
  tracking more or less verbose by adding an entry to the new `levels` property of the
  `xhActivityTrackingConfig` app config. See `TrackService.groovy` for more info.

### 🐞 Bug Fixes

* Fixed unique name validation for `JSONBlob` (and therefore saved View Manager views).

### 📚 Libraries

* Grails + Grails Gradle plugin `6.2.0 → 6.2.3`
* GORM `8.1.0 → 8.1.2`
* Groovy `3.0.21 → 3.0.23`
* Hazelcast `5.3.7 → 5.5.0`

## 27.0.0 - 2025-01-08

### 💥 Breaking Changes (upgrade difficulty: 🟢 LOW - Hoist React update)

* Requires (and required by) `hoist-react >= 71` to support enhanced cluster state monitoring and
  view management features.

### 🎁 New Features

* Added server-side APIs for the new Hoist React `ViewManager` component.
* Improved support for easily comparing state of objects (Hoist and Hazelcast native) across members
  of a cluster. Provided a new `AdminState` interface to support this functionality.

## 26.0.0 - 2024-12-02

### 💥 Breaking Changes (upgrade difficulty: 🟢 TRIVIAL - change to runOnInstance signature.)

* Optimized `BaseController.runOnInstance()` and `runOnPrimary()` to perform JSON serialization on
  the target instance. This allows lighter-weight remote endpoint executions that do not require
  object serialization. Note apps must provide a `ClusterJsonRequest` when calling these methods.

### ⚙️ Technical

* Updated built-in logs to follow a consistent format for their filenames:
  `[appCode]-[instanceName]-[app|track|monitor].log`.

## 25.0.0 - 2024-11-15

### 💥 Breaking Changes (upgrade difficulty: 🟢 LOW)

* Removed support for dynamic configuration of distributed Hazelcast objects. All configuration must
  be in place before an instance is started, per Hazelcast documentation.
    * Removed `ClusterService.configureXXX` methods, replaced by support for specifying a static
      `ClusterService.configureCluster` closure.
    * Not expected to impact any existing applications.

### 🐞 Bug Fixes

* Fixed issue where a `Timer` interval specified as an App Config name failed to update dynamically.

### ⚙️ Technical

* Increased max length of `Role.category` string to 100 chars.
* Requires column modification to `xh_role` table with the following SQL or equivalent:

```mysql
-- MySQL
ALTER TABLE `xh_role`
    CHANGE COLUMN `category` `category` VARCHAR(100) null
```

```sql
-- SQL Server
ALTER TABLE xh_role ALTER COLUMN category VARCHAR(100) null
```

## 24.0.0 - 2024-10-17

### 💥 Breaking Changes (upgrade difficulty: 🟢 LOW - Hoist React update)

* Requires `hoist-react >= 69` to support revised API for Activity Tracking and User Preference
  POSTs from client.

### 🎁 New Features

* Updated Activity Tracking endpoint to support client POSTing multiple track logs in a single
  request, helping to reduce network overhead for chatty apps.
* Improved the handling of track log timestamps - these can now be supplied by the client and are no
  longer bound to insert time of DB record. Latest Hoist React uses *start* of the tracked activity.
* Added support for persisting memory monitoring results.
* Added built-in monitor `xhClientErrorsMonitor`.
* Added `MonitorResult.getParam` and `MonitorResult.getRequiredParam` methods.

### ⚙️ Technical

* Updated behavior of `withInfo` and `withDebug` log utils to print a "started" message if logging
  enabled at `DEBUG` or `TRACE`, respectively. Allows admins to see start messages for more
  important `withInfo` logs, without necessarily printing both lines for all `withDebug` calls.

## 23.0.0 - 2024-09-27

### 💥 Breaking Changes (upgrade difficulty: 🟢 LOW)

* Improved the efficiency of `CachedValue` for sharing of large objects. This included moving
  to its own package `io.xh.hoist.cachedvalue` for clarity.
* New dynamic configuration for all distributed hazelcast objects. See methods
  `ClusterService.configureXXX`. These methods replace the static map `BaseService.clusterConfigs`.

### 🎁 New Features

* Improved logging and performance of `Cache` and `Timer`.
* New configuration property `hoist.sensitiveParamTerms` allows customization of environment
  variables to be obscured in the admin client.

## 22.0.0 - 2024-09-18

### 💥 Breaking Changes (upgrade difficulty: 🟢 LOW)

* Updated `Timer`, `Cache`, and `CachedValue` objects to require a `name` property. Names are now
  mandatory to better support new cluster features, logging, and Admin Console tooling.
* Migrated `BaseService` methods `getIMap()`, `getReplicatedMap()` and `getISet()` to
  `createIMap()`, `createReplicatedMap()` and `createISet()`, respectively. Not expected to impact
  most apps, as these APIs are new and only used for distributed, multi-instance data.

### 🎁 New Features

* Added new `BaseService` factories to create `Cache` and `CachedValue` objects. This streamlined
  interface reduces boilerplate and is consistent with `Timer` creation.
* Improved `Timer` to maintain consistent execution timing across primary instance changes.
* Improved `RestController` to support domain objects linked to a non-primary `DataSource`.

### ⚙️ Technical

* Enhanced the `xh/environmentPoll` payload to include any active Alert Banner spec. Clients running
  `hoist-react >= 68` will leverage this to avoid an extra polling request.
* Exposed `/xh/ping` as whitelisted route for basic uptime/reachability checks. Retained legacy
  `/ping` alias, but prefer this new path going forward.
* Improved handling + rendering of exceptions during authentication and authorization requests.
* Updated `ClusterService` to use Hoist's `InstanceNotFoundException`, ensuring that common errors
  thrown due to instance changes are marked as routine and don't spam error reporting.
* Added new `BaseService.resources` property to track and provide access to `Cache` objects and
  `Timer`s by name, replacing `BaseService.timers`.

## 21.0.1 - 2024-09-05

### 🐞 Bug Fixes

* Resolved issue where connected clients would not display the upgrade prompt banner when an app was
  first released with an update to `hoist-core >= 21.0.0`.

### ⚙️ Technical

* Improved serialization efficiency of replicated `Cache` and `CachedValue`.

## 21.0.0 - 2024-09-03

### 💥 Breaking Changes (upgrade difficulty: 🟢 LOW - latest Hoist React + DB column additions)

* Requires `hoist-react >= 67.0.0`.
* Requires minor DB schema additions (see below).
* `ReplicatedValue` has been replaced with the enhanced `CachedValue`. This new object provides all
  the functionality of the old, plus additional features from the `Cache` API such as expiry,
  `getOrCreate()`, event support, and blocking support for non-primary nodes.
* Migrated previous `xhAppVersionCheck` to new `xhEnvPollConfig`, which now governs a single polling
  interval on the client to check for app version and connected instance changes. The previous
  config's `mode` value will be automatically migrated to the new `onVersionChange` key. A shorter
  default interval of 10s will be set in all cases, to ensure timely detection of instance changes.
* The `/xh/environment` endpoint is no longer whitelisted and requires / will trigger authentication
  flow.

### 🎁 New Features

* Client error reports include new `correlationId` field.
    * ⚠ NOTE - this requires a new column in the `xh_client_error` table. Review and run the
      following SQL, or an equivalent suitable for the particular database you are using:
      ```sql
      ALTER TABLE `xh_client_error` ADD COLUMN `correlation_id` VARCHAR(100) NULL;
      ```
* Activity tracking logs include new `correlationId` field.
    * ⚠ NOTE - this requires a new column in the `xh_track_log` table. Review and run the following
      SQL, or an equivalent suitable for the particular database you are using:
      ```sql
      ALTER TABLE `xh_track_log` ADD COLUMN `correlation_id` VARCHAR(100) NULL;
      ```
* `Cache` and the (new) `CachedValue` provide a new common API for (potentially replicated) state in
  services. In particular the following new features are included with common API:
    * Dynamic expiry of values via fluid api
    * New event handling via `addChangeHandler`
    * Improved trace logging of value serialization
    * Offers both replicated and non-replicated modes
* New instance aware methods on `BaseController`: `runOnInstance`, `runOnPrimary` and
  `runOnAllInstances`. These were formerly on `BaseClusterController`, which has been removed.
* New `LdapService.authenticate()` API supports a new way to validate a domain user's credentials by
  confirming they can be used to bind to a configured LDAP server.

### 🐞 Bug Fixes

* Fixed bug where a role with a dot in its name could not be deleted.

### ⚙️ Technical

* `LdapService` now binds to configured servers with TLS and supports new `skipTlsCertVerification`
  flag in its config to allow for self-signed or otherwise untrusted certificates.

## 20.4.0 - 2024-07-31

### 🐞 Bug Fixes

* Fixed sporadic serialization errors on status monitor results with an attached exception.
* Added configurable table name to `xhDbConnectionMonitor` status check to support edge case where
  XH tables are in a custom schema.

### ⚙️ Technical

* Added support for bulk updating of Role categories.

## 20.3.1 - 2024-07-23

### 🐞 Bug Fixes

* Simplified the `xhDbConnectionMonitor` query to work with more SQL dialects.

## 20.3.0 - 2024-07-16

### ⚙️ Technical

* Improved the ability to configure Hibernate 2nd-level caches. See `ClusterConfig` for more
  information.

## 20.2.1 - 2024-07-09

### ⚙️ Technical

* Removed obsolete, non-functioning GSP support from `EmailService`.

### 🐞 Bug Fixes

* Fixed regression with `LdapObject` subclasses not fully populating all keys/properties.

## 20.2.0 - 2024-06-26

### ⚙️ Technical

* Common LDAP attributes `cn`, `displayname`, `mail`, and `name` moved to `LdapObject` class.
* Websockets are now enabled by default. To disable, add `hoist.enableWebSockets = false` to your
  project's `application.groovy` file (note the lowercase "a" to ensure you have the correct one).

## 20.1.0 - 2024-06-21

### 🎁 New Features

* `LdapService.searchOne` and `searchMany` methods have been made public.
* `LdapPerson` class now includes `displayName`, `givenname`, and `sn` fields.

### 🐞 Bug Fixes

* `LdapPerson` class `email` field changed to `mail` to match LDAP attribute.

## 20.0.2 - 2024-06-05

### 🐞 Bug Fixes

* `BaseProxyService` now correctly handles responses without content.
* `BaseProxyService` now properly supports caching the underlying `HttpClient` between requests.
  This defaults to `false` to reflect current behavior, but may be overridden to enable.

### ⚙️ Technical

* Removed obsolete `BaseAuthenticationService.whitelistFileExtensions`.

## 20.0.1 - 2024-05-21

### 🐞 Bug Fixes

* Restored routing of status monitor logging to dedicated file.

## 20.0.0 - 2024-05-17

### 🎁 New Features

#### Hoist now fully supports multi-instance, clustered deployments!

Hoist Core v20 provides support for running multi-instance clusters of Hoist application servers.
Cluster management is powered by [Hazelcast](https://hazelcast.com), an open-source library
providing embedded Java support for inter-server communication, co-ordination, and data sharing.

See the new `ClusterService.groovy` service, which provides the clustering implementation and main
API entry point for accessing the cluster.

Many apps will *not* need to implement significant changes to run with multiple instances. Hoist
will setup the cluster, elect a primary instance, provide cluster-aware Hibernate caching and
logging, and ensure cross-server consistency for its own APIs.

However, complex applications - notably those that maintain significant server-side state or use
their server to interact within external systems - should take care to ensure the app is safe to run
in multi-instance mode. Distributed data structures (e.g. Hazelcast Maps) should be used as needed,
as well as limiting certain actions to the "primary" server.

Please contact XH to review your app's readiness for multi-instance operation!

#### Other new features

* Added support for reporting service statistics for troubleshooting/monitoring. Implement
  `BaseService.getAdminStats()` to provide diagnostic metadata about the state of your service.
  Output (in JSON format) can be easily viewed in the Hoist Admin Console.
* New `DefaultMonitorDefinitionService` provides default implementations of several new status
  monitors to track core app health metrics. Extend this new superclass in your app's
  `MonitorDefinitionService` to enable support for these new monitors.
* Includes new support for dynamic configuration of client-side authentication libraries. See new
  method `Authentication.getClientConfig()`.

### 💥 Breaking Changes (upgrade difficulty: 🟠 MEDIUM / 🟢 LOW for apps with minimal custom server-side functionality)

* Requires `hoist-react >= 64.0` for essential Admin Console upgrades.
* Requires updated `gradle.properties` to specify `hazelcast.version=5.3.x`. Check hoist-core or
  Toolbox at time of upgrade to confirm exact recommended version.
* Requires column additions to three `xh_` tables with the following SQL or equivalent:
    ```sql
        ALTER TABLE `xh_client_error` ADD COLUMN `instance` VARCHAR(50) NULL;
        ALTER TABLE `xh_track_log` ADD COLUMN `instance` VARCHAR(50) NULL;
        ALTER TABLE `xh_monitor` ADD COLUMN `primary_only` BIT NOT NULL DEFAULT 0;
    ```

  On MSSQL, the last column can be added with:
    ```sql
        ALTER TABLE xh_monitor ADD COLUMN primary_only BIT DEFAULT 0 NOT NULL;
    ```
* Apps can configure their HZ cluster by defining a `ClusterConfig` class:
    * This should extend `io.xh.hoist.ClusterConfig` and be within your primary application package
      (`xhAppPackage` in `gradle.properties` - e.g. `io.xh.toolbox.ClusterConfig`).
    * We recommend placing it under `/grails-app/init/` - see Toolbox for an example.
    * Note XH clients with enterprise ("mycompany-hoist") plugins may have their own superclass
      which should be extended instead to provide appropriate defaults for their environment. Note
      that an app-level class is *required* in this case to pick up those defaults, although it will
      commonly not require any additional app-level overrides.
* Apps that intend to run with more than one server *must* enable sticky sessions when routing
  clients to servers. This is critical for the correct operation of authentication and websocket
  communications. Check with XH or your networking team to ensure this is correctly configured.
* Server-side events raised by Hoist are now implemented as cluster-wide Hazelcast messages rather
  than single-server Grails events. Any app code that listens to these events via
  `BaseService.subscribe` must update to `BaseService.subscribeToTopic`. Check for:
    * `xhConfigChanged`
    * `xhTrackLogReceived`
    * `xhMonitorStatusReport`
* The `exceptionRenderer` singleton has been simplified and renamed as `xhExceptionHandler`. This
  change was needed to better support cross-cluster exception handling. This object is used by Hoist
  internally for catching uncaught exceptions and this change is not expected to impact most
  applications.
* `Utils.dataSource` now returns a reference to the actual `javax.sql.DataSource.DataSource`. Use
  `Utils.dataSourceConfig` to access the previous return of this method (DS config, as a map).
* Apps must replace the `buildProperties.doLast` block at the bottom of their `build.gradle` with:
  ```groovy
  tasks.war.doFirst {
     File infoFile = layout.buildDirectory.file('resources/main/META-INF/grails.build.info').get().asFile
     Properties properties = new Properties()
     infoFile.withInputStream {properties.load(it)}
     properties.putAll(hoistMetaData)
     infoFile.withOutputStream {properties.store(it, null)}
  }
  ```

### 🐞 Bug Fixes

* Calls to URLs with the correct controller but a non-existent action were incorrectly returning raw
  `500` errors. They now return a properly JSON-formatted `404` error, as expected.

### ⚙️ Technical

* All `Throwable`s are now serialized to JSON using Hoist's standard customization of Jackson.

### 📚 Libraries

Please ensure you review and update your `gradle.properties` and `gradle-wrapper.properties` files.

In `gradle.properties` (partial contents of this file, with updated libraries only):

```properties
groovyVersion=3.0.21
grailsVersion=6.2.0
grailsGradlePluginVersion=6.2.0
gormVersion=8.1.0
grailsHibernatePluginVersion=8.1.0
hazelcast.version=5.3.7
```

In `/gradle/wrapper/gradle-wrapper.properties` (note your app might have an internal artifact repo
in place of services.gradle.org - leave that as-is, updating the version only to 7.6.4):

```properties
distributionUrl=https\://services.gradle.org/distributions/gradle-7.6.4-bin.zip
```

## 19.0.0 - 2024-04-04

### 💥 Breaking Changes (upgrade difficulty: 🟢 LOW - latest Hoist React + DB col additions)

* Requires `hoist-react >= 63.0` for client-side changes to accommodate updated `track`
  and `submitError` APIs. See below for database column additions to support the same.
* Implementations of `DefaultRoleService.doLoadUsersForDirectoryGroups` will need to handle a new
  `strictMode` flag provided as a second argument.

### 🎁 New Features

* Client error reports include a new `impersonating` field for additional troubleshooting context.
    * ⚠ NOTE - this requires a new column in the `xh_client_error` table. Review and run the
      following SQL, or an equivalent suitable for the particular database you are using:
      ```sql
      ALTER TABLE `xh_client_error` ADD COLUMN `impersonating` VARCHAR(50) NULL;
      ```
* Activity tracking logs include new `appVersion`, `appEnvironment` and `url` fields.
    * ⚠ NOTE - this requires new columns in the `xh_track_log` table. Review and run the following
      SQL, or an equivalent suitable for the particular database you are using:
      ```sql
      ALTER TABLE `xh_track_log` ADD COLUMN `app_version` VARCHAR(100) NULL;
      ALTER TABLE `xh_track_log` ADD COLUMN `app_environment` VARCHAR(100) NULL;
      ALTER TABLE `xh_track_log` ADD COLUMN `url` VARCHAR(500) NULL;
      ```

### ⚙️ Technical

* `DefaultRoleService` has improved error handling for failed directory group lookups.
* `LdapService` bulk lookup methods now provide a `strict` option to throw if a query fails rather
  than quietly returning an empty result.
* New `TrackLogAdminService` and `ClientErrorAdminService` services provide improved APIs for
  querying `TrackLog` and `ClientError` records. Leveraged by updated Hoist Admin Console to post
  selected filters to the server and return more relevant data within configured row limits.

## 18.5.2 - 2024-04-03

### 🐞 Bug Fixes

* Fixed bug in `DefaultRoleService.doLoadUsersForDirectoryGroups` where LDAP members with `null`
  samAccountNames were not being filtered out, causing `NullPointerExceptions`.

## 18.5.1 - 2024-03-08

### ⚙️ Technical

* Quiet log warnings from `LdapNetworkConnection` in `LdapService` by setting the
  `LdapNetworkConnection` log level to `ERROR`.

## 18.5.0 - 2024-03-08

### 💥 Breaking Changes (upgrade difficulty: 🟢 TRIVIAL)

* Method `DefaultRoleService.ensureUserHasRoles` has been renamed to `assignRole`. The new name more
  clearly describes that the code will actually grant an additional role to the user.

### 🐞 Bug Fixes

* Fixed `LdapService` bug where querying multiple servers with same host yielded incomplete results.

## 18.4.0 - 2024-02-13

### 🎁 New Features

* `InstanceConfigUtils` - used to read low-level configuration values such as database credentials -
  will now search for an environment variable with a matching name and return that value if it
  exists.
    * This can either override or entirely replace the use of a yaml file or Kubernetes secrets to
      specify this kind of configuration.
    * To help namespace app-specific environment variables while also maintaining the conventions of
      instance configs having `camelCase` identifiers and environment variables having
      `UPPER_SNAKE_CASE` identifiers, `InstanceConfigUtils` will convert and prepend
      `APP_[APP_CODE]_` to the requested key when looking for an environment variable. For example,
      in our Toolbox demo app `InstanceConfigUtils.getInstanceConfig('dbUrl')` will check if an
      environment variable named `APP_TOOLBOX_DB_URL` exists, and return its value if so.
* `ConfigService` methods now return override values from an instance config, if one exists with the
  same name as an app config.
    * This allows an instance-specific value specified via a yaml file or environment variable to
      override the config value saved to the app's database, including configs used by Hoist itself.
    * Update to `hoist-react >= 60.2` for an Admin Console upgrade that checks for and clearly
      indicates any overridden values in the Config editor tab.
* `EnvAdminController` now obfuscates environment variables ending with `password` and similarly
  sensitive strings.

## 18.3.2 - 2024-02-01

### 🐞 Bug Fixes

* Fixed bug in `LdapService.lookupUser` where queries were not being formed correctly.

## 18.3.1 - 2024-01-30

### 🐞 Bug Fixes

* Fixed bug in `DefaultRoleService` where not all effective roles were being returned for a user.

## 18.3.0 - 2024-01-29

### 🎁 New Features

* `DefaultRoleService` now includes support for out-of-the-box LDAP groups.

### ⚙️ Technical

* Refactored `DefaultRoleService` for more efficient and straightforward role/user resolution.
* Normalized role member usernames to lowercase and generally tightened up case-insensitive
  handling.

## 18.2.1 - 2024-01-25

### 🐞 Bug Fixes

* Fixed `DefaultRoleService` unintended case-sensitive handling of usernames.

## 18.2.0 - 2024-01-24

### 🎁 New Features

* Added new `LdapService` to provide out-of-the-box support for querying LDAP groups and users via
  the [Apache Directory](https://directory.apache.org/) library.
* Added `ConfigService.hasConfig()` method to check if a config exists.

## 18.1.0 - 2024-01-18

### 🎁 New Features

* Improved handling of requests during application initialization. HTTP requests received during App
  startup will now yield clean "App Initializing" Exceptions. This is an improvement over the
  current behavior where attempting to service requests prematurely can cause arbitrary and
  misleading exceptions.

* Improved the `DefaultRoleService` API and documentation.

## 18.0.1 - 2024-01-16

### 🐞 Bug Fixes

* Fixed an issue preventing the creation of new roles.

## 18.0.0 - 2024-01-12

### 🎁 New Features

* Added support for Role Management.
    * Hoist now supports an out-of-the-box, database-driven system for maintaining a hierarchical
      set of roles and associating them with individual users.
    * New system supports app and plug-in specific integrations to AD and other enterprise systems.
    * Hoist-react `v60` is now required and will provide an administrative UI to visualize and
      manage the new role system.
    * See `DefaultRoleService` for more information.

### ⚙️ Technical

* Added `xh/echoHeaders` utility endpoint. Useful for verifying headers (e.g. `jespa_connection_id`)
  that are installed by or must pass through multiple ingresses/load balancers.
* Removed HTML tag escaping when parsing alert banner create/update request JSON.

### 💥 Breaking Changes

* Applications will typically need to adjust their implementation of `BaseRoleService`. Most
  applications are expected to adopt the new provided `DefaultRoleService`, and may be required to
  migrate existing code/data to the new API. Applications that wish to continue to use a completely
  custom `BaseRoleService` will need to implement one additional method: `getUsersForRole`.

## 17.4.0 - 2023-11-09

### ⚙️ Technical

* Improved `BaseProxyService` to better handle exceptions during streaming.
* Optimized `WebSocketService` to remove an extra layer of async task wrapping when pushing to a
  single channel.

### 🐞 Bug Fixes

* Workaround for GORM issue with unconstrained findAll () and list () breaking eager fetching.
  See https://github.com/grails/gorm-hibernate5/issues/750.

## 17.3.0 - 2023-09-18

### ⚙️ Technical

* New `ConfigService.setValue()` API supports programmatic updates to existing app configs.

## 17.2.0 - 2023-08-17

### 🎁 New Features

* Lightweight monitoring collection of JDBC connection pool statistics, including counters for
  active vs idle connections. Viewable in Hoist Admin Console for apps on `hoist-react >= 59.0`.

## 17.1.0 - 2023-08-08

### ⚙️ Technical

* Made additional improvements to support hot-reloading.

## 17.0.0 - 2023-07-27

This release upgrades Hoist to the latest 6.0.0 version of Grails and upgrades related libraries. It
should be fully compatible with Java 11 and Java 17.

### 🎁 New Features

* This version of Hoist restores the ability to do development-time reloading via the java hotswap
  agent. [See the readme](https://github.com/xh/hoist-core/blob/develop/README.md#hot-reloading) for
  more information.

### ⚙️ Technical

* The implementation of the `LogSupport` trait has been simplified, such that it no longer requires
  an @SLF4J annotation, or `log` property to be provided. Undocumented and problematic methods
  `logXXXInBase` were removed.

### 📚 Libraries

* grails `5.3.2 → 6.0.0`
* gorm `7.3.2` → `8.0.0`
* groovy `3.0.9` → `3.0.11`

## 16.4.4 - 2023-08-03

### 🐞 Bug Fixes

* Replaced bullet points with hyphens in default `xhAppVersionCheck` config.

## 16.4.3 - 2023-08-02

### 🐞 Bug Fixes

* Removed one remaining smart quote to make default notes in default config safer for all DBs.

## 16.4.2 - 2023-07-31

### 🐞 Bug Fixes

* Made default notes in default config safer for all DBs by removing smart quotes.

## 16.4.1 - 2023-07-13

### 🐞 Bug Fixes

* Made impersonation service more robust for applications with dynamic/lazy user generation.
* Added further validation of parameters to the `/userAdmin/users` endpoint.

## 16.4.0 - 2023-07-07

### 🎁 New Features

* Added new `logData` option to `TrackService.track()` - allows applications to request that
  key/value pairs provided within the `data` block of a track statement be logged along with the
  standard output. Client-side support for this feature on a per-call basis added in
  `hoist-react >= 57.1`, can also be defaulted within the `xhActivityTrackingConfig` app config.
* Deprecated config `xhAppVersionCheckEnabled` in favor of object based `xhAppVersionCheck`. Apps
  will migrate the existing value to this new config's `mode` flag. This supports the new
  `forceRefresh` mode introduced in hoist-react v58.

## 16.3.0 - 2023-06-20

### 🎁 New Features

* Added support for saving alert banner presets (requires `hoist-react >= 57.0.0` to use this new
  functionality, but backwards compatible with earlier hoist-react releases).
* Defined new `HOIST_IMPERSONATOR` role to control access to Hoist's user-impersonation feature.
    * This new role is inherited by `HOIST_ADMIN` (the role previously required) by default,
      although applications can override `BaseUserService.getRolesForUser()` to customize.
    * Applications that have already overridden this method will need to re-implement this role
      inheritance, or assign the new role to appropriate users directly.
* Exposed new `BaseUserService.impersonationTargetsForUser()` template method to allow apps to
  customize the list of users that an admin can impersonate.
* Added support for OWASP-encoding user submitted strings to `BaseController` via a new
  `safeEncode()` method and a new `safeEncode` option to `parseRequestJSON()`
  and `parseRequestJSONArray()`.
    * Apps are encouraged to run any user-provided inputs through this method to prevent XSS
      attacks.

## 16.2.0 - 2023-05-26

### 🎁 New Features

* Added new `BaseController` methods `parseRequestJSON()` and `parseRequestJSONArray()`.
    * These methods are the recommended way to parse JSON from a request body - they will use
      Hoist's optimized, Jackson-based `JSONParser`.
* Created new `xhExpectedServerTimeZone` app config, now read at startup to validate that the server
  is running in a particular, application-configured time zone.
    * Default value of `*` will skip validation but log a warning that no zone is configured.
    * If a zone is configured, Hoist will throw a fatal exception if it does not match the zone
      reported by Java.
    * Most applications should ensure that this config and the runtime JVM are set to the same time
      zone as their primary database.
* Added `h2Config` method to `RuntimeConfig` class to give apps the option of starting up with an H2
  in-memory DB. This is intended for projects in their earliest, "just checked out, first run"
  stage, when a developer wants to get started before having set up an external database.
* Updated `AlertBannerService` to append the environment name when creating/updating the `JsonBlob`
  used to persist banner state in a non-production environment. This better supports apps where e.g.
  `Beta` and `Production` environments share a database, but should display distinct banners.
* Added support for the `caseSensitive` flag in log filtering endpoint.

### 🐞 Bug Fixes

* Fixed a regression preventing the culling of snapshots in the memory monitoring service.

## 16.1.0 - 2023-04-14

* Enhanced `MemoryMonitoringService`.
    * Produces more appropriate usage metric (used/max).
    * Produces GC statistics.
    * Added support for taking a heap dump.

## 16.0.1 - 2023-03-29

### 🐞 Bug Fixes

* Fixed a regression with 404 errors being incorrectly handled and not serialized as JSON.

## 16.0.0 - 2023-03-24

### 🎁 New Features

* `EmailService.sendEmail()` now supports the `attachments` argument, for attaching one or more
  files to the email.
* A new `xhActivityTrackingConfig` soft-configuration entry will be automatically created to control
  the behavior of built-in Activity Tracking (via `TrackService`).
    * Most notably, the size of any `data` objects included with track log entries will be
      constrained by this config, primarily to constrain memory usage when querying and serializing
      large numbers of log entries for the Admin Console.
    * Any track requests with data objects exceeding this length will be persisted, but without the
      requested data.

### 💥 Breaking Changes

* Removed support for "local" preferences - any existing prefs previously marked as local will now
  work like all others, with their values persisted on the server.
    * Apps upgrading to this Core release should simultaneously upgrade to Hoist React v56, which
      will automatically post any existing local preference *values* to the server.
    * Alternatively, update client-side code to use browser local storage for persisting user state
      that should remain tightly bound to a particular computer.
    * Update the schema to set `xh_preference` table's `local` column to allow nulls. If this is not
      done, a Hibernate error (`local` column cannot be null) will be thrown when an admin tries to
      add a new preference to the app.
        ```sql
        alter table xh_preference alter column local bit null
        ```
    * Once they are sure no rollback is needed, apps can safely delete the `xh_preference` table's
      `local` column.
      ```sql
      alter table xh_preference drop column local
      ```

* Grails has been updated to `5.3.2`. While this change did not itself introduce any breaking
  changes, applications should update their Grails version within `gradle.properties` to match.

### 🐞 Bug Fixes

* Client Error timestamps will now correctly reflect the exact time the error was received on the
  server rather than the time the error was bulk processed by the server.

### 📚 Libraries

* grails `5.2.1 → 5.3.2`

## 15.0.0 - 2022-12-5

### 🎁 New Features

Version 15 includes changes to support more flexible logging of structured data:

* The bulk of Hoist conventions around log formatting have been moved from `LogSupport` to a new log
  converter - `LogSupportConverter`. This allows applications to more easily and fully customize
  their log formats by specifying custom converters.
* `LogSupport` should still be the main entry point for most application logging. This class
  provides the support for enhanced meta data-handling as well as some important APIs - e.g.
  `withDebug()` and `withInfo()`.
* Applications are now encouraged to provide `LogSupport` methods with data in `Map` form. Provided
  converters will serialize these maps as appropriate for target logs.
* Hoist's `LogSupportConverter` is intended for easy reading by humans, allows specifying keys that
  should disappear in the final output with an `_` prefix. This is useful for keys that are obvious,
  e.g. `[_status: 'completed', rows: 100]` logs as `'completed' | rows=100`.
* Alternatively, applications may now specify custom converters that preserve all keys and are more
  appropriate for automatic processing (e.g. splunk). An example of such a converter is
  `CustomLogSupportConverter` which can be found in
  the [Toolbox project](https://github.com/xh/toolbox).
* By default, Hoist now also logs the time in millis when a log message occurred.

## 14.4.2 - 2022-11-14

### ⚙️ Technical

* Improved the signatures of `LogSupport` methods `withInfo` (and similar) to pass through the
  return type of their closure argument.

## 14.4.1 - 2022-10-24

### 🐞 Bug Fixes

* Allowed database connection info to be viewed by users with `HOIST_ADMIN_READER` role and higher.

## 14.4.0 - 2022-10-19

### 🎁 New Features

* The Hoist Admin Console is now accessible in a read-only capacity to users assigned the new
  `HOIST_ADMIN_READER` role.
* The pre-existing `HOIST_ADMIN` role inherits this new role, and is still required to take any
  actions that modify data.
* Requires `hoist-react >= 53.0` for client-side support of this new readonly role.

## 14.3.1 - 2022-10-10

### ⚙️ Technical

* Status monitor now prepends its generated message to any more specific message provided by
  app-level status check code when the result is ERROR, FAIL, or WARN. Previously any app-specific
  messages were overridden entirely.

### 🐞 Bug Fixes

* Corrected type specified for `notFoundValue` arg in `ConfigService.getLong()` and `getDouble()`
  method signatures.

## 14.3.0 - 2022-09-23

* Excel exports now support per-cell data types and long values for `int` types.

## 14.2.1 - 2022-09-06

### 🐞 Bug Fixes

* Fixed minor regression in client error emails.

## 14.2.0 - 2022-08-19

* Activity tracking enhancements. Tracking can now be done without the context of a web request and
  an explicit specification of a username is allowed.

## 14.1.2 - 2022-08-05

### ⚙️ Technical

* Relaxed character limit on subject length for emails sent via `emailService` from `70` to `255`.

## 14.1.1 - 2022-08-03

### ⚙️ Technical

* Reverted groovy version to `3.0.9` to support java/groovy compilation.

### 📚 Libraries

* groovy `3.0.11 → 3.0.9`

## 14.1.0 - 2022-07-29

⚠ Note - applications should add `logback.version=1.2.7` as a new line to their `gradle.properties`
file to fix logback on a version that remains compatible with Hoist's Groovy-based configuration.

### ⚙️ Technical

* `PrefService.getClientConfig()` has been optimized to reduce the number of database calls.
  Previously one select was issued per non-local preference when the second-level query cache was
  cold for a given user. Now only a single select is required.
* `DateTimeUtils` app/server timezone conversion utils default to current day/date if called without
  arguments.
* Standard JSON serialization/deserialization of newer Java date classes added with registration of
  the JSR310 module.
* `LogSupport` methods `withInfo`, `withDebug`, and  `withTrace` will now output a pre-work "
  Starting" message whenever logging is at level 'debug' or above. Previously level 'trace' was
  required.
* Added further logging to `MemoryMonitoringService`.

### 📚 Libraries

* grails `5.1.1 → 5.2.1`
* groovy `3.0.9 → 3.0.11`
* gorm `7.1.2 → 7.3.2`
* hibernate `5.6.3 → 5.6.10`
* org.grails.plugins:hibernate `7.2.0 → 7.3.0`
* httpclient `5.1.2` → `5.1.3`

[Commit Log](https://github.com/xh/hoist-core/compare/v14.0.0..v14.1.0)

## 14.0.0 - 2022-07-12

### 🎁 New Features

* New method on `BaseController` `runAsync` provides support for asynchronous controllers.

### 🐞 Bug Fixes

* Fixed exporting to Excel file erroneously coercing certain strings (like "1e10") into numbers.

### 💥 Breaking Changes

* Requires `hoist-react >= 50.0`. Exporting to Excel defaults to using column FieldType.

[Commit Log](https://github.com/xh/hoist-core/compare/v13.2.2..v14.0.0)

## 13.2.2 - 2022-06-14

### 🐞 Bug Fixes

* Fixed a bug with JSON Blob diffing.

[Commit Log](https://github.com/xh/hoist-core/compare/v13.2.1...v13.2.2)

## 13.2.1 - 2022-05-27

### 🐞 Bug Fixes

* Fixed a bug with impersonation not ending cleanly, causing the ex-impersonator's session to break
  upon server restart.
* Fixed a bug in implementation of `clearCachesConfigs`.

[Commit Log](https://github.com/xh/hoist-core/compare/v13.2.0...v13.2.1)

## 13.2.0 - 2022-04-28

### 🎁 New Features

* Admin log file listing includes size and last modified date, visible with optional upgrade to
  `hoist-react >= 48.0`.

[Commit Log](https://github.com/xh/hoist-core/compare/v13.1.0...v13.2.0)

## 13.1.0 - 2022-02-03

### ⚙️ Technical

* Added support for reporting configuration state of Web Sockets.
* New property `Utils.appPackage` for DRY configuration.

### 🐞 Bug Fixes

* Fixed regressions in Excel exports and logging due to changes in Groovy `list()` API.

[Commit Log](https://github.com/xh/hoist-core/compare/v13.0.6...v13.1.0)

## 13.0.6 - 2022-01-13

### ⚙️ Technical

* `LocalDate`s are now serialized in the more fully ISO standard "YYYY-MM-DD" format, rather than
  "YYYYMMDD". Note that this is consistent with similar changes to `LocalDate` serialization in
  Hoist React v46.
* Although this format will be accepted client-side by `hoist-react >= 45.0`, apps that are parsing
  these strings directly on the client may need to be updated accordingly.

### 🐞 Bug Fixes

* Fixed regressions in `JsonBlobService` / `AlertBannerService`.

[Commit Log](https://github.com/xh/hoist-core/compare/v13.0.5...v13.0.6)

## 13.0.5 - 2022-01-11

This version includes a major upgrade of several underlying libraries, especially grails (5.1),
spring (5.3), spring-boot (2.6), groovy (3.0), and gradle (7.3). With this version, Hoist can now be
run on Java versions 11 - 17. We have also cleaned up and enhanced some core APIs around Exception
Handling, JSON parsing and configuration.

Please see
the [Grails5 Toolbox update commit](https://github.com/xh/toolbox/commit/2e75cb44f5c600384334406724bb63e3abc98dcc)
for the application-level changes to core configuration files and dependencies.

### 💥 Breaking Changes

* The trait `AsyncSupport` with its single method `asyncTask` has been removed. Use the equivalent
  method `task` from `grails.async.Promises` instead.
* The method `subscribeWithSession` on `BaseService` has been removed. Use `subscribe` instead.
* Application Tomcat Dockerfiles must be updated to use a new `xh-tomcat` base image on JDK 11/17.
* Groovy Language:  `list` methods changed:
    * `push()` now prepends an item to the start of the List. To append to the end, use `add()`.
    * `pop()` now removes the first item from the List. To remove the last item, use `removeLast()`.

### ⚙️ Technical

* This release upgrades the major version of grails from 3.3.9 to 5.1. This major release includes
  the following upgrades of related libraries:
    * spring boot `1.x → 2.6`
    * groovy `2.4 → 3.0`
    * gradle `4.10 → 7.3`
    * gorm `6.1 → 7.1`
    * hibernate `5.1 → 5.6`
    * org.grails.plugins:mail `2.0 → 3.0`
    * apache poi  `3.1` → `4.1`
* Default application configuration is now better bundled within hoist-core. See new classes
  `ApplicationConfig`, `LogbackConfig`, and `RuntimeConfig`. Please consult the grails docs as well
  as the Toolbox update linked above for more information on required changes to config and
  dependency files.
* Options for hot reloading have changed, as `spring-loaded` is now longer supported for java
  versions > jdk 8. As such, options for hot reloading of individual classes are more limited, and
  may require additional tools such as JRebel. See the grails upgrade guide for more info.
* Applications will be required to add the `@Transactional` or `@ReadOnly` annotations to service
  and controller methods that update data or read data from Hibernate/GORM.
* HttpClient has been upgraded from `4.5 → 5.1`. Package names have changed, and applications using
  this API (e.g. with `JSONClient`) will need to update their imports statements to reflect the new
  locations @ `org.apache.hc.client5.http` and `org.apache.hc.core5.http`. See Toolbox for examples.
* WebSocket Support has been simplified. To enable WebSockets, simply set the application config
  `hoist.enableWebSockets = true` in `application.groovy`. This can replace the custom annotation /
  enhancement of the Application class used in earlier versions of Hoist.
* Hoist JSON Validation now uses the same Jackson configuration used by `JSONParser`.
* The optional `withHibernate` argument to `Timer` is obsolete and no longer needed.

[Commit Log](https://github.com/xh/hoist-core/compare/v11.0.3...v13.0.5)

## 11.0.3 - 2021-12-10

### 🐞 Bug Fixes

* Fixed regression in v11 preventing proper display of stacktraces in log.

* [Commit Log](https://github.com/xh/hoist-core/compare/v11.0.2...v13.0.5)

## 11.0.2 - 2021-12-06

### ⚙️ Technical

* Allowed nested lists and arrays in `LogSupport` statements. Improved documentation.

[Commit Log](https://github.com/xh/hoist-core/compare/v11.0.1...v11.0.2)

## 11.0.1 - 2021-12-03

### 🎁 New Features

* Enhanced `LogSupport` to help standardize logging across all Service and Controllers. New
  methods `logInfo`, `logDebug`, `logTrace`, `logWarn`, and `logError` now provide consistent
  formatting of log messages plus log-level aware output of any throwables passed to these methods.
  See LogSupport for more info.

### 💥 Breaking Changes

* The methods `LogSupport.logErrorCompact` and `LogSupport.logDebugCompact` have been removed. Use
  `logError` and `logDebug` instead, passing your `Throwable` as the last argument to these methods.

### 🐞 Bug Fixes

* The `lastUpdatedBy` column found in various Admin grid now tracks the authenticated user's
  username, indicating if an update was made while impersonating a user.
* Fixed bug causing 'Edge' browser to be incorrectly identified.

[Commit Log](https://github.com/xh/hoist-core/compare/v10.1.0...v11.0.1)

## 10.1.0 - 2021-11-03

### 🎁 New Features

* New Admin endpoint to output environment variables and JVM system properties.
    * Take (optional) update to `hoist-react >= 44.1.0` for corresponding Hoist Admin Console UI.

[Commit Log](https://github.com/xh/hoist-core/compare/v10.0.0...v10.1.0)

## 10.0.0 - 2021-10-26

⚠ NOTE - apps *must* update to `hoist-react >= 44.0.0` when taking this hoist-core update.

### 🎁 New Features

* Log Levels now include information on when the custom config was last updated and by whom. Note
  required database modifications in Breaking Changes below.
* Client Error messages are now saved and sent in bulk on a timer. This allows Hoist to bundle
  multiple error reports into a single alert email and generally improves how a potential storm of
  error reports is handled.
* Improved `JsonBlob` editing now supports setting null values for relevant fields.

### 💥 Breaking Changes

* Requires `hoist-react >= 44.0.0` due to changes in `JsonBlobService` APIs and the
  addition of new, dedicated endpoints for Alert Banner management.
* Public methods on `JsonBlobService` have been updated - input parameters have changed in some
  cases, and they now return `JsonBlob` instances (instead of pre-formatted Maps).
* Two new columns should be added to the `xh_log_level` table in your app's database: a datetime
  column and a nullable varchar (50) column. Review and run the SQL below, or an equivalent suitable
  for your app's database. (Note that both columns are marked as nullable to allow the schema change
  to be applied to a database in advance of the upgraded deployment.)

  ```sql
  ALTER TABLE `xh_log_level` ADD `last_updated` DATETIME NULL;
  ALTER TABLE `xh_log_level` ADD`last_updated_by` VARCHAR(50) NULL;
  ```

### ⚙️ Technical

* Dedicated admin endpoints added for Alert Banner management, backed by a new `AlertBannerService`.

[Commit Log](https://github.com/xh/hoist-core/compare/v9.4.0...v10.0.0)

## 9.4.0 - 2021-10-15

### 🎁 New Features

* Log Viewer now supports downloading log files.

[Commit Log](https://github.com/xh/hoist-core/compare/v9.3.1...v9.4.0)

### ⚙️ Technical

* Applications will no longer default to "development" environment in server deployments. A
  recognized environment must be explicitly provided.

## 9.3.2 - 2021-10-01

* `EmailService` now requires an override or filter config before sending any mails in local
  development mode.
* `ClientErrorEmailService` now relays any client URL captured with the error.

[Commit Log](https://github.com/xh/hoist-core/compare/v9.3.1...v9.3.2)

## 9.3.1 - 2021-08-20

* Bootstrap new `xhSizingMode` core preference.

[Commit Log](https://github.com/xh/hoist-core/compare/v9.3.0...v9.3.1)

## 9.3.0 - 2021-08-11

### 🎁 New Features

* Excel cell styles with grouped colors are now cached for re-use, avoiding previously common file
  error that limits Excel tables to 64,000 total styles.
* Client error reports now include the full URL for additional troubleshooting context.
    * ⚠ NOTE - this requires a new, nullable varchar (500) column be added to the xh_client_error
      table in your app's configuration database. Review and run the following SQL, or an equivalent
      suitable for the particular database you are using:

      ```sql
      ALTER TABLE `xh_client_error` ADD COLUMN `url` VARCHAR(500) NULL;
      ```

[Commit Log](https://github.com/xh/hoist-core/compare/v9.2.3...v9.3.0)

## 9.2.3 - 2021-06-24

### ⚙️ Technical

* Parsing of `AppEnvironment` from a string provided via instance config / JVM opts is now
  case-insensitive.

[Commit Log](https://github.com/xh/hoist-core/compare/v9.2.2...v9.2.3)

## 9.2.2 - 2021-06-07

### ⚙️ Technical

* Replaced obsolete jcenter dependency (see https://blog.gradle.org/jcenter-shutdown).

[Commit Log](https://github.com/xh/hoist-core/compare/v9.2.1...v9.2.2)

## 9.2.1 - 2021-04-14

### 🐞 Bug Fixes

* `GridExportImplService` now handles Excel table exports containing no data rows. Previously, the
  Excel file required repair, during which all table and column header formatting was lost.
* Status Monitors no longer evaluate metric-based thresholds if an app-level check implementation
  has already set marked the result with a `FAIL` or `INACTIVE` status, allowing an app to fail or
  dynamically disable a check regardless of its metric.
* Fixed incorrect formatting pattern strings on `DateTimeUtils`.

[Commit Log](https://github.com/xh/hoist-core/compare/v9.2.0...v9.2.1)

## 9.2.0 - 2021-03-25

### 🐞 Bug Fixes

* Restored JSON Serialization of `NaN` and `Infinity` as `null`. This had long been the standard
  Hoist JSON serialization for `Double`s and `Float`s but was regressed in v7.0 with the move to
  Jackson-based JSON serialization.

[Commit Log](https://github.com/xh/hoist-core/compare/v9.1.1...v9.2.0)

## 9.1.1 - 2021-01-27

### ⚙️ Technical

* Improved the tracking / logging of admin impersonation sessions.

[Commit Log](https://github.com/xh/hoist-core/compare/v9.1.0...v9.1.1)

## 9.1.0 - 2020-12-22

### 🎁 New Features

* Built-in logging utils `withDebug`, `withInfo`, `compactErrorLog` and `compactDebugLog` will log
  username when called in the context of a user request.
* New method `IdentityService.getUsername()` for efficient access to username when no additional
  details about current user are needed.

### ⚙️ Technical

* Improved consistency of exception descriptions in logs.
* Removed repeated exception descriptions in logs: `withDebug` and `withInfo` will no longer print
  exception details.
* TrackService will now log to a dedicated daily log file.

[Commit Log](https://github.com/xh/hoist-core/compare/v9.0.0...v9.1.0)

## 9.0.0 - 2020-12-17

### 💥 Breaking Changes

* `LogSupport` API enhancements:
    * `logErrorCompact()` and `logDebugCompact()` now only show stacktraces on `TRACE`
    * `withInfo()` and `withDebug()` now log only once _after_ execution has completed. Raising the
      log level of the relevant class or package to `TRACE` will cause these utils to also log a
      line _before_ execution, as they did before. (As always, log levels can be adjusted
      dynamically at runtime via the Admin Console.)
    * The upgrade to these two utils mean that they **completely replace** `withShortInfo()` and
      `withShortDebug()`, which have both been **removed** as part of this change.
    * Removed additional stacktraces from default logging.

### ⚙️ Technical

* `RoutineException`s are now returned with HttpStatus `400` to client, rather than `500`.

[Commit Log](https://github.com/xh/hoist-core/compare/v8.7.3...v9.0.0)

## 8.7.3 - 2020-12-15

* Default exception logging in `ExceptionRender` will no longer include stacktraces, but will
  instead use `LogSupport.logErrorCompact()`. To see stacktraces for any given logger, set the
  logging level to `DEBUG`.

[Commit Log](https://github.com/xh/hoist-core/compare/v8.7.2...v8.7.3)

## 8.7.2 - 2020-12-15

### 🐞 Bug Fixes

* Fixed bug preventing cleanup of MemoryMonitoringService snapshots.

[Commit Log](https://github.com/xh/hoist-core/compare/v8.7.1...v8.7.2)

## 8.7.1 - 2020-12-11

### ⚙️ Technical

* Made minor enhancements to the `JsonBlobService` API.

### 📚 Libraries

* org.apache.httpcomponents:httpclient `4.5.6 → 4.5.13`

[Commit Log](https://github.com/xh/hoist-core/compare/v8.7.0...v8.7.1)

## 8.7.0 - 2020-12-01

### 🎁 New Features

* Added new `MemoryMonitoringService` to sample and return simple statistics on heap (memory) usage
  from the JVM runtime. Stores a rolling, in-memory history of snapshots on a configurable interval.

### 🔒 Security

* HTML-encode certain user-provided params to XhController endpoints (e.g. track, clientErrors,
  feedback) to sanitize before storing / emailing.

### ⚙️ Technical

* Removed verbose stacktraces appended to the primary app log by the built-in Grails 'StackTrace'
  logger. This logger has now been set to level *OFF* by default. To re-enable these stacktraces,
  raise the log level of this logger in either logback.groovy or dynamically at runtime in the Hoist
  Admin Console.

[Commit Log](https://github.com/xh/hoist-core/compare/v8.6.1...v8.7.0)

## 8.6.1 - 2020-10-28

* `JsonBlobService` - complete support for metadata with additional `meta` property. Requires an
  additional column on blob table, e.g:

  ```sql
  alter table xh_json_blob add meta varchar(max) go
  ```
* Added new `AppEnvironment.TEST` enumeration value.

[Commit Log](https://github.com/xh/hoist-core/compare/v8.6.0...v8.6.1)

## 8.6.0 - 2020-10-25

* `JsonBlobService`: Enhancements to archiving, new columns and new unique key constraint.
    - Apps will need to modify the `xh_json_blob` table with new `archived_date` column and related
      unique constraint. SAMPLE migration SQL below:

      ```sql
      alter table xh_json_blob add archived_date bigint not null go
      alter table xh_json_blob drop column archived go
      alter table xh_json_blob add constraint idx_xh_json_blob_unique_key unique (archived_date, type, owner, name)
      ```

    - Apps should update to `hoist-react >= 36.6.0`.

[Commit Log](https://github.com/xh/hoist-core/compare/v8.5.0...v8.6.0)

## 8.5.0 - 2020-10-07

* `JsonBlobService`: Use more scalable token-based access; support archiving. Requires additional
  columns on blob table, e.g:

  ```sql
  alter table xh_json_blob add token varchar(255) not null go
  alter table xh_json_blob add archived boolean default false go
  ```

  Note that the `archived` column is dropped in subsequent versions, and thus need not be added
  unless you are using 8.5.0 specifically.

[Commit Log](https://github.com/xh/hoist-core/compare/v8.4.0...v8.5.0)

## 8.4.0 - 2020-09-25

* `JsonBlobService`: Security enhancements and finalization of API.
* Server Support for Bulk editing of Configs and Preferences.

[Commit Log](https://github.com/xh/hoist-core/compare/v8.3.0...v8.4.0)

## 8.3.0 - 2020-09-21

⚠ NOTE - apps should update to `hoist-react >= 36.1.0` when taking this hoist-core update. This is
required to support the updates to Admin Activity and Client Error tracking described below.

### 🎁 New Features

* Added support for storing and retrieving `JsonBlob`s - chunks of arbitrary JSON data used by the
  corresponding `JsonBlobService` introduced in hoist-react v36.1.0.

### 🐞 Bug Fixes

* Improved time zone handling in the Admin Console "Activity Tracking" and "Client Errors" tabs.
    * Users will now see consistent bucketing of activity into an "App Day" that corresponds to the
      LocalDate when the event occurred in the application's timezone.
    * This day will be reported consistently regardless of the time zones of the local browser or
      deployment server.

[Commit Log](https://github.com/xh/hoist-core/compare/v8.2.0...v8.3.0)

## 8.2.0 - 2020-09-04

### 🎁 New Features

* Added new `RoutineRuntimeException`.

### 🐞 Bug Fixes

* Pref and Config Differ now record the admin user applying any changes via these tools.
* Fixed bug with monitoring when monitor script times out.

### ⚙️ Technical

* Specify default DB indices on a small number of bundled domain classes.

[Commit Log](https://github.com/xh/hoist-core/compare/v8.1.0...v8.2.0)

## 8.1.0 - 2020-07-16

### 🎁 New Features

* Added support for Preference Diffing in the Hoist React Admin console.

[Commit Log](https://github.com/xh/hoist-core/compare/v8.0.1...v8.1.0)

## 8.0.1 - 2020-06-29

### 🐞 Bug Fixes

* Fixed minor regression to reporting of hoist-core version.

[Commit Log](https://github.com/xh/hoist-core/compare/v8.0.0...v8.0.1)

## 8.0.0 - 2020-06-29

### ⚖️ Licensing Change

As of this release, Hoist is [now licensed](LICENSE.md) under the popular and permissive
[Apache 2.0 open source license](https://www.apache.org/licenses/LICENSE-2.0). Previously, Hoist was
"source available" via our public GitHub repository but still covered by a proprietary license.

We are making this change to align Hoist's licensing with our ongoing commitment to openness,
transparency and ease-of-use, and to clarify and emphasize the suitability of Hoist for use within a
wide variety of enterprise software projects. For any questions regarding this change, please
[contact us](https://xh.io/).

### 🎁 New Features

* Added support for `appTimeZone` and `serverTimeZone` in `EnvironmentService`.
* Added support for eliding long strings: `StringUtils.elide()`.
* Added support for the enhanced Admin Activity Tracking tab shipping in hoist-react v35.

[Commit Log](https://github.com/xh/hoist-core/compare/v7.0.1...v8.0.0)

## 7.0.1 - 2020-06-04

### ⚙ Technical

* Improved formatting of monitoring and error emails.
* Added bootstrapping of the `xhEnableMonitoring` config.
* Added Grails Quartz plugin (v2.0.13).

### 🐞 Bug Fixes

* Fixed a regression to TrackService, preventing persisting lists in the `data` property.

[Commit Log](https://github.com/xh/hoist-core/compare/v7.0.0...v7.0.1)

## 7.0.0 - 2020-05-08

### 🎁 New Features

* Exception Handling has been improved in the newly enhanced `exceptionRenderer` bean. This bean
  will catch uncaught exceptions from all Controllers and Timers and has been newly configured to
  limit the logging of unnecessary stack traces.

* New exception classes for `HttpException` and `ExternalHttpException` have been added.

* JSON parsing in Hoist has been reworked to simplify and standardize based on the high-performance
  Jackson library. (https://github.com/FasterXML/jackson). Benchmarking shows a speedup in parsing
  times of 10x to 20x over the `grails.converter.JSON` library currently used by Hoist. In
  particular, this change includes:
    * A new `JSONParser` API in the `io.xh.hoist.json` package that provides JSON parsing of text
      and input streams. This API is designed to be symmetrical with the existing `JSONFormatter.`
    * All core hoist classes now rely on the API above. Of special note are `JSONClient`, and
      `RestController`.
    * Cleanups to the APIs for `JSONClient`, `ConfigService`, and `PrefService`. These methods now
      return java object representations using the standard java `Map` and `List` interfaces rather
      than the confusing `JSONObject`, `JSONArray` and `JSONElement` objects.

### 🎁 Breaking Changes

* The `getJSONObject()`, `getJSONArray()`, and `getJSON()` methods on `ConfigService` and
  `PrefService` have been replaced with `getMap()` and `getList()`.
* The `executeAsJSONObject()` and `executeAsJSONArray()` methods on `JSONClient` have been replaced
  with `executeAsMap()` and `executeAsList()`.
* The method `RestController.preprocessSubmit()` now takes a `Map` as its single input, rather than
  a `JSONObject`.

[Commit Log](https://github.com/xh/hoist-core/compare/v6.7.0...v7.0.0)

## 6.7.0 - 2020-04-22

### 💥 Breaking Changes

* `Timer.delay` now expects either a millisecond value, or a boolean. It no longer will take a
  string/closure and `Timer.delayUnits` has been removed. This has been changed to enhance the
  functionality and make it consistent with its client-side counterpart in hoist-react.

[Commit Log](https://github.com/xh/hoist-core/compare/v6.6.0...v6.7.0)

## 6.6.0 - 2020-03-27

### 🎁 New Features

* New `xhEnableLogViewer` config available to fully disable the log viewer built into the Admin
  console. Intended for scenarios where the UI server logs are not material/helpful, or potentially
  for cases where they are too chatty/large to be effectively viewed in the Admin UI.

[Commit Log](https://github.com/xh/hoist-core/compare/v6.5.0...v6.6.0)

## 6.5.0 - 2020-03-16

### 🎁 New Features

* Added support for setting custom logging layouts. Applications can use this to further customize
  built-in Hoist logging, including changing it to use alternative file formats such as JSON.
* Added enhanced documentation and an example of how to configure logging in Hoist.

[Commit Log](https://github.com/xh/hoist-core/compare/v6.4.4...v6.5.0)

## 6.4.4 - 2020-03-05

### 🐞 Bug Fixes

* Fixed issue where attempting to read very large log files would overly stress server processor and
  memory resources. [#115](https://github.com/xh/hoist-core/issues/115)

### ⚙️ Technical

* Added ability to configure WebSocketService resource limits using soft configuration.
* Note intermediate builds 6.4.2/6.4.3 not for use.

[Commit Log](https://github.com/xh/hoist-core/compare/v6.4.1...v6.4.4)

## 6.4.1 - 2020-02-29

### 🐞 Bug Fixes

* Fixed an issue where GORM validation exceptions would trigger MethodNotFoundException.

### ⚙️ Technical

* Switched to using [nanoJson](https://github.com/mmastrac/nanojson) for JSON validation, which
  ensures stricter adherence to the JSON spec.

[Commit Log](https://github.com/xh/hoist-core/compare/v6.4.0...v6.4.1)

## 6.4.0 - 2020-01-21

### 🎁 New Features

* Added a new `xhEnableImpersonation` config for enabling or disabling impersonation app-wide. Note
  that this config will be defaulted to false if not yet defined - set to true after upgrade to
  continue supporting impersonation for your application.
* The `xhMonitorConfig` config supports a new property `monitorTimeoutSecs` to control the max
  runtime for any individual monitor check.
* Any `appBuild` tag is now included in the output of `xh/version`, allowing for client-side version
  checking to take the particular build into account when running on a SNAPSHOT.

### ⚙️ Technical

* All exceptions are now rendered as JSON. HTML exception rendering is no longer supported.
* Exceptions in GORM validation will now be treated as routine and will not be logged.
  ([#95](https://github.com/xh/hoist-core/issues/95))
* GORM validation exceptions are now handled by `BaseController` rather than `RestController`, so
  all endpoints will be handled consistently. ([#68](https://github.com/xh/hoist-core/issues/68))

[Commit Log](https://github.com/xh/hoist-core/compare/v6.3.1...v6.4.0)

## 6.3.1 - 2019-11-12

### 🐞 Bug Fixes

* JSON preferences accept any valid `JSONElement` for their value, not just a `JSONObject`.
* Default `TrackLog.severity` to `INFO` vs. non-standard `OK`.
* Bootstrapped `xhEmailSupport` config now properly `clientVisible`.

[Commit Log](https://github.com/xh/hoist-core/compare/v6.3.0...v6.3.1)

## 6.3.0 - 2019-09-04

### 🎁 New Features

* Grid exports to Excel now support setting an export format on a per-cell basis. Requires an
  updated Hoist React build for client-side support, but is backwards compatible with existing API.

### ⚙️ Technical

* `JSONClient` can be constructed without providing a configured `ClosableHttpClient`. A default
  client will be created and used.
* When pointed to a directory, `InstanceConfigUtils` will first check to see if it contains a file
  named `[appCode].yml` and, if so, will load configs from that single file and return. Otherwise,
  individual files within that directory will be loaded as key/value pairs, as they were previously.
  This allows a single `-Dio.xh.hoist.instanceConfigFile` value to be baked into a container build
  and resolve to either single-file or directory-mode configs based on the deployment environment.

[Commit Log](https://github.com/xh/hoist-core/compare/v6.2.0...v6.3.0)

## 6.2.0 - 2019-08-13

### 🎁 New Features

* The `Timer` class has been enhanced to support intervals as low as 500ms. Previously, `Timer` had
  a minimum interval of 2 seconds.

[Commit Log](https://github.com/xh/hoist-core/compare/v6.1.0...v6.2.0)

## 6.1.0 - 2019-07-31

### 🎁 New Features

* **WebSocket support** has been added in the form of `WebSocketService`. The new service maintains
  and provides send/receive functionality to connected Hoist client apps, each associated with a
  unique channel identifier.
    * ⚠ **Note** this change requires that applications specify a new dependency in their
      `build.gradle` file on `compile "org.springframework:spring-websocket"`. If missing, apps will
      throw an exception on startup related to a failure instantiating `WebSocketService`. Apps
      should *not* need to make any changes to their own code / services aside from this new dep.
    * This service and its related endpoints integrate with client-side websocket support and admin
      tools added to Hoist React v26.
    * As per the included class-level documentation, applications must update their
      Application.groovy file to expose an endpoint for connections and wire up a
      `HoistWebSocketHandler` to relay connection events to the new service.

### 🐞 Bug Fixes

* Dedicated Jackson JSON serializer added for Groovy `GString` objects - outputs `toString()` as
  expected vs. obscure/unwanted object representation (#87).

[Commit Log](https://github.com/xh/hoist-core/compare/v6.0.2...v6.1.0)

## 6.0.2 - 2019-07-24

### 🐞 Bug Fixes

* Grid exports will no longer fail if any values fail to parse as per the specified data type.
  Previously a single unexpected value could spoil the export - now they will be passed through
  as-is to the generated worksheet.

[Commit Log](https://github.com/xh/hoist-core/compare/v6.0.1...v6.0.2)

## 6.0.1 - 2019-07-19

### 🐞 Bug Fixes

* Ensured JSON is rendered with `charset=UTF-8` vs. an unexpected ISO fallback we started getting
  once we stopped using the built-in Grails JSON converter in favor of rendering the String output
  from Jackson . Fixes issue with unicode characters getting munged in JSON responses.

[Commit Log](https://github.com/xh/hoist-core/compare/v6.0.0...v6.0.1)

## 6.0.0 - 2019-07-10

### 🎁 New Features

* A `RoutineException` interface has been added. Implement this interface to mark any exception that
  is a part of normal operations and should not necessarily be logged on the server as an error.
* The `DataNotAvailableException` has been added. This class implements `RoutineException` and is
  intended to be thrown when requested data is not currently available due to normal, expected
  business conditions (e.g. the business day has just rolled and new data is not yet ready).
* The [Jackson library](https://github.com/FasterXML/jackson) is now used for JSON Serialization.
  This provides a faster, more standardized approach to rendering JSON. Groovy Traits are also no
  longer used for Hoist's Cached JSON support, improving the ability to use this feature with Java.
* Added `/ping` endpoint for trivial server up / connectivity checks.

### 💥 Breaking Changes

* The `cacheJSON()` method on JSONFormat is no longer available for specifying cached JSON
  serialization. Extend the `JSONFormatCached` class instead.

[Commit Log](https://github.com/xh/hoist-core/compare/v5.5.5...v6.0.0)

## 5.5.5 - 2019-07-06

### ⚙️ Technical

* New default pref `xhShowVersionBar`, remove deco'd pref `xhForceEnvironmentFooter`.

[Commit Log](https://github.com/xh/hoist-core/compare/v5.5.4...v5.5.5)

## 5.5.4 - 2019-06-24

### ⚙️ Technical

* New default config + preference definitions added in Bootstrap to support client-side
  AutoRefreshService.
* Memory/processors available to JVM logged at startup.

[Commit Log](https://github.com/xh/hoist-core/compare/v5.5.3...v5.5.4)

## 5.5.3 - 2019-04-16

### ⚙️ Technical

* Throw new `SessionMismatchException` when client provides a `clientUsername` to /xh endpoints that
  does not match the current session user. (The dedicated exception class is new, not the behavior.)

[Commit Log](https://github.com/xh/hoist-core/compare/v5.5.2...v5.5.3)

## 5.5.2 - 2019-03-06

### ⚙️ Technical

* Admin endpoint to run log archiving routine on demand.

[Commit Log](https://github.com/xh/hoist-core/compare/v5.5.1...v5.5.2)

## 5.5.1 - 2019-01-30

### 🐞 Bug Fixes

* Further hardened the admin log viewer endpoint, ensuring it is completely wrapped in try/catch to avoid
  throwing repeated stack traces if supplied incorrect parameters.

[Commit Log](https://github.com/xh/hoist-core/compare/v5.5.0...v5.5.1)

## 5.5.0 - 2019-01-24

### ⚙️ Technical

* Monitors will now log all activity to a daily dedicated log of the form `[appName]-monitor.log`.
  This behavior can be controlled with the option `writeToMonitorLog` in the `xhMonitorConfig`
  block.

[Commit Log](https://github.com/xh/hoist-core/compare/v5.4.2...v5.5.0)

## 5.4.2 - 2019-01-14

### ⚙️ Technical

* Activity tracking logs are now written to the database by default, even in local development mode.
  An optional `disableTrackLog` instance config value is now available to prevent them from being
  persisted (in any environment).

### 🐞 Bug Fixes

* Corrected auto-defaulted required config for the log file archive directory path.
* Stopped evaluating thresholds for Status Monitor results that do not produce a metric.

[Commit Log](https://github.com/xh/hoist-core/compare/v5.4.1...v5.4.2)

## 5.4.1 - 2018-12-31

### 🐞 Bug Fixes

* Track log entries are now written correctly when an admin starts/stops impersonation.
* InstanceConfigUtils will warn via stdout if a config file is not found or cannot be parsed.

[Commit Log](https://github.com/xh/hoist-core/compare/v5.4.0...v5.4.1)

## 5.4.0 - 2018-12-18

### ⚙️ Technical

* Environment information now includes details on the primary database connection, including the
  JDBC connection string, user, and dbCreate setting. Note this additional info is only returned
  when the requesting user is a Hoist Admin (and is intended for display in the admin JS client).
* Added `AppEnvironment` enums for UAT and BCP.

[Commit Log](https://github.com/xh/hoist-core/compare/v5.3.1...v5.4.0)

## v5.3.1 - 2018-12-17

### 📚 Libraries

* Grails `3.3.8 → 3.3.9`
* GORM `6.1.10 → 6.1.11`
* Apache HttpClient `4.5.3 → 4.5.6`

[Commit Log](https://github.com/xh/hoist-core/compare/v5.3.0...v5.3.1)

## v5.3.0 - 2018-11-14

### ⚙️ Technical

* AppConfigs and Preferences now serialize their values / defaultValues with appropriate types in
  their formatForJSON serializations. (Previously values were all serialized as strings.) This
  allows for more direct binding with admin editor form controls of the appropriate type, and
  generally centralizes their serialization in a more consistent way.

[Commit Log](https://github.com/xh/hoist-core/compare/v5.2.0...v5.3.0)

## v5.2.0

### ⚙️ Technical

* Processing of uploaded grid data for Excel export modified to handle even larger export sets. ⚠️
  Note requires client-side toolkit updates (>= v16 for Hoist React).

[Commit Log](https://github.com/xh/hoist-core/compare/v5.1.0...v5.2.0)

## v5.1.0

### 🎁 New Features

* `InstanceConfigUtils` can now read bootstrap configuration values from a directory of files, each
  containing a single config, in addition to the previous support for yaml files. This supports
  reading low-level configuration from Docker/Kubernetes configs and secrets, which are mounted to
  the container filesystem as a directory.

### 🐞 Bug Fixes

* An admin client that happens to be polling for a non-existent log file (e.g. one that has just
  been archived) will no longer spam the logs with stack traces.

[Commit Log](https://github.com/xh/hoist-core/compare/v5.0.4...v5.1.0)

## v5.0.4

### 🐞 Bug Fixes

* Avoided the use of (sometimes) reserved SQL word `level` in the `LogLevel` config object. Remapped
  to `log_level` column.

⚠️ Note that this will require a schema update if Grails is not configured to do so automatically,
and will result in existing overrides having a null level (which is supported and means "no
override").

[Commit Log](https://github.com/xh/hoist-core/compare/release-5.0.3...v5.0.4)

## v5.0.3

### 💥 Breaking Changes

**This release includes several core API changes to how users and their roles (permissions) are
loaded.** (Note that the breaking changes below will typically be handled by updates to a custom
enterprise plugin and not require individual app changes.)

* Applications (or enterprise plugins) must implement a new `RoleService` extending from
  `BaseRoleService` to provide a map of users to their app-specific roles. Roles continue to be
  modelled as simple strings for use both on server and client.
* The `HoistUser` superclass no longer holds / caches its roles directly, but instead calls into the
  new required `RoleService` dynamically when asked.
* Boilerplate around auth whitelists and resources has been better consolidated into the plugin,
  helping to clean up some repeated application-level `AuthenticationService` code.
* Hoist implementation endpoints have moved from `/hoistImpl/ → /xh/` for brevity / clarity.
  Client-side plugins will be updated to use this new path. The implementation APIs used to
  login/logout and confirm auth / roles have changed, but again are handled by Hoist client plugin
  updates and do not require application-level changes.

[Commit Log](https://github.com/xh/hoist-core/compare/release-4.3.0...release-5.0.3)

## v4.3.0

### 🎁 New Features

* Server-side Excel export supports `LONG_TEXT` format with wrapped multi-line cells.

### 🐞 Bug Fixes

* Objects extending `JSONFormat` with `cacheJSON` enabled can be rendered at the top-level of a
  return.

[Commit Log](https://github.com/xh/hoist-core/compare/release-4.2.1...release-4.3.0)

## v4.2.1

* Added support for `activeOnly` argument to `UserAdminController` - required for xh/hoist-react#567.

[Commit Log](https://github.com/xh/hoist-core/compare/release-4.2.0...release-4.2.1)

## v4.2.0

### 🎁 New Features

* Added support for PUT, PATCH, DELETE to BaseProxyService.

[Commit Log](https://github.com/xh/hoist-core/compare/release-4.1.0...release-4.2.0)

## v4.1.0

### 📚 Libraries

* Grails `3.3.5 → 3.3.8`

[Commit Log](https://github.com/xh/hoist-core/compare/release-4.0.0...release-4.1.0)

## v4.0.0

### 💥 Breaking Changes

* Relevant `HoistImplController` endpoints now require a `clientUsername` param to ensure the client
  and server are in sync re. the currently active user. This resolves edge-case bugs around
  impersonation and preference, dashboard changes flushing changes on unload to the wrong
  server-side user. (#46)

[Commit Log](https://github.com/xh/hoist-core/compare/release-3.1.2...release-4.0.0)

## v3.1.2

### 🐞 Bug Fixes

* The `xhEmailDefaultDomain` config no longer needs a leading (and confusing) `@` - EmailService
  will prepend this automatically.
    * ⚠️ Note app-level configs with a leading `@` in place will need to be adjusted. (#43)

[Commit Log](https://github.com/xh/hoist-core/compare/release-3.1.1...release-3.1.2)

## v3.1.1

### 🐞 Bug Fixes

+ IdentityService.getUser () should not throw when called outside context of a request - just return
  null. Important when e.g. looking for a username within service calls that might be triggered by a
  controller-based web request or a timer-based thread. 4130a9add8dd8ba22376ea69cfa3a3d095bdf6b0

[Commit Log](https://github.com/xh/hoist-core/compare/release-3.1.0...release-3.1.1)

## v3.1.0

### 🎁 New Features

* Group field added to Preferences for better organization and consistency with AppConfigs.<br><br>
  ⚠️ **Note** schema update required:

```sql
--MySQL
ALTER TABLE xh_preference
    ADD group_name VARCHAR(255);
UPDATE xh_preference
SET group_name = 'Default'
WHERE group_name IS NULL;
ALTER TABLE xh_preference MODIFY group_name VARCHAR (255) NOT NULL;
```

```sql
--SQL Server
ALTER TABLE xh_preference
    ADD group_name VARCHAR(255);
UPDATE xh_preference
SET group_name = 'Default'
WHERE group_name IS NULL;
ALTER TABLE xh_preference ALTER COLUMN group_name varchar(255) NOT NULL
```

* ClientError tracking gets a `userAlerted` flag to record whether or not the user was shown a
  pop-up dialog (vs. an error being reported quietly in the background).<br><br> ⚠️ **Note** schema
  update required:

```sql
-- SQL Server
ALTER TABLE xh_client_error
    ADD user_alerted bit NOT NULL DEFAULT 0
-- MySQL
ALTER TABLE xh_client_error
    ADD user_alerted bit(1) NOT NULL DEFAULT 0
```

### 🐞 Bug Fixes

* Fixed log archiving for apps with a dash or underscore in their appCode.

## v.3.0.4

### 🐞 Bug Fixes

* Removed plugin grails-x-frame-options-plugin. It will be put into the hoist-sencha project. It is
  only needed in hoist-sencha apps. Hoist-react apps will get this header set by nginx.

## v.3.0.3

### 🎁 New Features

* Added plugin
  [grails-x-frame-options-plugin](https://github.com/mrhaki/grails-x-frame-options-plugin)
* This prevents XSS attacks by setting by default the most strict header setting `X-Frame-Options:
  DENY` on all responses from the grails server. You can relax this strict setting to `SAMEORIGIN`
  (and will probably want to) by adding `plugin.xframeoptions.sameOrigin = true` inside the grails
  clause of your application.groovy file (see piq-react for example).

## v3.0.2

### 📚 Libraries

* Gradle wrapper `4.8`

## v3.0.1

### 🎁 New Features

* Updated the following libraries:

```
grailsVersion=3.3.1 → 3.3.5
grailsAsyncVersion=3.3.1 → 3.3.2
gormVersion=6.1.7.RELEASE → 6.1.9.RELEASE
```

* Note Grails update fixes support for the pathJar which helps fix long class path issues on
  Windows.
* Default theme is now the 'light' theme.

## v3.0.0

### 💥 Breaking Changes

* This release unwinds the multi environment config concept. See #30 for the corresponding issue.
* To take this update, developers need to also migrate to v5.X.X of hoist-react or v2.X.X of
  hoist-sencha and follow these steps in each environment:

#### Step 1

If you are doing this migration in a lower environment (dev, stage, uat) you may want to keep that
environment's configs. For example, if you are migrating the dev env app to this new code, and there
are configs in the dev_value column that you would like to keep in the dev environment, you first
need to manually copy these values from the dev field to the prod field in the dev admin config UI.

#### Step 2

Turn off your grails server and your webpack server (if applicable). Add a new 'value' column with
allow null, allow null in the old 'prod_value' column, then copy prod_value values over to the new
value column:

##### For MySQL DB:

```
ALTER TABLE `xh_config` ADD `value` LONGTEXT;
ALTER TABLE `xh_config` MODIFY `prod_value` LONGTEXT;
```

##### For MS SQL Server DB:

```
ALTER TABLE xh_config
ADD value varchar(max) NULL
ALTER COLUMN prod_value varchar(max)
```

##### For MySQL DB:

```
UPDATE `xh_config` SET `value` = `prod_value`
```

##### For MS SQL Server DB:

```
UPDATE xh_config SET value = prod_value
```

#### Step 3

Update app code in environment to use hoist-core v3.0.0 and hoist-react v5.X.X or hoist-sencha
v2.0.0.

Remove

```
supportedEnvironments = ['Staging', 'Development']
```

from grails-app/conf/application.groovy in your app. (Note that this line might appear twice - once
near the top if an app has customized and once in the "hoistDefaults" section.)

#### Step 4

Set value to not accept NULL and drop old columns:

##### For MySQL DB:

```
ALTER TABLE `xh_config`
  MODIFY `value` LONGTEXT NOT NULL;

ALTER TABLE `xh_config`
  DROP COLUMN `beta_value`, `stage_value`, `dev_value`, `prod_value`;
```

##### For MS SQL Server DB:

```
ALTER TABLE xh_config
  ALTER COLUMN value varchar(max) NOT NULL

ALTER TABLE xh_config
  DROP COLUMN prod_value, dev_value, stage_value, beta_value

```

### 🎁 New Features

* None

### 🐞 Bug Fixes

* None

## v2.0.0

### 💥 Breaking Changes

* This release includes updates around how the key `appCode` and `appName` identifiers are read from
  application builds and what they represent. See #33 for the corresponding issue. This standardizes
  the meaning of these two identifiers on the client and server, and decouples the server-side
  appCode from the Gradle project name.
* To take this update, applications must ensure their `build.gradle` file populates these variables
  within a grails.build.info file created by Grails itself during the build. See e.g.
  [this commit to the Toolbox app](https://github.com/xh/toolbox/commit/073376eefba37ea0ffec073478bb628be447c77b)
  for an example of this change.
* Apps should audit their use of `Utils.appName` on the server-side and update to `Utils.appCode` if
  they need to continue accessing the shortname variant.

### 🎁 New Features

* None

### 🐞 Bug Fixes

* None

## v1.2.0

### 💥 Breaking Changes

* None

### 🎁 New Features

This release adds support for
[InstanceConfigUtils](https://github.com/xh/hoist-core/blob/1fa43564fb77e11a04dd075d969b300f38252579/src/main/groovy/io/xh/hoist/util/InstanceConfigUtils.groovy)
, a utility for loading configuration properties from an external YAML file once on startup and
exposing them to the application as a map.

* These are intended to be minimal, low-level configs that apply to a particular deployed instance
  of the application and therefore are better sourced from a local file/volume vs. source code,
  JavaOpts, or database-driven ConfigService entries.
* Examples include the AppEnvironment as well as common Bootstrap requirements such as database
  credentials.
* See the class-level doc comment for additional details. Use of InstanceUtils is _not_ required to
  take this release.

### 🐞 Bug Fixes

* Fixed NPE breaking FeedbackService emailing. 8f07caf677dc0ed3a5ae6c8dd99dc59e2ffd8508
* Made LogLevel adjustments synchronous, so they reflect immediately in Admin console UI.
  dc387e885bea14b0443d5e984ccd74238fa6e7b7

------------------------------------------

☎️ info@xh.io | <https://xh.io>
Copyright © 2026 Extremely Heavy Industries Inc.
