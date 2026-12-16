### 🎁 New Features

* Added token authentication for chosen paths, with no session. An app lists path prefixes in
  `BaseAuthenticationService.tokenPaths` and checks each request in `authenticateToken()`. The new
  `@TokenOnly` annotation limits a controller to these requests on every route.
* New `HoistWebSocketEndpoint` interface registers an app's own WebSocket endpoint under a token
  path. Hoist authenticates the handshake and installs its user for each callback.
* New `allowedOrigins` instance config limits the origins that can make CORS requests and open
  WebSockets. Any origin is allowed by default.
