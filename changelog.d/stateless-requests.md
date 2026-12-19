### 🎁 New Features

* Added stateless requests: an app lists path prefixes in `BaseAuthenticationService.statelessPaths`
  and authenticates each request under them in `authenticateStatelessRequest()`, from a token, an
  API key or other credentials, with no HTTP session. The new `@StatelessOnly` annotation limits a
  controller to these requests on every route.
