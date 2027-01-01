# Activity Tracking

## Overview

Hoist's activity tracking system logs user actions, performance timings, client errors, and
feedback within a running application. Track entries are persisted as `TrackLog` domain objects,
viewable in the Admin Console, and published as cluster-wide events for real-time monitoring.

The system serves several purposes:
- **Usage analytics** — Which features are used, how often, and by whom
- **Performance monitoring** — Elapsed time for key operations
- **Error capture** — Client-side errors reported automatically to the server
- **User feedback** — In-app feedback routed to email
- **Audit logging** — e.g. CRUD operations tracked via `RestController`, config changes, role updates

## Source Files

| File | Location | Role |
|------|----------|------|
| `TrackLog` | `grails-app/domain/io/xh/hoist/track/` | GORM domain — persisted track entries |
| `TrackService` | `grails-app/services/io/xh/hoist/track/` | Primary service — `track()` API, severity filtering |
| `TrackLoggingService` | `grails-app/services/io/xh/hoist/track/` | Log-file output for track entries |
| `TrackSeverity` | `src/main/groovy/io/xh/hoist/track/` | Severity enum — `DEBUG`, `INFO`, `WARN`, `ERROR` |
| `ClientErrorEmailService` | `grails-app/services/io/xh/hoist/track/` | Email notifications for client errors |
| `FeedbackEmailService` | `grails-app/services/io/xh/hoist/track/` | Email routing for user feedback |
| `TrackMetricsService` | `grails-app/services/io/xh/hoist/track/` | Micrometer metrics from track log entries |

## Key Classes

### TrackLog

A GORM domain class representing a single tracked event. Stored in the `xh_track_log` table.

| Property | Type | Description |
|----------|------|-------------|
| `username` | `String` | User who performed the action |
| `impersonating` | `String` | If impersonating, the impersonated username |
| `dateCreated` | `Date` | When the event occurred (set explicitly, not auto-timestamped) |
| `category` | `String` | Grouping category — free-form, app-specific strings. Hoist uses several built-in categories (e.g. `'Default'`, `'Client Error'`, `'Audit'`, `'Feedback'`), but applications can define their own |
| `msg` | `String` | Concise action description (max 255 chars) |
| `data` | `String` | Additional JSON payload (TEXT column) |
| `elapsed` | `Integer` | Duration in milliseconds |
| `severity` | `String` | `DEBUG`, `INFO`, `WARN`, or `ERROR` |
| `correlationId` | `String` | Links related entries across client/server |
| `loadId` | `String` | Client app load identifier |
| `tabId` | `String` | Browser tab identifier |
| `instance` | `String` | Server instance name |
| `clientAppCode` | `String` | Client application identifier |
| `browser` | `String` | Detected browser name/version |
| `device` | `String` | Detected device type |
| `userAgent` | `String` | Raw User-Agent header |
| `appVersion` | `String` | Application version |
| `appEnvironment` | `String` | Runtime environment |
| `url` | `String` | Client URL (max 500 chars) |

The `dateCreated` field is set explicitly by `TrackService` (not auto-timestamped by GORM) to
preserve the actual client-side timestamp of the event.

Database indices exist on `username`, `dateCreated`, `category`, `tabId`, and `clientAppCode` for
efficient querying.

#### Helper Methods

- `getDataAsObject()` — Parse the `data` JSON string to a `Map`
- `getErrorSummary()` — Extract a short error message from client error data
- `getIsClientError()` — `true` if `category == 'Client Error'`

### TrackService

The primary service for recording track entries. Provides the `track()` method used by both
server-side code and client-side submissions.

#### `track()`

The main API for recording a single track entry:

```groovy
trackService.track(
    msg: 'Loaded portfolio',
    category: 'Portfolio',
    elapsed: 1250,
    data: [fundId: 'FUND-001', positionCount: 42]
)
```

Parameters:

