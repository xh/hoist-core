### 💥 Breaking Changes

* Update any custom entry in `BaseAuthenticationService.whitelistURIs` to a full path below the
  context path, such as `/webhooks/trigger`. Hoist now requires an exact match, so an entry that is
  only the end of a path has no effect.

### 🐞 Bug Fixes

* Fixed security issues in request authentication and authorization.
