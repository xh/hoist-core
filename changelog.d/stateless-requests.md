### 🎁 New Features

* New `BaseAuthenticationService.authenticateStatelessRequest()` authenticates requests that carry
  their own credentials, such as an API key, with no HTTP session.
* New `@Stateless` controller annotation limits a controller to these requests.