| Parameter | Type | Default | Description |
|-----------|------|---------|-------------|
| `msg` | `String` | (required) | Concise description of the action |
| `category` | `String` | `'Default'` | Grouping category |
| `severity` | `Object` | `INFO` | `TrackSeverity` or string |
| `elapsed` | `Long` | `null` | Duration in ms |
| `data` | `Object` | `null` | Additional payload (serialized to JSON) |
| `logData` | `Object` | `null` | Keys from data to include in log output, or `true` to log all. Nested maps log as dotted keys (see below) |
| `correlationId` | `String` | `null` | Links related entries |
| `timestamp` | `Long` | current time | Epoch ms when the event occurred |
| `username` | `String` | current user | User who performed the action. Required outside a request (see [Not handling async contexts](#not-handling-async-contexts)) |
| `impersonating` | `String` | auto | Username of the impersonated user, if any. Set it only outside a request |

The method is intentionally fire-and-forget — it processes entries asynchronously on a background
thread to avoid delaying the calling request.

#### `trackAll(entries)`

Record multiple track entries in a single call. Used by the client-side tracking endpoint to batch
multiple events.

#### Logging Data

By default, tracked `data` is persisted but not written to the log. Set `logData` on the call, or
in `xhActivityTrackingConfig`, to include data values in the log line. This makes them available as
queryable attributes in log aggregation tools. Nested maps are flattened to dotted keys, while
lists and maps nested more than five levels deep are logged as JSON strings. Payloads larger than
`maxDataLength` are not logged, and data keys never overwrite core fields such as user or category:

```groovy
trackService.track(
    msg: 'Loaded app',
    data: [timings: [authenticating: 120, total: 1450], roles: ['APP_READER']],
    logData: ['timings']          // or `true` for all keys, or ['timings.total'] for one value
)
// Logs: ... | timings.authenticating=120 | timings.total=1450
```

#### Processing Pipeline

When `track()` is called:

1. **Check enabled** — If tracking is disabled via config, return immediately.
2. **Rate limiting** — Monitor entry rate; disable persistence if rate exceeds `maxEntriesPerMin`.
3. **Prepare entry** — Enrich with request context (username, browser, instance, etc.).
4. **Background processing** (async):
   a. Create a `TimestampedLogEntry` and write to the application log via `TrackLoggingService`.
   b. Create a `TrackLog` domain object.
   c. If persistence is enabled and severity passes the filter, save to the database.
   d. Publish to the `xhTrackReceived` cluster topic.

#### Severity Filtering

The `xhActivityTrackingConfig` config's `levels` property controls which entries are persisted.
Entries are matched against rules in order — the first matching rule determines the minimum
severity:

```json
"levels": [
    {"username": "noisy.user", "category": "*", "severity": "WARN"},
    {"username": "*", "category": "Client Error", "severity": "DEBUG"}
]
```

In this example:
- Entries from `noisy.user` are only persisted at `WARN` or above.
- `Client Error` entries are always persisted (any severity).
- All other entries fall through to the default `INFO` minimum.

#### Rate Limiting

`TrackService` monitors the rate of incoming entries. If the rate exceeds `maxEntriesPerMin`
(configurable, default 1000), persistence is temporarily disabled to protect the database. Logging
and topic publishing continue. Persistence re-enables automatically after two consecutive
compliant periods.

#### Cluster Event

Hoist publishes tracked entries to the `xhTrackReceived` Hazelcast topic. This includes entries that
it does not persist because of severity filtering, rate limiting, or `disableTrackLog`. There are two
exceptions:

- An entry that fails to save is not published.
- A user comment on a recent client error is merged into the existing entry. Hoist publishes the
  updated entry to `xhClientErrorCommented` instead.

Services can subscribe to `xhTrackReceived` for real-time monitoring:

```groovy
void init() {
    subscribeToTopic(
        topic: 'xhTrackReceived',
        onMessage: { TrackLog tl ->
            if (tl.isClientError) notifyOpsTeam(tl)
        }
    )
}
```

### TrackSeverity

An enum with four levels: `DEBUG`, `INFO`, `WARN`, `ERROR`.

### Client Error and Feedback Emails

Hoist provides two email services that integrate with the tracking system:

#### ClientErrorEmailService

Sends email notifications when client-side errors are tracked. Uses a timer (`processErrors`) that
periodically queries the database for recent `TrackLog` entries with `category == 'Client Error'`.
The timer interval is driven by the `intervalMins` setting in `xhClientErrorConfig`. Multiple
errors discovered in a single interval are summarized into a digest-style email. Email recipients
and formatting are controlled via soft configuration.

#### FeedbackEmailService

Routes user feedback submitted through the hoist-react feedback dialog to email recipients. The
feedback is also tracked as a `TrackLog` entry with category `'Feedback'`.

### Metrics Integration

`TrackMetricsService` subscribes to the `xhTrackReceived` topic on the primary instance and
publishes Micrometer metrics based on client activity. All metrics are tagged with `clientApp`
to distinguish activity from different client applications.

| Metric | Type | Description |
|--------|------|-------------|
| `xh.client.track.messages` | Counter | All track log entries received |
| `xh.client.track.errors` | Counter | Client error entries |
| `xh.client.load.totalTime` | Timer | Total app load elapsed time |
| `xh.client.load.authTime` | Timer | Authentication phase duration |

The load timers record only entries with an `elapsed` value. hoist-react omits `elapsed` when the
page was hidden at any point during load (e.g. opened in a background tab, or switched away from
while loading), and reports `hiddenDuringLoad: true` in the entry data.

See [`metrics.md`](./metrics.md) for full documentation of the metrics infrastructure.

## Configuration

| Config | Type | Description |
|--------|------|-------------|
| `xhActivityTrackingConfig` | `json` | Main tracking config (see below) |
| `xhClientErrorConfig` | `json` | Controls the `ClientErrorEmailService` timer and email behavior (see below) |

### `xhActivityTrackingConfig` Structure

```json
{
  "clientHealthReport": {"intervalMins": -1},
  "enabled": true,
  "levels": [
    {"username": "*", "category": "*", "severity": "INFO"}
  ],
  "logData": false,
  "maxDataLength": 2000,
  "maxElapsedMins": 2,
  "maxElapsedMinsByCategory": {},
  "maxEntriesPerMin": 1000,
  "maxRows": {"default": 10000, "limit": 25000, "options": [1000, 5000, 10000, 25000]}
}
```

| Key | Description |
|-----|-------------|
| `clientHealthReport` | Config for client health report submissions. `intervalMins` controls frequency (`-1` to disable) |
| `enabled` | `true` to enable tracking, `false` to disable completely |
| `levels` | Severity filtering rules (see Severity Filtering above) |
| `logData` | Default for whether to include data keys in log output - `true`, `false`, or a list of keys |
| `maxDataLength` | Maximum size of JSON data payload (chars). Larger data is dropped |
| `maxElapsedMins` | Maximum `elapsed` time (minutes). Longer times are dropped as implausible. `-1` to disable |
| `maxElapsedMinsByCategory` | Per-category overrides of `maxElapsedMins`, keyed by `category` |
| `maxEntriesPerMin` | Rate limit threshold for persistence |
| `maxRows` | Controls the maximum number of rows returned in admin activity queries. `default` is the initial row count, `limit` is the absolute maximum, and `options` provides selectable values |

### `xhClientErrorConfig` Structure

```json
{
  "intervalMins": 2
}
```

| Key | Description |
|-----|-------------|
| `intervalMins` | Interval in minutes at which `ClientErrorEmailService` queries for recent client errors and sends digest emails. Set to `-1` to disable error emails |

### Instance Config

| Config | Description |
|--------|-------------|
| `disableTrackLog` | Set to `'true'` to disable persistence only (logging and UI still active) |

This is useful for local development where you don't need track entries polluting the database.

## Common Patterns

### Server-side Action Tracking

Track significant operations with timing:

```groovy
class PortfolioService extends BaseService {

    Map loadPortfolio(String fundId) {
        long start = System.currentTimeMillis()
        def result = fetchPortfolioData(fundId)

        trackService.track(
            msg: 'Loaded portfolio',
            category: 'Portfolio',
            elapsed: System.currentTimeMillis() - start,
            data: [fundId: fundId, positionCount: result.positions.size()]
        )

        return result
    }
}
```

### Audit Tracking

Any service can track audit-worthy events by calling `track()` with an appropriate category:

```groovy
trackService.track(
    msg: "Updated region assignment for ${trader.name}",
    category: 'Audit',
    data: [traderId: trader.id, oldRegion: oldVal, newRegion: newVal]
)
```

`RestController` also provides built-in audit tracking via `trackChanges = true`, which
automatically logs create/update/delete operations with the `'Audit'` category.

### Monitoring for Client Errors

Subscribe to the tracking topic to react to client errors in real time:

```groovy
class ErrorMonitorService extends BaseService {

    void init() {
        subscribeToTopic(
            topic: 'xhTrackReceived',
            onMessage: { TrackLog tl ->
                if (tl.isClientError) {
                    logWarn("Client error from ${tl.username}: ${tl.errorSummary}")
                }
            },
            primaryOnly: true
        )
    }
}
```

> **Reference implementation:** XH's Toolbox demo app
> [includes a `SlackAlertService` that fleshes out this pattern](https://github.com/xh/toolbox/blob/develop/grails-app/services/io/xh/toolbox/SlackAlertService.groovy) -
> it subscribes to `xhTrackReceived` (`primaryOnly: true`) and posts client errors and user feedback
> to a Slack channel as formatted Block Kit messages via the Slack Web API, gated behind a typed,
> per-event-type config. The same service also forwards monitor status reports (see
> [monitoring](./monitoring.md)), so a single config-gated service routes all three event streams to
> a realtime chat system - a useful starting point for any app considering topic-based custom alerting.

## Client Integration

Client-side tracking is the most common use of the activity tracking system. The hoist-react client
tracks user activity through `XH.track()` and its `TrackService`. Client entries are batched and
sent to the server's `/xh/track` endpoint, where `TrackService.trackAll()` processes them.

To track a load or other async work, add `track()` to a `Runner` chain. The chain captures elapsed
time automatically:

```typescript
override async doLoadAsync(loadSpec: LoadSpec) {
    try {
        const data = await this.runner({loadSpec})
            .linkTo(this.loadTask)
            .track({category: 'Portfolio', message: 'Loaded positions'})
            .fetchJson({url: 'positions'});

        runInAction(() => this.updatePositions(data));
    } catch (e) {
        XH.handleException(e);
    }
}
```

Pass the `loadSpec` to `runner()` so that Hoist can identify auto-refreshes. Hoist does not track
them, and does not show an alert if one fails. See the hoist-react
[Runner chain documentation](https://github.com/xh/hoist-react/blob/develop/docs/telemetry.md#the-runner-chain).

`XH.track()` can also be called client-side for events that are not tied to a promise:

```typescript
XH.track({message: 'User exported data', category: 'Export'});
```

When client code passes an error to `XH.handleException()`, Hoist sends it as a track entry with
`category: 'Client Error'`. By default, Hoist does not send routine errors or errors from an
auto-refresh. The `data` payload includes the error name, message, and stack trace, and whether the
user saw an alert.

User feedback submitted through the built-in feedback dialog is sent as a track entry with
`category: 'Feedback'` and routed to email via `FeedbackEmailService`.

## Common Pitfalls

### Tracking too much data

`TrackService` silently truncates fields that exceed database column limits:

- **`data`** — Payloads exceeding `maxDataLength` (default 2000 chars) are **dropped entirely**
  (set to `null`). A trace-level log message is emitted, but no error is raised.
- **`elapsed`** - Times over `maxElapsedMins` (default 2 minutes, overridable per category via
  `maxElapsedMinsByCategory`) are dropped (set to `null`). These usually come from a sleeping
  laptop or a hidden browser tab.
- **`msg`** — Truncated to 255 characters.
- **`url`** — Truncated to 500 characters.

Track only the essential context needed for debugging — IDs, counts, and key parameters rather than
full response bodies.

### Tracking in hot loops

`track()` is fire-and-forget but still has overhead (JSON serialization, background thread, topic
publish). Don't call it inside tight loops or on every row of a large dataset. Track aggregate
operations instead.

### Not handling async contexts

When tracking from timers or background threads (outside a request context), the current user is
not available. `TrackLog` requires a `username`, so without one the entry fails to save. Hoist logs
the error, but does not persist the entry or publish it to `xhTrackReceived`. Pass `username`
explicitly:

```groovy
// ✅ Do: Provide username in async context
trackService.track(msg: 'Scheduled refresh completed', username: 'system')

// ❌ Don't: Rely on request context in a timer
trackService.track(msg: 'Scheduled refresh completed')  // no username - entry is not saved
```

### Ignoring rate limiting

If you see "Track persistence disabled due to non-compliant load" in logs, the application is
generating track entries faster than `maxEntriesPerMin`. Either increase the limit (if the load is
legitimate) or reduce tracking frequency in the application code.
