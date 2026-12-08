# GameFlix visual design

Written 2026-12-07 by Claude (chat) from the direction Debra approved: a dark, streaming-style
game catalog that feels like a real gaming site to a long-time player. It must not copy any
existing site's design. This file is the reference for runs 30 to 37.

The approved mockups are in `docs/design/reference/` (`catalog.dc.html`, `game.dc.html`). They
are design-tool files: read them for structure, spacing, copy and inline styles, but do not copy
their `<x-dc>`, `<sc-for>`, `<sc-if>` tags or `support.js`; rebuild the same look in Thymeleaf.

## Rules for every UX run
1. **Looks change, behaviour does not.** No endpoint, rule, message or route changes unless the
   run's `idea.md` names it.
2. **Keep every piece of visible wording that a test or `scripts/flow-check.sh` asserts.** If a
   design truly needs different wording, change the text and the check together, proving the
   same thing, and log it as a decision.
3. **No outside requests from any page.** No CDN, no web fonts from another host, no remote
   images. Everything is served from `web-frontend/src/main/resources/static/`.
4. **Accessibility is part of done:** landmarks, one `h1` per page, real `button`, `a` and
   `label` elements, a visible focus outline, text contrast of at least 4.5:1 (3:1 for text of
   24px or more), touch targets of at least 44px, nothing conveyed by colour alone. The axe
   gate from run 26 must stay clean.
5. **Works at phone width:** navigation wraps, rows become fewer columns, tables scroll inside
   their own box.
6. **Still no JavaScript** except `static/js/heartbeat.js`.
7. **Explainable:** `gameflix.css` is one file with a commented section per component. Templates
   keep their learner comments.

## Approach
Bootstrap 5.3.3 stays, because all 33 templates already use its classes, but it is self-hosted
and themed: `<html data-bs-theme="dark">`, then `static/css/gameflix.css` overrides Bootstrap's
variables and adds the GameFlix components below. Do not rewrite working forms and tables into
custom markup; restyle them through the theme.

## Design values (CSS custom properties in `:root`)
| Name | Value | Use |
|---|---|---|
| `--gf-bg` | `#0B0D12` | Page background |
| `--gf-surface` | `#151922` | Cards, panels, inputs |
| `--gf-border` | `#1E2430` | Hairlines; `#2A3140` for inputs; `#3A4354` for outline buttons |
| `--gf-text` | `#F2F4F8` | Main text |
| `--gf-text-2` | `#C9CFDA` | Body copy on panels, links |
| `--gf-muted` | `#9AA3B2` | Secondary text (passes 4.5:1 on bg and surface) |
| `--gf-accent` | `#9D8CFF` | The old violet accent; kept as a value, no longer used (D-128) |
| `--gf-focus` | `#B4A7FF` | Focus outline, 2px, offset 3px |
| `--gf-brand` | `#F4511E` | The "FLIX" half of the logo, and the fill for primary actions (with `#0B0D12` text): primary buttons, the active nav underline, checked boxes, the current plan's border, the active page number (D-128) |
| `--gf-warn` | `#FFB547` | Leaving-soon badges and notices (dark text on a filled badge) |
| `--gf-ok` | `#7FE0C4` | Passed checks, success |
| `--gf-danger` | `#FF8A80` | Errors and destructive actions on dark |
| Radius | 10px controls and covers, 14px panels, 16px hero | |
| Spacing | 4, 8, 12, 16, 24, 32, 48 | |

**Type:** headings in Chakra Petch (600 and 700), body in Inter (400, 500, 600), both
self-hosted as woff2 under `static/fonts/` with their OFL licence files. If the files cannot be
downloaded, use `system-ui` for both and record it. Sizes: page title 40 to 60px uppercase for
game titles, section heading 26px, body 15 to 17px, small 13 to 14px. Line height 1.5 for body.

**Logo:** the word GAMEFLIX in Chakra Petch 700, letter-spacing 0.04em: "GAME" in white, "FLIX"
in `--gf-brand`. Text only, no image.

