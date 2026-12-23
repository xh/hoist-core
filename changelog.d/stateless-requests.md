### 🎁 New Features

* New `BaseAuthenticationService.authenticateStatelessRequest()` authenticates requests that carry
  their own credentials, such as an API key, with no HTTP session.
* New `@Stateless` annotation marks the controllers, actions and `HoistWebSocketEndpoint` classes
  that serve these requests.
