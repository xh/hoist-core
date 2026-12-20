### 🎁 New Features

* Added the `xhDifferConfig` soft config, which holds state for the Admin Console tools that compare
  configs, preferences and JSON blobs across environments. `xhAppInstances` now also accepts each
  environment as an object with a `name` and a `url`.
* Syncing configs, preferences or JSON blobs from another environment now records an `Audit`
  activity entry that names each record created, updated and deleted.

### 🐞 Bug Fixes

* Fixed syncing a preference or JSON blob from another environment, which skipped a record that
  failed validation and reported success. The sync now fails and changes nothing.
