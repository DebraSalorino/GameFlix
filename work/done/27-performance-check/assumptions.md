# Assumptions: 27-performance-check

1. **Users register through Auth's API**, not the frontend page, so the frontend registration limit
   (`RATE_LIMIT_REGISTER_PER_IP`) does not apply and need not be raised; the header comment says so
   and says when it would have to be raised. The idea assumed registration through the page.
2. **Each target is driven separately** (100 users, 30 s each, one after the other), so each
   threshold is measured on its own.
3. **Play is timed on the session start only**; the session is then ended (not timed) because the
   Essential plan allows one session at a time.
4. **Ordinary API request = the plans list; page = the signed-out home page.**
5. **A target with any error is MISS**; the tool exits 0 whenever it ran (reported, not enforced).
6. **Reachability is `/actuator/health`** on each of the four URLs (web first).
7. **Nearest-rank percentiles.**
