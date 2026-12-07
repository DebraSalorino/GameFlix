# Review: 04-key-ids-and-service-token

Reviewer: independent (no part in building it). Date: 2026-12-07.
Scope: `git diff main...HEAD` (commits 12d6285, a3b1cef) against `spec.md` (contract, AC-1 to
AC-10), `idea.md`, `assumptions.md`, docs/SPEC-R2.md sections 3.3 to 3.6, docs/conventions.md.

## What I ran
- `work/active/04-key-ids-and-service-token/acceptance.sh`: 25 passed, 0 failed, 0 skipped (live stack up).
- `catalog-service ./mvnw -q test`: 48 tests, 0 failures, 0 errors.
- `subscription-service ./mvnw -q test`: 50 tests, 0 failures, 0 errors.
- `scripts/with-env.sh auth ./mvnw -q test`: 48 tests, 0 failures, 0 errors.
- Read-only curl against the stack: a fresh USER token on `/api/v1/internal/x` gets 403 on 8082
  and 8083; no token gets 401; `a.b.c` gets 401; public `GET /api/v1/games` is still 200 with
  and without a token. The live token payload has exactly `iss, sub, role, exp, region, iat`, and
  its header has `kid: k1`.

## Verdict on assumptions.md item 1 (fixture change)
It was a legitimate change. A `NimbusJwtEncoder` over `ImmutableSecret` hands Nimbus a JWK with no
key id. When the header has `kid`, Nimbus's `JWKMatcher` asks for a key with that id, so the
encoder throws "Failed to select a JWK signing key". The spec requires the `kid` header, so the
original fixture could not have passed. The replacement (`OctetSequenceKey.Builder(key).keyID(id)`)
builds the same construction as production. No commit holds the original fixture, so I could not
diff it. I read every assertion in the five files and none is weaker than the AC it names. The
no-kid case still works: `keyID(null)` gives a key with no id, and Nimbus selects it. One test is
weaker than its comment claims, for a separate reason (finding 4).

## Findings

1. **should-fix**: the SERVICE role is accepted on every authenticated endpoint, not only on
   `/api/v1/internal/**`, and three documents say the opposite.
   `catalog-service/.../SecurityConfig.java:61,69` and `subscription-service/.../SecurityConfig.java:63,71`
   only add `internal/** → hasRole("SERVICE")`. A SERVICE token also passes `.anyRequest().authenticated()`.
   Because its `sub` is a real user id, it can call `POST /api/v1/subscriptions/checkout`,
   `/api/v1/sessions`, `/api/v1/subscriptions/current` and Catalog's `/access-rules` as that user.
   It has no `region`, so currency and region rules then run with a null region. Auth's
   `/api/users/me` also accepts it. Three places claim the opposite:
   - `auth-service/.../TokenService.java:83`: "Catalog and Subscription accept role SERVICE only on `/api/v1/internal/**`"
   - `docs/adr/ADR-001-self-verified-tokens.md:38-39`: "only `/api/v1/internal/**` accepts it"
   - the walkthrough's step 4

   Why it matters: SPEC-R2 3.5 describes the service token as being for calls with no user. A
   60-second token that can buy plans or start play sessions for any user widens what a leaked
   token can do. Debra would also be explaining a guarantee on camera that the code does not
   give. Fix: exclude SERVICE from the user routes, either
   `.anyRequest().hasAnyRole("USER", "ADMIN")` or an explicit rule, with one test that a
   SERVICE token on a user endpoint gets 403. The alternative is to correct the three documents
   and log the wider acceptance as a decision. The first fix is cheaper than it will be once
   internal endpoints exist.

2. **should-fix**: a previous key id equal to the current id is accepted at startup and quietly
   disables the previous key. `catalog-service/.../SecurityConfig.java:~115-128`,
   `subscription-service/.../SecurityConfig.java:~117-130`, `KeyIdJwtDecoder.java:76` (both services).
   `decode` tests the current id first. If an operator follows RUNBOOK steps 1 and 2 but forgets
   to change `JWT_KEY_ID`, then `JWT_KEY_ID=k1` and `JWT_PREVIOUS_KEY_ID=k1`. Every old token
   is then checked against the new secret and gets a 401. That is the sign-out the rotation exists
   to avoid, and nothing reports it. `docs/RUNBOOK.md:28` says a misconfiguration "cannot go
   unnoticed", which is true only for a missing id. Fix: in `jwtDecoder`, throw
   `IllegalStateException` when `previousKeyId.equals(keyId)`, as the missing-id check already
   does, and add one sentence to the runbook.

3. **should-fix**: `scripts/make-env.sh:32` appends with `echo "$setting" >> "$ENV_FILE"`
   without checking that the file ends in a newline. In a `.env` whose last line has no newline
   (likely after the hand edit the RUNBOOK itself asks for), the first appended key is glued onto
   the last line, for example `SUBSCRIPTION_HOST_PORT=8083JWT_KEY_ID=k1`. That corrupts an
   existing value, possibly a secret, in a script whose contract is "changed nothing else".
   `grep -q "^${key}="` then sees no `JWT_KEY_ID=` line, so running the script again does not
   repair it. Fix: before the loop,
   `[ -s "$ENV_FILE" ] && [ "$(tail -c1 "$ENV_FILE")" != "" ] && echo >> "$ENV_FILE"`.
   The script prints nothing secret and never overwrites an existing file. Both are correct.

