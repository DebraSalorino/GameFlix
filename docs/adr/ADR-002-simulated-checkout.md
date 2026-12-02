# ADR-002: Simulated checkout instead of Stripe

**Status:** Accepted by Debra 2026-11-30 (DECISION_LOG D-02) · **Date:** 2026-12-02

## Context
Subscribing must work end to end in the demo (M-04): choose a plan, accept the withdrawal
acknowledgement, pay, become ACTIVE. Real Stripe needs API keys, a public URL for webhooks (or the
Stripe CLI forwarding them), and handling of webhook signatures — too much to build and explain
before December 8. The architecture document already marks the Stripe flow as planned.

## Decision
- `POST /api/v1/subscriptions/checkout` creates a **PENDING** subscription (storing the
  acknowledgement time and policy version "2026-12") and returns a `checkoutUrl` that points to a
  frontend page labelled "Simulated payment. No card is charged."
- That page's Pay / Decline buttons call `POST /api/v1/subscriptions/{id}/payment-confirmation`
  with `PAID` or `DECLINED`. This endpoint stands in for the Stripe webhook.
- All payment logic is one method, `SubscriptionService.confirmPayment(subscriptionId, outcome)`
  (rule E-5). The controller only checks ownership and calls it.

## Consequences
- + The full subscription life cycle (PENDING → ACTIVE, or deleted on DECLINED) is real and
  tested; only the bank is pretend.
- + Adding Stripe later is one new webhook controller that verifies Stripe's signature and calls
  the same `confirmPayment`; the checkout endpoint would return Stripe's hosted-checkout URL.
- − Anyone signed in can "pay" for their own checkout without money; acceptable for a course
  demo, never for production.
