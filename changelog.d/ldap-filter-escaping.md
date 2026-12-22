### 🐞 Bug Fixes

* `LdapService` now escapes values in its search filters. Groups with parentheses or commas in their
  names now resolve, and a login username can no longer alter the search.
