### 🐞 Bug Fixes

* Silenced ERROR logging from mina-core 2.2.10+ for socket resets, which logged a benign `Connection
  reset` message on most uncached `LdapService` queries.