4. **nit**: `KeyIdJwtDecoderTest.previousKid_isRefusedWhenNotConfigured` (catalog line 113,
   and the same in subscription) signs its token with `previousKey`. If the decoder wrongly sent
   unknown kids to the current key, the bad signature would still raise `BadJwtException` and
   the test would pass, so it does not prove the kid rule it names (AC-4). Signing with
   `currentKey` and `kid "k0"` would. Also, `exp`, `iss` and wrong-signature checks are tested
   only through the current decoder. The code shares `buildDecoder` and is correct today, but no
   test pins that the previous-key path validates the same way.

5. **nit**: a malformed but validly signed claim produces a 500, not a 401. `CurrentUser.from`
   (`catalog .../CurrentUser.java:53`, `subscription .../CurrentUser.java:51`) calls
   `Long.parseLong` on `profileId`. Inside the authentication converter, a
   `NumberFormatException` is not an `AuthenticationException`, so the response is a 500. That
   covers a non-numeric value, and also `5.0` if an issuer ever writes a float. Subscription
   already did the same for `sub`; Catalog newly does so for both. Only a holder of the secret can
   trigger it. Also, a token with no `role` gets the authority `ROLE_null`
   (`SecurityConfig.java:169/171`), which is harmless but odd.

6. **nit**: the Subscription tests never set `gameflix.jobs.enabled=false`. AC-8 says "tests run
   with it false". This is harmless today: Subscription has only slice and unit tests, and
   `@WebMvcTest` does not scan `SchedulingConfig`. But the first `@SpringBootTest` there will
   start the scheduler, and `acceptance.sh` checks only the Auth test profile. Add a
   `src/test/resources/application.properties` with the property, or note the gap.

7. **nit (records accuracy)**:
   - `docs/adr/ADR-001-self-verified-tokens.md:36` says the run "repays the 'rotating the secret
     means restarting all three together' consequence". The RUNBOOK still restarts all services
     together (step 3). What changed is that users stay signed in, not that the restart goes away.
   - `docs/RUNBOOK.md:23` says "During step 4". The window it describes is between steps 3 and
     4, while the previous key is configured.
   - `docs/RUNBOOK.md` step 2 writes `JWT_SECRET=$(openssl rand -base64 32)` as if it were a
     `.env` line. Compose does not run command substitution in `.env`. The parenthetical
     "paste the output" covers this, but a reader may paste it literally.
   - `CurrentUser` Javadoc in both services still says "the three facts" (now four) and
     `@param role "USER" or "ADMIN"` (now also SERVICE). The other parameter blocks are
     misaligned.
   - Test comments in all five test files cite `work/done/04-key-ids-and-service-token/assumptions.md`.
     The folder is still `work/active/`, so this is correct only after the run is moved.
   - `catalog-service/.../SecurityConfig.java` and `subscription-service/.../SecurityConfig.java`
     leave a double blank line where `TOKEN_ISSUER` was removed.

## Checked and found correct
- `KeyIdJwtDecoder`: unreadable input (including JWE, `alg: none` and a non-string `kid`) becomes
  `BadJwtException` through `JWSObject.parse`. A null or blank previous id leaves no previous
  decoder. Both inner decoders are HS256-only `NimbusJwtDecoder`s with
  `createDefaultWithIssuer("gameflix-auth")`. The inner decoders ignore `kid`, so the kid only
  selects a key and never authenticates.
- Rule order: `internal/**` comes before `admin/**` and the `permitAll` paths, and the paths do
  not overlap. Public GETs are unchanged; I confirmed this live.
- The startup checks reject a previous secret without an id, a non-Base64 secret, and a secret
  shorter than 32 bytes, with property-specific messages. A blank previous secret means no
  previous key.
- Auth: the token claims are unchanged apart from header `kid`. `AuthApiTests` still pass, and
  their expired no-kid token still exercises the `exp` check. The service token has
  `iss/sub/role=SERVICE/iat/exp=iat+60`, with no `region` and nothing else.
- Replacing Catalog's converter breaks nothing: no Catalog code reads `Jwt`,
  `JwtAuthenticationToken` or `Authentication.getName()`. `access-rules` still answers 200 with a
  token (AC-10 live).
- `SchedulingConfig`: `@ConditionalOnProperty(havingValue="true", matchIfMissing=true)` matches
  the spec. Any value other than `true` turns it off.
- `compose.yaml` gives each service the right variables (Auth gets only `JWT_KEY_ID`) with
  `:-` defaults. `.env.example` uses placeholders only. `make-env.sh` never prints `.env`, and a
  new file gets `chmod 600`.
- Every new property has a comment. New code has `// SECURITY:` markers. Test comments state
  the rule, what is sent and what is expected.

## Resolution (by the builder, after the review)
1. Fixed: in all three services every path not matched by an explicit rule now needs
   `hasAnyRole("USER", "ADMIN")`, so a SERVICE token works only on `/api/v1/internal/**`. New
   tests `serviceToken_onUserEndpoint_returns403` in Catalog (`/access-rules`), Subscription
   (`/subscriptions/current`) and Auth (`/api/users/me`). The documents are now true.
2. Fixed: a previous key id equal to the current id stops startup; runbook updated.
3. Fixed: `make-env.sh` adds a line break before appending if the file lacks one.
4. Fixed: `previousKid_isRefusedWhenNotConfigured` signs with the current key; two new tests prove
   `exp` and `iss` are checked on the previous-key path.
5. Fixed: an unreadable number claim or a missing role becomes `InvalidBearerTokenException` (401).
6. Not changed, recorded: Subscription has no full-context test yet, so nothing starts the
   scheduler in its tests; the first `@SpringBootTest` there must set `gameflix.jobs.enabled=false`
   (result.md, known gaps).
7. Fixed: ADR-001 wording, runbook step wording, `CurrentUser` Javadoc, double blank lines. The
   test comments' `work/done/...` path is correct once the run folder moves (this closing step).
