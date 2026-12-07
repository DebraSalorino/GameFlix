# Assumptions: 04-key-ids-and-service-token

1. **Test fixture corrected (acceptance tests changed).** The tests written first built their
   token encoders with `new NimbusJwtEncoder(new ImmutableSecret<>(key))` and then asked for a
   `kid` in the header. Nimbus chooses the signing key by matching the header's `kid` against the
   key's id, and an `ImmutableSecret` key has no id, so such an encoder cannot sign a `kid` token
   ("Failed to select a JWK signing key"). spec.md requires the `kid` header, so the fixture
   contradicted it. Only that one fixture line was changed, in `TokenServiceTest`,
   `KeyIdJwtDecoderTest` (×2) and `InternalPathSecurityTest` (×2): the encoder is now built from
   an `OctetSequenceKey` carrying the same id (the same construction as production). No
   assertion was changed.
2. **Auth's production encoder** is built the same way (`OctetSequenceKey` with `keyID` =
   `JWT_KEY_ID`), so a header without `kid` (e.g. `AuthApiTests`' hand-made expired token) still
   finds the key.
3. **Only Catalog and Subscription accept the previous key**, as SPEC-R2 3.3 says. Auth checks
   `/api/users/me` with the current key only; during a rotation such a call with an old token is
   401 and the user signs in again (written in `docs/RUNBOOK.md`). (D-82)
4. **`CurrentUser` keeps a 3-argument constructor** (profileId null), so existing callers and
   tests are unchanged. Catalog's security converter now produces a `CurrentUser` principal,
   like Subscription's (reverses D-39); no Catalog endpoint reads it yet.
5. **`GAMEFLIX_JOBS_ENABLED`** is the environment override for `gameflix.jobs.enabled`, in Auth and
   Subscription only (the services that will have jobs). (D-82)
6. **`make-env.sh` on an existing `.env`** appends the three new keys (two blank) and nothing else.
