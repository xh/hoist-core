### 🎁 New Features

* New `@Stateless` annotation marks controllers and `HoistWebSocketEndpoint` classes that serve
  requests carrying their own credentials, such as a bearer token, with no HTTP session.
* New `BaseAuthenticationService.completeStatelessAuthentication()` authenticates requests to them.
