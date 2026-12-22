### 🎁 New Features

* `EntraIdService` now supports workload identity federation, such as SPIFFE/SPIRE. Call
  `setClientAssertionProvider()` to supply a token in place of a certificate or client secret.
* `EntraIdService` now has more directory lookups. `searchUsers()` finds users by partial name for a
  people picker. `findGroupsByField()` and `findGroupByField()` map an on-prem AD group to its Entra
  object ID.
* `EntraGroup` now includes on-prem AD fields, and `EntraUser` now includes `companyName`, `state`
  and `userType`.
* `xhEntraIdConfig` now supports custom Graph and login URLs, for a Microsoft national cloud or a
  gateway in front of Graph.
    * ⚠️ This change removes the `EntraIdService.GRAPH_BASE_URL` constant. An app that references it
      must read `xhEntraIdConfig.graphBaseUrl` instead.
