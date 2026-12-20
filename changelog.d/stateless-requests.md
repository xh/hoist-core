### 🎁 New Features

* New `BaseAuthenticationService.statelessPaths` and `authenticateStatelessRequest()` authenticate
  requests that carry their own credentials, with no HTTP session.
* New `@StatelessOnly` annotation limits a controller to stateless requests.
