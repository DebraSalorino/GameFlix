# Conventions

These rules were in `CLAUDE.md` until 2026-12-07 and are unchanged in meaning, apart from the
release 2 amendments marked (R2). They apply to every task.

## Ambiguity
If something is ambiguous, or does not compile on Spring Boot 4, do not guess silently: take
the simplest reading that satisfies the assignment requirements, and log it in
`DECISION_LOG.md` as "Proposed by Claude Code, Pending review" with the alternatives. During
an unattended run, also write it in the run's `assumptions.md`.

## Stack rules (Spring Boot 4.1.1, Java 21, Maven wrapper)
- Use `spring-boot-starter-webmvc`, not `spring-boot-starter-web`.
- Jackson 3: `tools.jackson.*`. Annotations stay in `com.fasterxml.jackson.annotation`.
- Tests: `@MockitoBean` not `@MockBean`; `@SpringBootTest` + `@AutoConfigureMockMvc` for
  MockMvc; technology-specific test starters (`spring-boot-starter-webmvc-test`,
  `...-data-jpa-test`).
- Spring Security 7: one `SecurityFilterChain` bean with the lambda DSL. Never
  `WebSecurityConfigurerAdapter`, `antMatchers` or `authorizeRequests`.
- `jakarta.*`, never `javax.*`.
- Before using a class you are not sure exists in this version, check the jar.
- No Lombok, no third-party JWT library, no MapStruct.
- (R2) Schema changes are Flyway migrations. Never edit a committed migration.
- This Mac runs JDK 26; keep `<java.version>21</java.version>`.

## Code style: simple first, commented for a learner
- Fewest classes that satisfy the spec. No interface with one implementation, no mappers, no
  base classes, no builders where a constructor works.
- Constructor injection with `final` fields. No field `@Autowired`.
- Straight-line code: early returns, `if` statements, named local variables. No long stream
  chains, no nested ternaries. Spell types out; avoid `var`.
- (R2) Build what the run's `idea.md` asks for and nothing more. Use the E-1 to E-8 extension
  points in SPEC.md section 11 where they apply.
- (R2) JavaScript only where SPEC-R2.md names it.
- Every class and method has a Javadoc block: what it does, where it sits in the request flow,
  and which spec item or SPEC-R2 section it satisfies.
- Inside methods, a plain-English comment above each step saying why.
- Explain each unfamiliar annotation in one line the first time it appears in a file.
- Mark each security decision with `// SECURITY:`.
- Each test has a comment: the rule it proves, what it sends, what it expects.
- Every setting in every `application.properties` has a comment.
- Never return a JPA entity from a controller; use response records. Validate all input with
  Bean Validation on request records. Never log passwords, hashes, tokens or request bodies.

## Secrets
- Nothing secret is committed, logged or returned in a response. Secrets come from `.env`
  (git-ignored) through environment variables. Commit `.env.example` with placeholders only.
- Never print the contents of `.env` or any `application-local.properties`.
- If `.env` does not exist, run `scripts/make-env.sh`. When a run adds a variable, add it to
  `.env.example` with a comment and append only missing non-secret keys to an existing `.env`.

## Records (update in the same commit as the change)
| File | What goes in |
|---|---|
| `DECISION_LOG.md` | Every choice, whoever made it. Columns: #, Date, Decision, Why, Alternatives considered, Proposed by, Status. Your proposals are "Pending review" until Debra accepts. Never edit an accepted entry; add a new one that names the one it replaces. |
| `PROMPT_JOURNAL.md` | One entry per prompt Debra gives: date, the prompt, what was produced, and a line "What Debra changed and why:" left for her to fill in. |
| `docs/walkthroughs/<feature>.md` | One request traced end to end: file, method, what happens, which spec item. |
| `docs/VERIFICATION.md` | Each significant generated component, the test that exercises it, one change Debra might consider. |
| `docs/TECH_DEBT.md` | Each shortcut: what, why, cost if left, how to repay. |
| `docs/KNOWN_LIMITATIONS.md` | What is not built, with SRS numbers, and the limits of what is. |
| `docs/evidence/` | Test output, curl transcripts, SBOM, Trivy output. |
| `CHANGELOG.md` | One line per user-visible change. |

## Commits
- Prefix `[AI-assisted]` for your work. Debra's own commits use `Human-written:`.
- Name the run and decision numbers in the message, for example
  `[AI-assisted] run 05-lockout: lock after ten failures (D-69)`.
- Never force-push.
