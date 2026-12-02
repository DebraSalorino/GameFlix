# AI disclosure

**Student:** Debra Salorino · **Course:** HCDD 412, Penn State · **Project:** GameFlix final build

## Which AI tools were used, and for what

| Tool | Used for |
|---|---|
| Claude (Anthropic), in the claude.ai chat | Turning Debra's SRS, user stories, architecture, endpoint and ERD documents into `docs/SPEC.md` and `CLAUDE.md`; earlier course deliverables and the decision log (decisions D-01 to D-26). |
| Claude Code (Anthropic), on Debra's Mac | Writing, building and testing the code in this repository from `docs/SPEC.md`, phases 0 to 6, in one unattended run on 2026-12-02 (decision D-25): the changes to `auth-service`, all of `catalog-service`, `subscription-service` and `web-frontend`, `compose.yaml`, the CI workflow, the scripts, and the documents in `docs/`. |

`auth-service` started as a copy of Debra's graded `gameflix-auth-service` repository, which was
itself AI-assisted and documented there (its `README.md` and `PROMPT_JOURNAL.md` are kept in
`auth-service/`).

## What the human did
- Debra wrote the requirements (SRS, user stories, architecture, ERD) that the specification
  comes from, chose the scope and the unattended run, and made the decisions marked "Debra" in
  `DECISION_LOG.md`.
- Debra reviews the generated code against `docs/SPEC.md` using `docs/walkthroughs/` and
  `docs/VERIFICATION.md`, checks the browser gates listed in `docs/STATUS.md`, and must be able to
  explain every line before the video (course rule A-14).
- Changes Debra makes are committed with the prefix `Human-written:` and recorded in
  `PROMPT_JOURNAL.md` under "What Debra changed and why".

## How the AI's work was checked
- 54 automated tests (JUnit 5, Mockito, MockMvc), all passing: `docs/TEST_REPORT.md`.
- Each phase's gate checked with real requests (curl) against the running services and saved in
  `docs/evidence/phase-0.txt` to `phase-5.txt`.
- A clean clone was started with the scripts and re-checked inside Docker.
- Supply chain: CycloneDX SBOMs (Syft) and a Trivy scan that fails on CRITICAL findings. The scan
  caught four CRITICAL Tomcat vulnerabilities, which were then fixed.
- Bugs the checks caught and that were fixed are recorded in the evidence (for example the play
  page's `session` name clash in `docs/evidence/phase-4.txt`).

## Where every AI decision is recorded
- `DECISION_LOG.md`: every choice the specification left open, with alternatives and who proposed
  it. Claude Code's proposals stay "Pending review" until Debra accepts them.
- `PROMPT_JOURNAL.md`: each prompt Debra gave and what came out of it.
- Commit messages: `[AI-assisted]` prefix, the SPEC items and decision numbers.
- `docs/TECH_DEBT.md` and `docs/KNOWN_LIMITATIONS.md`: what the AI cut short or left out, and why.

## Limits of the AI's own checks
- Claude Code could not open a real browser, so the look, keyboard use and screen-reader use of
  the pages are for Debra to check.
- Claude Code could not read the GitHub Actions results (no `gh` command; private repository).
- SRS requirement numbers for deferred features were not available to Claude Code, so it left
  them blank rather than guess; Claude (chat) later supplied them from the SRS and they were
  filled in on 2026-12-02 (`docs/KNOWN_LIMITATIONS.md`).
