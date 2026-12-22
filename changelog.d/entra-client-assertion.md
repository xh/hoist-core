### 🎁 New Features

* Extended `EntraIdService` to support apps that move off LDAP:
    * Workload identity federation, such as SPIFFE/SPIRE, via `setClientAssertionProvider()`.
    * User search for people pickers, and lookup of Entra groups by on-prem AD identifier.
    * Custom Graph and login URLs in `xhEntraIdConfig`.
    * ⚠️ Removed the `GRAPH_BASE_URL` constant. Use `xhEntraIdConfig.graphBaseUrl` instead.
