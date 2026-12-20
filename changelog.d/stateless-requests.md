### 🎁 New Features

* New `@Stateless` controller annotation serves each request with no HTTP session. Apps authenticate
  these requests from the credentials each carries, in
  `BaseAuthenticationService.authenticateStatelessRequest()`.
