### 🎁 New Features

* Added a `redactUrls` option to `JSONClient`, only for APIs whose URLs must carry sensitive
  information such as a token or key. When set, exception messages and the `url.full` trace tag
  show the URL without its query string, user info or fragment, via the new
  `HttpUtils.redactUrl()`, and exceptions carry no cause.
