# GameFlix: rules for Claude Code

This file is read at the start of every session. It says how to work in this repository.
What to build is in `docs/SPEC.md`. If the two disagree, stop and ask Debra.

## Who this is for
Debra Salorino, HCDD 412 (Penn State). She must explain every line of this code on camera on
December 8, 2026. Code she cannot explain is a failure even if it works.

## Priority order for every decision
1. The course assignment requirements (SPEC.md section 1).
2. `docs/SPEC.md`.
3. The simplest option that satisfies 1 and 2.
If something is ambiguous, or does not compile on Spring Boot 4, do not guess silently: take
the simplest reading that satisfies the assignment requirements, and log it in
`DECISION_LOG.md` as "Proposed by Claude Code, Pending review" with the alternatives.

## Unattended run (Debra's decision D-25)
Debra is not watching. Work through SPEC.md section 10, phases 0 to 6, in order, without
waiting for approval between phases. Phase 7 (the demo) is hers. For each phase:
1. Read the phase's part of SPEC.md. Log every choice the spec leaves open (see above).
2. Build it. Run the tests. Fix failures.
3. Check the phase's gate yourself with commands (tests, curl against the running service,
   `docker compose ps`). Save the output to `docs/evidence/phase-N.txt`. A gate that needs a
   browser or a person is listed in `docs/STATUS.md` under "For Debra to check".
4. Write the walkthrough for each feature the phase added (see Records).
5. Update every record, update `docs/STATUS.md`, commit, push, and go on to the next phase.

`docs/STATUS.md` is how Debra, or a new session, picks up where you left off. Keep it current:
the phase in progress, what is done, what failed and why, "For Debra to check", and
"Questions for Debra". A new session starts by reading it.

**When to stop instead of going on:**
- The same failure survives three different fixes. Write what you tried in `STATUS.md`. If a
  later phase does not depend on the broken part, continue with it; otherwise stop.
- A step would need a secret you do not have, an account, a payment, or anything outside this
  folder and `../gameflix-auth-service` (read-only).
- A change would delete data or history: never `git push --force`, never `git reset --hard`,
  never `docker compose down -v` on anything but this project's own stack, never `rm -rf`
  outside this folder.
- A design choice would make a deferred feature harder to add (SPEC section 11).

## Stack rules (Spring Boot 4.1.1, Java 21, Maven wrapper)
- Use `spring-boot-starter-webmvc`, not `spring-boot-starter-web`.
- Jackson 3: `tools.jackson.*`. Annotations stay in `com.fasterxml.jackson.annotation`.
- Tests: `@MockitoBean` not `@MockBean`; `@SpringBootTest` + `@AutoConfigureMockMvc` for MockMvc;
  technology-specific test starters (`spring-boot-starter-webmvc-test`, `...-data-jpa-test`).
- Spring Security 7: one `SecurityFilterChain` bean with the lambda DSL. Never
  `WebSecurityConfigurerAdapter`, `antMatchers` or `authorizeRequests`.
- `jakarta.*`, never `javax.*`.
- Before using a class you are not sure exists in this version, check the jar.
- No Lombok, no Flyway, no third-party JWT library, no MapStruct.
- This Mac runs JDK 26; keep `<java.version>21</java.version>`.

## Code style: simple first, commented for a learner
- Fewest classes that satisfy the spec. No interface with one implementation, no mappers, no
  base classes, no builders where a constructor works.
- Constructor injection with `final` fields. No field `@Autowired`.
- Straight-line code: early returns, `if` statements, named local variables. No long stream
  chains, no nested ternaries. Spell types out; avoid `var`.
- No code the spec does not ask for. Deferred features are planned for later: follow the
  eight "Built to extend" rules in SPEC.md section 11, and add nothing else for them (no unused
  columns, classes or parameters). If a design choice would make a deferred feature harder to
  add, stop and say so before building it.
- Every class and method has a Javadoc block: what it does, where it sits in the request flow,
  and which SPEC.md item (for example M-05) it satisfies.
- Inside methods, a plain-English comment above each step saying why.
- Explain each unfamiliar annotation in one line the first time it appears in a file.
- Mark each security decision with `// SECURITY:`.
- Each test has a comment: the rule it proves, what it sends, what it expects.
- Every setting in every `application.properties` has a comment.

## Secrets
- Nothing secret is committed, logged or returned in a response. Secrets come from `.env`
  (git-ignored) through environment variables. Commit `.env.example` with placeholders only.
- Never print the contents of `.env` or any `application-local.properties`.
- If `.env` does not exist, create it from `.env.example` with values from
  `openssl rand -base64 32` (one per secret) without displaying them. `ADMIN_EMAIL` is
  `admin@gameflix.test`. Confirm `.env` is git-ignored before the first commit.

## Records (update in the same commit as the change)
| File | What goes in |
|---|---|
| `DECISION_LOG.md` | Every choice, whoever made it. Columns: #, Date, Decision, Why, Alternatives considered, Proposed by, Status. Your proposals are "Pending review" until Debra accepts. Never edit an accepted entry; add a new one that names the one it replaces. If you or Debra correct a mistake, say what was wrong. |
| `PROMPT_JOURNAL.md` | One entry per prompt Debra gives: date, the prompt, what was produced, and a line "What Debra changed and why:" left for her to fill in. |
| `docs/walkthroughs/<feature>.md` | One request traced end to end: file, method, what happens, which SPEC item. |
| `docs/VERIFICATION.md` | Each significant generated component, the test that exercises it, one change Debra might consider. |
| `docs/TECH_DEBT.md` | Each shortcut: what, why, cost if left, how to repay. |
| `docs/KNOWN_LIMITATIONS.md` | Each deferred feature with its SRS requirement numbers. |
| `docs/evidence/` | Test output, curl transcripts, SBOM, Trivy output. |
| `CHANGELOG.md` | One line per user-visible change. |

## Commits
- Prefix `[AI-assisted]` for your work. Debra's own commits use `Human-written:`.
- Name the SPEC item and decision numbers in the message, for example
  `[AI-assisted] M-05 access decision and reason codes (D-21)`.
- Commit at the end of each phase, and at any point where the tests pass and a feature is
  complete. Push to `origin main` after each phase. Never force-push.
- After pushing, check the GitHub Actions run if the `gh` command is available; record the
  result in `docs/STATUS.md`. A red run is a failure to fix before the next phase.
