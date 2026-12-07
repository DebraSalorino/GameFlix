# Assumptions: 07-password-and-consent

1. **`policyVersion` in the consent response is always the wording in force ("2026-12")**, also
   for a withdrawal by a user who never agreed (the integration test does exactly that). (D-86)
2. **Withdrawal keeps the earlier agreement time** as history; agreeing again clears the
   withdrawal time. `hasMarketingConsent()` = agreed and not withdrawn since. (D-86)
3. **Consent ticked at registration is audited** (`CONSENT_GRANTED`, actor the new user), because
   SPEC-R2 3.2 audits every grant.
4. **A wrong current password is not counted by the lockout** (SPEC-R2 4.2 counts login attempts
   only); the user is already signed in. (D-86)
5. **The account page reports password errors through a code in the address**
   (`?passwordError=current|invalid`), because the frontend keeps no session for flash messages.
6. **The frontend recognises "Current password is incorrect" by the body text**, which also works
   when the exception has no body converter (as in the unit tests).
