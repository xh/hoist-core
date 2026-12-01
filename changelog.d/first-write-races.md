### 🐞 Bug Fixes

* Fixed races between concurrent first writes of user state, as when a user opens several browser
  tabs at once.
  * Saving a preference now retries a write that loses a race for the same row, instead of
    failing with a duplicate key or version error.
  * `ViewService.updateState` now retries an update that conflicts with another, and both updates
    apply. A new `xhUserState` blob gets a token derived from its type, name and owner, so the
    unique index on `xh_json_blob.token` stops a second request from creating a duplicate.
  * `JsonBlobService.createOrUpdate` creates blobs with the same derived token. It does not retry,
    so the losing request fails with a conflict error instead of creating a duplicate.
