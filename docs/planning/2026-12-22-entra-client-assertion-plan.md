---
status: approved
date: 2026-12-22
---

# Entra Client Assertion Credentials Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Let an app supply an external JWT that `EntraIdService` uses to authenticate with Entra.

**Architecture:** `EntraClientCredentials` gains a third credential type built with MSAL's `createFromCallback`. `EntraIdService` gains `setClientAssertionProvider`, which stores the provider, rebuilds the MSAL client and warms the Graph token.

**Tech Stack:** Groovy 5, Grails 8.1, msal4j 1.26.1, Spock with `hoist-core-test`.

**Spec:** [`2026-12-22-entra-client-assertion-design.md`](2026-12-22-entra-client-assertion-design.md)

## Global Constraints

- No new or changed dependencies.
- Precedence is provider, then certificate, then client secret.
- `authMode` values are `clientAssertion`, `certificate` and `clientSecret`.
- Existing calls to `EntraClientCredentials.create(pfx, password, secret)` still compile.
- Never log the assertion or the access token.
- Generated text uses plain hyphens, never em dashes.
- Work on the `entra-client-assertion` branch, with one commit per task. Do not push.

## Review Focus

- Provider throws: registration logs the error and returns, and a later token request calls the provider again. (Task 2)
- Provider returns null or blank: the token request fails with MSAL's "null or empty assertion" message. (Task 1)
- Any soft config change calls `clearCaches()`: the provider stays in use. (Task 2)
- Provider registered while the service is disabled: the provider is not called. (Task 2)
- Provider removed with null: the service reverts to the configured secret or certificate. (Task 2)

---

### Task 1: Credential type

**Files:**
- Modify: `src/main/groovy/io/xh/hoist/entra/EntraClientCredentials.groovy`
- Test: `src/test/groovy/io/xh/hoist/entra/EntraClientCredentialsSpec.groovy` (create)

**Interfaces:**
- Produces: `static EntraClientCredentials create(String pfxBase64, String pfxPassword, String secret, Callable<String> assertionProvider = null)`
- Produces: `final String authMode`, set in the constructor and no longer derived from `certificate`

- [ ] **Step 1: Write the failing tests** (plain `Specification`)

```groovy
def 'uses a client assertion ahead of any other credential'() {
    when: 'the bundle is invalid, so reading it would throw'
    def creds = EntraClientCredentials.create('not-a-bundle', null, 'secret', { 'jwt' })

    then:
    creds.authMode == 'clientAssertion'
    creds.credential instanceof IClientAssertion
    creds.certificateStats == null
}

def 'calls the provider for each assertion, not on creation'() {
    given:
    int calls = 0
    def creds = EntraClientCredentials.create(null, null, null, { "jwt-${++calls}".toString() })

    expect:
    calls == 0
    (creds.credential as IClientAssertion).assertion() == 'jwt-1'
    (creds.credential as IClientAssertion).assertion() == 'jwt-2'
}

def 'rejects a provider that returns #label'() {
    when:
    (EntraClientCredentials.create(null, null, null, { value }).credential as IClientAssertion).assertion()

    then:
    def e = thrown(MsalClientException)
    e.message.contains('null or empty assertion')

    where:
    label   | value
    'null'  | null
    'blank' | ' '
}

def 'falls back to the client secret without a provider'() {
    expect:
    EntraClientCredentials.create(null, null, 'secret').authMode == 'clientSecret'
}

def 'throws when nothing is configured'() {
    when:
    EntraClientCredentials.create(null, null, null)

    then:
    def e = thrown(RuntimeException)
    e.message.contains('setClientAssertionProvider')
}
```

- [ ] **Step 2: Run them.** `./gradlew :test --tests 'io.xh.hoist.entra.EntraClientCredentialsSpec'`. Expected: the four-argument calls fail with `MissingMethodException`.
- [ ] **Step 3: Implement.** Check `assertionProvider` first in `create`. Build the credential with `ClientCredentialFactory.createFromCallback(assertionProvider)`. Add `EntraIdService.setClientAssertionProvider()` to the options that the "not configured" message lists. Update the class, `create` and `certificateStats` Groovydoc for the third type.
- [ ] **Step 4: Run the spec again.** Expected: PASS.

### Task 2: Provider registration

**Files:**
- Modify: `grails-app/services/io/xh/hoist/entra/EntraIdService.groovy`
- Test: `src/test/groovy/io/xh/hoist/entra/EntraIdServiceSpec.groovy` (create)

**Interfaces:**
- Consumes: `EntraClientCredentials.create(pfx, password, secret, provider)` from Task 1
- Produces: `void setClientAssertionProvider(Callable<String> provider)`
- Produces: `protected IConfidentialClientApplication createMsalClient(String tenantId, String clientId, IClientCredential credential)`, extracted from `getMsalClient()` so the spec can supply a stub HTTP client

