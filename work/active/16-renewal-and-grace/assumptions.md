# Assumptions: 16-renewal-and-grace

1. **The job interval is an environment variable** (`GAMEFLIX_JOBS_INTERVAL_SECONDS`, default 60;
   make-env.sh writes 5 locally), so the flow check can wait seconds, not minutes. (D-95)
2. **Renewal counts from the old period end** (the billing date stays); recovery uses the old end
   plus one interval, or now plus one interval when that is already past (SPEC-R2 7.4).
3. **The renewal invoice is written before the status change**; they are two saves, not one
   transaction. A failure between them is logged and the subscription stays due, so the next run
   tries again (a second invoice is possible in that rare case; TD-22). (D-96)
4. **Recovery clears `grace_started_at`** and sets the payment method back to OK.
5. **The banner needs one Subscription call per signed-in page** (`/current`); a failure hides it.
6. **The flow check ends every session before playing again** (`end_all_sessions`), because the
   plan's limit of 2 would otherwise refuse the extra plays; it waits for the job by polling.
7. **demo-time-travel.sh** accepts only the registration username characters and refuses unless
   the `mysql` container's Compose working directory is this folder.
8. **Tests written first and seen failing** (compile errors only on contract symbols; acceptance
   6 of 12 before the code, the 6 passing being the script checks written beside them and a
   live 401 that any unknown path gives).
9. **Review changes (D-96 updated):** `subscription.version` (V4) and transactional user actions
   replace the "no lost update" gap; the job now saves the subscription before the invoice, so
   TD-22 is a possible *missing* invoice instead of a duplicate. The banner also requires
   `hasAccess`; the payment-method switch shows only for ACTIVE. `SimulatedPaymentMethodRequest`
   keeps the service's own check ("Choose OK or FAILING") rather than Bean Validation, because the
   contract and its test pin that message.
