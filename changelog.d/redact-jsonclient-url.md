### 🎁 New Features

* Added a `redactUrls` option to `JSONClient`, for the rare API that takes a token or key in the
  URL. When set, exception messages and the `url.full` trace tag show the URL without its query
  string, user info or fragment, via the new `HttpUtils.redactUrl()`.
