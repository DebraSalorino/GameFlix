// heartbeat.js: the only JavaScript in GameFlix (docs/SPEC-R2.md section 8.5).
// While a game is "playing", it tells the server every 60 seconds that the session is still in
// use. The server checks access again each time, so a plan that runs out ends the session.
(function () {
  // The <script> tag carries the session id and the interval (set by play.html).
  var tag = document.currentScript;
  var sessionId = tag.dataset.sessionId;
  var seconds = Number(tag.dataset.intervalSeconds) || 60;
  var status = document.getElementById("heartbeat-status");

  // Show a message and stop sending heartbeats.
  function stop(message) {
    clearInterval(timer);
    status.textContent = message;
  }

  // One heartbeat: POST to the frontend, which forwards it with the sign-in cookie's token.
  function beat() {
    fetch("/play/sessions/" + sessionId + "/heartbeat", { method: "POST" })
      .then(function (response) {
        if (response.status === 403) {
          // Access was lost (for example the plan ended): show the server's own message.
          return response.json().catch(function () { return {}; })
            .then(function (body) { stop(body.message || "You cannot play this game right now."); });
        }
        if (response.status === 401) {
          stop("Please sign in again.");
        } else if (response.status >= 400 && response.status < 500) {
          stop("This session has ended."); // 409, or any other refusal: stop beating.
        }
        // 200: all good. 5xx: try again at the next beat.
      })
      .catch(function () { /* Network error: try again at the next beat. */ });
  }

  var timer = setInterval(beat, seconds * 1000);
})();
