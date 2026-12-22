### 🎁 New Features

* `EntraIdService` now supports workload identity federation, such as SPIFFE/SPIRE. Call
  `setClientAssertionProvider()` to supply a token in place of a certificate or client secret.
* `xhEntraIdConfig` now supports custom Graph and login URLs, for a Microsoft national cloud or a
  gateway in front of Graph.
