### 💥 Breaking Changes

* Update any custom entry in `BaseAuthenticationService.whitelistURIs` to a full path below the
  context path, such as `/webhooks/trigger`. Hoist now requires an exact match, so an entry that is
  only the end of a path has no effect.

### 🐞 Bug Fixes

* Fixed the authentication whitelist, which matched a request if its path ended with a whitelisted
  entry. The whole path below the context path must now match.
* Fixed the WebSocket and actuator exemptions in `HoistInterceptor`, which could skip the role
  check on a request mapped to a controller.
