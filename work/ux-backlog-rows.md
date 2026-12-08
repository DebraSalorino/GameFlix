# Rows to append to work/backlog.md (UX backlog, runs 30 to 37)

Append these rows to the table in `work/backlog.md`, after the last existing row. Move each
`work/assets/ux-runs/<slug>/` folder to `work/active/<slug>/`. Every run follows
`work/RUN-PROTOCOL.md` and `docs/design/DESIGN.md`.

| 30 | 30-design-foundation | Self-hosted Bootstrap and fonts, the dark GameFlix theme, new top bar and footer, screenshots script | DESIGN.md | all of 01 to 29 that are done | queued |
| 31 | 31-catalog-data | 100 games and 11 genres seeded from a data file; home-page rows endpoint | DESIGN.md | 30 | queued |
| 32 | 32-cover-art | Cover import script, covers served from the app, generated fallback covers | DESIGN.md | 31 | queued |
| 33 | 33-catalog-page | The catalog page: hero, chips, rows, cover cards, paged grid | DESIGN.md | 32 | queued |
| 34 | 34-access-explain | An endpoint that explains the access decision without starting a session | DESIGN.md | 30 | queued |
| 35 | 35-game-page | The game page with the action panel and "Your access" checklist | DESIGN.md | 33, 34 | queued |
| 36 | 36-account-and-plans | Plans, checkout, account, profiles, favorites, history and play pages | DESIGN.md | 33 | queued |
| 37 | 37-admin-and-polish | Administrator pages, remaining forms and error pages, consistency pass, documents | DESIGN.md | 35, 36 | queued |

## Decision log rows to append (use the next free numbers)

| # | Date | Decision | Why | Alternatives considered | Proposed by | Status |
|---|------|----------|-----|-------------------------|-------------|--------|
| D-next | 2026-12-07 | Visual direction: a dark, streaming-style game catalog, original to GameFlix, as mocked up in `docs/design/reference/` and specified in `docs/design/DESIGN.md`. Violet accent; the "FLIX" half of the logo in red-orange `#F4511E`. | Debra: the release 2 pages "have the essence of Windows 95"; it should feel like a real gaming catalog to a long-time player. | A light storefront look; a middle option. | Debra (direction and logo colour); Claude (chat) (mockups and design values) | Accepted |
| D-next | 2026-12-07 | The catalog grows from 12 to 100 invented games and from 6 to 11 genres (adds Racing, Horror, Simulation, Platformer, Shooter). The 12 original games keep their order, ids and demo cases. Seed data moves from Java code to `seed/games.json`. | A dozen games cannot fill a catalog page; a data file makes adding a game a one-row edit. | 48 to 60 games; keep six genres. | Debra (100 games); Claude (chat) (the list and data) | Accepted. Titles and studio names were invented by Claude and not checked against real games. |
| D-next | 2026-12-07 | Cover art is generated with ChatGPT from prompts written by Claude (chat) (`docs/design/gameflix-games.csv`, column `art_prompt`), then chosen by Debra. Replaces the placeholder image URLs of D-23; the rule against real products' names and artwork stays. | Debra wanted unique graphics for each game. | Generated vector covers only; licensed stock images. | Debra | Accepted. Debra accepted the first ten as generated, including two with small emblems that Claude flagged. Goes in the AI disclosure. |
| D-next | 2026-12-07 | Bootstrap 5.3.3 stays, self-hosted with its dark theme, under one GameFlix stylesheet. | All 33 templates already use Bootstrap classes; rewriting them by hand would not fit before Dec 8. Reverses Claude (chat)'s earlier advice to use a hand-written stylesheet with no framework. | Remove Bootstrap and hand-write all styles. | Claude (chat) | Pending review |
| D-next | 2026-12-07 | Covers are cropped from the top to 3:4, resized to 600 by 800 JPEG and committed; originals are not. A game with no cover file shows a generated geometric cover. | Full-size PNGs would add over 200 MB; the bottom of each image is empty by design; the catalog must never show a broken image while art is still being made. | Commit originals; leave gaps. | Claude (chat) | Pending review |
| D-next | 2026-12-07 | The game page's "Your access" panel is filled by a new read-only endpoint that runs the same five condition methods as a play request and starts no session. | The panel must never disagree with the real decision, so it reuses the decision's own methods (E-3). | Recompute the conditions in the frontend. | Claude (chat) | Pending review |
| D-next | 2026-12-07 | The home page's rows come from one new Catalog endpoint, `GET /api/v1/games/rows`. | One call, rules in `GameService` where they can be unit-tested. | The frontend fetches every game and groups them. | Claude (chat) | Pending review |