## Components
| Component | Description |
|---|---|
| Top bar | Logo; links Browse, Favorites, History, Plans (signed-in links only when signed in); search box (posts to `/` with `q`); on the right the profile chip (avatar circle, profile name, plan name) or Sign in and Register. Account, Profiles, Switch profile, Admin and Sign out live in a details/summary menu under the chip (no JavaScript). The active link has a 2px brand-colour underline. Wraps on small screens. |
| Cover card | Portrait 3:4 image with 10px radius; plan badge top-left (Essential, Premium, Ultimate as text on `#0B0D12`); title bar across the bottom on `#0B0D12`, Chakra Petch 700 uppercase 17px; below the card the genre in muted text and an optional note ("Leaves Dec 21" in `--gf-warn`, "Played yesterday" in muted). The whole card is one link. On hover or focus the art lifts 4px with a 2px focus-colour ring. One Thymeleaf fragment used everywhere a game is listed. |
| Row | Section heading (26px) with an optional "see all" link, then a grid: `repeat(auto-fill, minmax(170px, 1fr))`, gap 24px 20px. |
| Hero | Panel with 16px radius: left, badges, game title (60px), meta line, short description, Play now or Details, favorite button; right, the game's wide art if it has one, else its cover. |
| Chips | Genre filters as 44px pill links; the selected chip is filled light with dark text. |
| Panel | `--gf-surface`, 1px border, 14px radius, 22px padding. Used for the game page action box, "Your access", plan cards, account sections. |
| Buttons | Primary: brand fill (`--gf-brand`), dark text, brightens slightly on hover, 48px tall, 10px radius. Secondary: 1px `#3A4354` outline, light text. Danger: outline in `--gf-danger`. |
| Forms and tables | Bootstrap's, themed: inputs on `--gf-surface` with `#2A3140` border and 44px height; tables with hairline rows, no zebra stripes; field errors in `--gf-danger` with text, never colour alone. |
| Notices | Success, warning and error alerts as panels with a 1px border in the matching colour and an icon; the grace banner is a warning notice under the top bar. |
| Access checklist | A list of the five access conditions, each with a check or cross icon (with a text alternative), a label and one line of detail. |
| Avatars | The eight existing colours stay; sizes 40px in the top bar, 96px on the picker. |

## Page layouts
- **Catalog `/`** with no search or filter: hero, chips and availability select, then rows
  "Jump back in" (signed in with history), "New on GameFlix", "Last chance to play", "Popular on
  GameFlix", then "All games" as a paged grid. With a search or filter: the result count, the
  chips and the grid only, and the existing no-results state.
- **Game page:** breadcrumb; key art (wide art if present, else the cover beside the details);
  badges, title, meta line; the action panel in one of its states (visitor, no plan, included,
  needs upgrade, not available); leaving-soon and tier-change notices; "About this game" with
  a details list; "Your access" checklist for signed-in users; "More like this" row.
- **Plans:** three plan panels side by side with price, sessions and what tier of games is
  included; the current plan marked; one clear action per panel.
- **Account:** a two-column page of panels: Plan, Billing history, Sessions, Security, Privacy.
- **Profiles picker:** centered "Who's playing?" with large avatar tiles.
- **Sign in, register and other forms:** a single centered panel, 440px wide for sign in and
  register; the other forms and confirmations use a 640px column (`gf-narrow`, D-127).
- **Administrator pages:** the same top bar with an "Admin" label, dense tables, forms in panels.

## Covers
Portrait covers are 600 by 800 JPEG at `static/covers/<slug>.jpg`; optional wide art is 1600 by
900 at `static/covers/wide/<slug>.jpg` (only Saltglass has it). Originals come from ChatGPT
(1024 by 1536 PNG) and stay in the git-ignored `cover-originals/` folder. All 100 games have a
cover file: 66 from ChatGPT and 34 filler covers generated by Claude (chat) (D-129, D-130). A
game with no cover file (for example one added later) gets a generated cover:
flat geometric shapes in a palette chosen from its slug, so the catalog never shows a broken
image.
