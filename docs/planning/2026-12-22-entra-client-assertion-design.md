---
status: approved
date: 2026-12-22
---

# Client Assertion Credentials for EntraIdService - Design

## Intent

Some deployments give each workload an identity from an external provider, such as SPIFFE/SPIRE,
and do not issue client secrets or certificates. `EntraIdService` cannot authenticate in those
deployments today. This change adds a third credential type: a short-lived JWT, supplied by the
app, that MSAL presents to Entra as a client assertion.

This is Microsoft's
[workload identity federation](https://learn.microsoft.com/en-us/entra/workload-id/workload-identity-federation),
which lists SPIFFE and SPIRE as a supported scenario. The OAuth flow does not change:

1. Hoist asks MSAL for a Graph access token.
2. If MSAL has no valid cached token, it calls the provider for a JWT.
3. MSAL posts the JWT to the Entra token endpoint as `client_assertion`.
4. Entra validates the JWT against the app registration's federated credential and returns an
   ordinary Graph access token.

The external JWT never goes to Microsoft Graph.

## Goals

- Authenticate with a token from any external OIDC issuer that Entra trusts.
- Keep hoist-core free of SPIRE code and dependencies.
- Keep certificate and client secret behavior the same.

## Non-goals

- Fetching, caching or validating the external token. The app's provider owns that.
- Selecting a credential type through soft config.
- MSAL's context-aware callback (`AssertionRequestOptions`), which targets agent identity flows.

## Design

**API.** One new method on `EntraIdService`:

```groovy
void setClientAssertionProvider(Callable<String> provider)
```

```groovy
// In the init() of an app or plugin service
entraIdService.setClientAssertionProvider { getToken('api://AzureADTokenExchange') }
```

**MSAL.** The credential comes from `ClientCredentialFactory.createFromCallback(Callable<String>)`,
which is public in the pinned msal4j 1.26.1. No dependency changes.

**Precedence.** A registered provider wins over a certificate, which wins over a client secret. An
app registers its provider only where the token source is available. Other environments, such as
local development, can then use a certificate or secret.

**Lifecycle.** Registration discards the current MSAL client and credential, then acquires a Graph
token if the service is enabled. It logs a failure and does not throw, as `init()` does today. The
provider survives `clearCaches()`. A null provider reverts to the configured credential.

**Startup.** Hoist services initialize before app services, so no provider exists when
`EntraIdService.init()` runs. If no credential of any type is available at that point, the service
logs an INFO message and skips its token warm-up. Queries still throw the existing "credentials
not configured" error.

**Ordering.** `DefaultRoleService` resolves directory groups in its own `init()`. The app must
initialize the service that registers the provider first. Otherwise, roles based on directory
groups can be missing until the next role refresh.

**Provider contract.** Return a non-expired JWT on every call. Be thread-safe. Do not depend on the
current user or request, because MSAL calls the provider on its own worker thread.

**Admin stats.** `authMode` reports `clientAssertion`. `certificate` is null.

## Approaches considered

| Approach | Trade-off |
|---|---|
| **Registered provider (chosen)** | Follows `TraceService.addExporter` and `MetricsService.addPublishRegistry`. Easy to make conditional per environment. The app must register before roles load. |
| Overridable method on `EntraIdService` | `EntraIdService` is a concrete bean that Hoist injects into other services, so an app would have to replace the bean. |
| Provider interface discovered as a Spring bean | Has the same startup ordering problem, because the bean exists before its `init()` runs. Harder to turn off per environment. |

## Requirements outside Hoist

- The issuer signs tokens with
  [RS256](https://learn.microsoft.com/en-us/entra/workload-id/workload-identity-federation-considerations).
  SPIRE uses ES256 by default.
- Entra can reach the issuer's OIDC discovery and key endpoints.
- The app registration has a federated credential that matches the token's `iss`, `sub` and `aud`
  exactly, plus the Graph application permissions that `EntraIdService` already requires.

## Left to the builder

Log message wording and the internal arrangement of private methods.
