### 🎁 New Features

* Added a `redactUrls` option to `JSONClient`, for clients whose request URLs carry secrets such as
  API keys. When set, exception messages and the `url.full` trace tag show query parameter names
  with their values redacted, via the new `HttpUtils.redactUrl()`.
