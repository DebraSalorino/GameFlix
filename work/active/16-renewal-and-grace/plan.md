# Plan: 16-renewal-and-grace

| Step | What | Files |
|---|---|---|
| 1 | `Subscription` renew/markPastDue/expire/recover/payment method; repository job queries; `SubscriptionService.processDue`, `recoverPayment`, `setSimulatedPaymentMethod`; `LifecycleJob`; endpoints; job interval property. | subscription |
| 2 | Web: client calls, grace banner (`ServiceErrorHandler`), `/account/payment`, payment-method switch. | web |
| 3 | `demo-time-travel.sh`, README, ADR-007, Compose/`.env.example`/make-env (interval 5 locally), flow check, records. | scripts, docs |
