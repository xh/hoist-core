### 🎁 New Features

* `EntraIdService` now supports client assertions, for apps that use workload identity federation
  such as SPIFFE/SPIRE. Call `EntraIdService.setClientAssertionProvider()` to supply the token.
