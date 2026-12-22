### 🎁 New Features

* `EntraIdService` now supports client assertions, for apps that use workload identity federation
  such as SPIFFE/SPIRE. Call `EntraIdService.setClientAssertionProvider()` to supply the token.
* `xhEntraIdConfig` now supports custom Graph and login endpoints through `graphBaseUrl`,
  `graphScope` and `loginBaseUrl`. Use them for a Microsoft national cloud or a gateway in front of
  Graph.
