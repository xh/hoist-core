### 🎁 New Features

* Added the `xhDifferConfig` soft config, which holds state for the Admin Console tools that compare
  configs, preferences and JSON blobs across environments.
* Syncing configs, preferences or JSON blobs from another environment now records an `Audit`
  activity entry for each record created, updated or deleted. The environment that receives the
  changes holds the entries, and each one names the environment the record was copied from.