- [ ] **Step 1: Write the test fixture.** Use `ServiceUnitTest<EntraIdServiceSpec.StubbedEntraIdService>` with `HoistUnitTest`, as `DefaultRoleServiceSpec` does. `StubbedEntraIdService extends EntraIdService` overrides `createMsalClient` to add `.httpClient(stub)`. The stub is an MSAL `IHttpClient` that behaves as follows:
  - A POST records its form body, decoded to a Map, in `tokenRequests`. It returns `{"token_type":"Bearer","expires_in":3600,"access_token":"at"}`.
  - A GET returns `{"tenant_discovery_endpoint":"https://login.microsoftonline.com/t/v2.0/.well-known/openid-configuration","metadata":[]}`.
  - Both use status 200 and the header `Content-Type: application/json`.

  `setup()` registers `EntraIdConfig` with `testConfigService.registerTypedConfig`, sets `xhEntraIdConfig` to `[enabled: true]`, and sets GUIDs for the tenant and client IDs. It sets the secret, PFX and PFX password to `AppConfig.NONE`. Attach a Logback `ListAppender` at INFO to the `StubbedEntraIdService` logger, as `HoistUnitTestSpec` does, and restore the logger in `cleanup()`.

- [ ] **Step 2: Write the failing tests**

| Test | Assertions |
|---|---|
| `registering a provider acquires a Graph token with its assertion` | One token request, with `client_assertion == 'jwt'`, `client_assertion_type == 'urn:ietf:params:oauth:client-assertion-type:jwt-bearer'`, `grant_type == 'client_credentials'`, a `scope` that contains `https://graph.microsoft.com/.default`, and no `client_secret` key. `adminStats.authMode == 'clientAssertion'`. |
| `startup without a credential logs a notice and no error` | After `init()`: no token requests, no ERROR events, one INFO event that contains `setClientAssertionProvider`. |
| `startup with a secret still warms the token` | After `init()`: one token request with `client_secret == 'secret'`. |
| `a provider replaces a configured secret` | Secret set, `init()`, then register: the last request has `client_assertion` and no `client_secret`. |
| `a failed provider is logged and called again` | The provider throws on its first call only. Registration does not throw and logs one ERROR. `service.warmAccessToken()` then sends one token request. |
| `clearCaches keeps the provider` | Register, then `clearCaches()`: `adminStats.authMode == 'clientAssertion'`. |
| `a disabled service does not call the provider` | `enabled: false`, then register: zero provider calls and zero token requests. |
| `a null provider reverts to the secret` | Secret set, register, then register null: the last request has `client_secret == 'secret'`. |

- [ ] **Step 3: Run them.** `./gradlew :test --tests 'io.xh.hoist.entra.EntraIdServiceSpec'`. Expected: FAIL, because `setClientAssertionProvider` does not exist.
- [ ] **Step 4: Implement**
  - Move the try/catch in `init()` to `protected void warmAccessToken()`, and call it from `init()` and from `setClientAssertionProvider`.
  - `init()` skips the warm-up and logs at INFO when the service is enabled and has no provider, PFX or secret.
  - `setClientAssertionProvider` sets the provider and nulls `_msalClient` and `_credentials` inside `synchronized (this)`. It calls `warmAccessToken()` outside the lock, so a slow provider does not block other callers.
  - `getCredentials()` passes the provider to `create`. `clearCaches()` does not touch the provider.
  - Groovydoc on `setClientAssertionProvider` states the provider contract and the ordering rule from the spec. Change "one of two credentials" to three in the class doc.
- [ ] **Step 5: Run both Entra specs.** `./gradlew :test --tests 'io.xh.hoist.entra.*'`. Expected: PASS.

### Task 3: Docs, config notes and changelog

**Files:**
- Modify: `docs/directory-services.md` (Entra ID configuration and Common Pitfalls)
- Modify: `src/main/groovy/io/xh/hoist/entra/EntraIdConfig.groovy` (class doc)
- Modify: `grails-app/init/io/xh/hoist/BootStrap.groovy:231` (`xhEntraIdConfig` note)
- Create: a fragment in `changelog.d/`, through `bin/changelog`

- [ ] **Step 1: Update `docs/directory-services.md`.** Change "one of two credentials" to three. Add a `#### Client assertions (workload identity federation)` section after "Verifying the deployed certificate" that covers:
  - The four-step flow, and that the external token never goes to Graph.
  - A registration example in an app service's `init()`, with a condition for environments that have no token source.
  - The BootStrap order: initialize the token service and register the provider before `parallelInit(services)`. State that directory roles can otherwise be missing until the next refresh. Note that the usual `BootStrap` package filter does not match a service from a plugin, so the app must initialize that service by name.
  - The provider contract.
  - The three requirements outside Hoist from the spec, with their Microsoft links.
- [ ] **Step 2: Add a pitfall, "Rejected client assertion (Entra ID)".** Tell the reader to decode the token locally, confirm `alg` is `RS256`, and compare `iss`, `sub` and `aud` with the federated credential. Note that a new federated credential takes time to propagate. Warn against pasting a live token into a website.
- [ ] **Step 3: Update the `EntraIdConfig` class doc and the `xhEntraIdConfig` note** to name `EntraIdService.setClientAssertionProvider()` as the third option.
- [ ] **Step 4: Add the changelog entry**

```bash
bin/changelog add feature "\`EntraIdService\` now supports client assertions, for apps that use workload identity federation such as SPIFFE/SPIRE. Call \`EntraIdService.setClientAssertionProvider()\` to supply the token."
```

- [ ] **Step 5: Verify.** `bin/changelog check && ./gradlew build`. Expected: both pass. Then `git diff | grep '^+.*—'` prints nothing.

### After merge: live check

The specs use a stubbed Entra endpoint. Before a production rollout, deploy a snapshot to an environment that has the real token source. Confirm the startup log shows `authMode: clientAssertion`, and that the Admin Console directory group search returns results.
