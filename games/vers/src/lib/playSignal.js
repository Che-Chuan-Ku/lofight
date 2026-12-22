// Anonymous play counter: one bodiless POST when a match starts and one when it ends, so the site owner can tell
// whether the game is being played at all (signed-out matches otherwise never reach the server). It carries no
// identity, tier, score or cookie-derived value; the platform's nginx answers 204 and only its access log counts it.
// Production builds only: dev, MSW and the test servers have no such endpoint.
export function playSignal(event) {
  if (!import.meta.env.PROD) return;
  try {
    navigator.sendBeacon('/beacon/vers/' + event);
  } catch {
    // counting is best effort and must never disturb a match
  }
}
