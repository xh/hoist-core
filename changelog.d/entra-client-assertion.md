### 🎁 New Features

* `EntraIdService` now supports workload identity federation, such as SPIFFE/SPIRE. Call
  `setClientAssertionProvider()` to supply a token in place of a certificate or client secret.
* `xhEntraIdConfig` now supports custom Graph and login URLs, for a Microsoft national cloud or a
  gateway in front of Graph.
    * ⚠️ This change removes the `EntraIdService.GRAPH_BASE_URL` constant. An app that references it
      must read `xhEntraIdConfig.graphBaseUrl` instead.
