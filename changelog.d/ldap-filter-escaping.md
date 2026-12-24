### 🐞 Bug Fixes

* `LdapService` now escapes values in its search filters. Groups with parentheses or commas in their
  names now resolve, and a login username can no longer alter the search.
    * Roles that store a hand-escaped DN (e.g. `\28EMEA\29`) no longer match. Enter the plain DN.
    * `findGroups()` now matches `*` literally, not as a wildcard.
