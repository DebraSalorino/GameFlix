# Assumptions: 08-rate-limiting

1. **The limits run in a second interceptor, not in `AccountPageController`.** Over a limit it
   throws `TooManyAttemptsException`, which `ServiceErrorHandler` turns into the 429 page, so the
   controller and Auth are never called and the controller's signatures (and its existing tests)
   stay unchanged. (D-88)
2. **Every submission counts**, successful or not (SPEC-R2 5 says "attempts"). A refused attempt
   is not counted, so waiting out the window always works. (D-88)
3. **`RateLimiter` has a second public method, `minutesUntilAllowed`**, besides `tryAcquire`: the
   429 page must state the minutes left. (D-88)
4. **Local values (D-87, Debra):** `make-env.sh` writes 100 for all three limits.
5. **Existing test fixture updated:** `RefreshFlowWebTest`'s `@Import` gains `RateLimitInterceptor`
   and `RateLimiter`, because `WebConfig` now registers the interceptor. No assertion changed.
6. **The browser address is `request.getRemoteAddr()`.** In Compose, all browsers on the host
   reach the frontend through one gateway address, so they share the per-address limit.
