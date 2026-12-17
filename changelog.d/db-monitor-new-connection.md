### 🎁 New Features

* `xhDbConnectionMonitor` now also opens a new database connection outside the connection pool. The
  monitor now fails as soon as the database rejects new logins, e.g. after a password change.
  Before, the pool could hide the problem for hours. Set the new `testNewConnection` param to
  `false` to skip this step.
