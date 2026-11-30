### 🐞 Bug Fixes

* Fixed a replicated `CachedValue` dropping a value replayed from an instance that had since left
  the cluster. Replacing one instance of a cluster could leave the new instance permanently
  missing that value.
