### 🐞 Bug Fixes

* Fixed `/xhWebSocket` connections that passed a send limit in `xhWebSocketConfig` but stayed open
  and received nothing more. Hoist now closes the connection so that the client can reconnect, and
  does not count later messages as sent.
* Fixed the loss of the current user on a thread that closes a WebSocket channel, such as a request
  that closes the channel of another user.
