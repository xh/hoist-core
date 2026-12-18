### 🐞 Bug Fixes

* Fixed `/xhWebSocket` connections that stayed open but received nothing after passing a send limit.
* Fixed a thread losing its current user when it closes another user's WebSocket channel.
