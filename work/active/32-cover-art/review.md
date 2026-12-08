# Review: 32-cover-art

Independent review of `git diff main..HEAD` on `run/32-cover-art` (5db18ef). Read-only; nothing run
against Docker except a read-only `curl` of the home page to measure its size.

## Verdict

**Changes required: 1 blocker, 3 should-fix, 7 nits.** The web side (CoverResolver,
CoverController, records, templates, tests) is sound and explainable. The import script does not do
what the idea, spec, D-118, the script header and AI_DISCLOSURE.md say: macOS `sips` ignores
`--cropOffset 0 0`, so every committed cover is a **centre** crop, not a top crop.

## Findings

### 1. blocker: `--cropOffset 0 0` is a no-op, so covers are centre-cropped
`scripts/import-covers.sh:81`

**Problem.** On this Mac (macOS 26.3.1) `sips` treats an offset of `0 0` as "no offset" and crops
from the centre. I reproduced it twice:
- On a synthetic 60 x 160 image with 40 red rows at the top, `sips --cropOffset 0 0 -c 80 60` gives
  0 red rows, the same as plain `-c 80 60`. `--cropOffset 0 1` gives all 40 red rows. `--cropOffset 1 0`
  gives 39 red rows, with x kept at 0. So the arguments are `y x`, and only the pair 0,0 is ignored.
- `cover-originals/quiet-harbor-lights.png` run through a plain centre crop (`sips -c 1365 1024`,
  `-z 800 600`, JPEG 80) has the **same md5** as the committed
  `static/covers/quiet-harbor-lights.jpg`.

So the 10 committed covers lose about 85 px (of 1536) at the top and keep the "empty by design"
bottom. That contradicts idea.md, spec.md ("offset 0,0"), D-118, the script's own comments (lines
10, 14, 80) and `docs/AI_DISCLOSURE.md:55` ("crops each original to 3:4 from the top"). AC-4 checks
only the output dimensions, which is why the tests did not catch it.

**Fix.** Avoid the 0,0 sentinel. Pass an offset that is not 0,0 and tell the reader why in a
comment. The simplest choice: when the crop keeps the full width (the usual case for 1024 x 1536
originals), use `--cropOffset 0 1`. It starts at row 0, and with a full-width crop the 1 px x
offset shifts the picture by one column. When the crop keeps the full height (a wide original),
use `--cropOffset 1 0`. Either way at most one pixel line is lost, which is invisible after the
resize. Check the edge column or row on real output, then record this as an assumption.

Then add an acceptance check that uses a two-colour synthetic image like the one above and
asserts that the output's top row is the original's top colour. After the fix, re-import the 10
covers. The skip rule would otherwise keep the wrong files, so `touch cover-originals/*` first, or
delete the outputs. Then regenerate the evidence.

### 2. should-fix: `expect_text` on the whole home page can fail through SIGPIPE
`scripts/flow-check.sh:201-202` (helper at `:91-98`)

**Problem.** `expect_text` runs `printf '%s' "$haystack" | grep -qF` under `set -o pipefail`. The
home page is about 18.5 KB now (measured), which is above macOS's initial 16 KB pipe buffer, and
`src="/covers/` appears in the first card. `grep -q` can exit before `printf` has finished writing.
`printf` then gets SIGPIPE (status 141), and the check reports FAIL although the text is there. The
failure is intermittent. The same file already works around this on line 188 with `head -c 300`,
and this run's `acceptance.sh:315` uses a here-string for this exact reason.

**Fix.** Change `expect_text` and `expect_match` to use a here-string, for example
`grep -qF -- "$needle" <<< "$haystack"`, which needs no pipe. That fixes every caller, and the
`head -c 300` workaround and its comment can then go.

### 3. should-fix: a `sips` failure aborts the import with no report
`scripts/import-covers.sh:81-87, 132`

**Problem.** `dimensions` guards its own `sips` call with `|| true`, but the `sips` calls inside
`crop_and_resize` do not. Under `set -e`, one file that `sips` can read but cannot convert stops
the whole loop: for example a truncated PNG, an unsupported WebP variant, or a full disk. The
script then prints no `Imported`/`Unknown names` report, and the covers already written are never
counted. If a partial `$dest` is left behind, it is newer than its original, so the next run skips
it as "unchanged".

**Fix.** Write `if ! crop_and_resize ...; then failed="$failed $name"; rm -f "$dest"; continue; fi`
and add a `Failed:` line to the report. Inside the function, add `|| return 1` after each `sips`
call: `set -e` is switched off in a function called from an `if`, so the function must stop
itself.

### 4. should-fix: the game page can show a different generated cover than the grid
`web-frontend/src/main/java/com/gameflix/web/dto/GameDetail.java` (`coverUrl()`), with
`FavoriteGame` and `PlayedGame`

**Problem.** Only `GameSummary` has the slug. The other three records resolve from `coverImage`,
and anything that is not `/covers/<slug>.jpg` or `https://...` becomes the key `game`. An
administrator can enter any non-blank text (`AdminGameRequest:44`): `http://...`, `/img/x.png`, or
a typo. For such a game the grid shows `/covers/generated/<slug>.svg`, while the game page,
favorites and history all show `/covers/generated/game.svg`, a different picture. Seed data is not
affected: all 100 entries use `/covers/<slug>.jpg`.

**Fix.** Either add `slug` to Catalog's `GameDetailResponse` and the web `GameDetail`. That is a
one-field change, Jackson already ignores unknown fields, and it makes the detail page consistent.
Or, as the smaller option, record this as a known limitation in assumptions.md, since run 33 lays
these pages out anyway. Separately, state whether `http://` covers should pass through like
`https://`. At the moment they are silently replaced.

### 5. nit: committed covers that turned out over 200,000 bytes
`docs/evidence/run-32-cover-art.txt` and `scripts/import-covers.sh:88`

`clockwork-greenhouse.jpg` is 203,448 bytes. That is under the script's limit of 204,800 bytes
(200 KiB) but over "200 KB" read as 200,000 bytes. Either say "200 KiB (204,800 bytes)" in the
script comment and in the evidence, or use 200000. Also, when the cover is still too big at
quality 60 the loop keeps it without telling anyone. Print a warning line in that case.

### 6. nit: evidence block 3 is a cut-down report
`docs/evidence/run-32-cover-art.txt:37-39`

After the `touch` re-import, the report stops at `Skipped as unchanged: 9`. The `Unknown names`,
`Not images` and `Games still without a cover` lines are missing. Paste the full output, or mark the
block as an excerpt. The block will need regenerating after finding 1 anyway.

### 7. nit: some extensions are skipped without a word
`scripts/import-covers.sh:99-102`

A file such as `ember-wastes-run.heic`, `.gif` or `.tiff` is skipped without being mentioned. The
idea says "a file that is not an image is reported". Add it to the report as `Not supported:`, or
add it to `Not images`.

### 8. nit: the report is ambiguous for names with spaces, and duplicate slugs are not caught
`scripts/import-covers.sh:119, 123`

The lists are built by joining names with spaces, so `my cover.png` looks like two names in the
report. Joining with `, ` would fix this. Also, `foo.png` and `foo.jpg` both map to `foo.jpg`, and
which one wins depends on glob order and file times. Reporting the second one as a duplicate would
make this visible.

### 9. nit: A-1's reason should be checked
`work/active/32-cover-art/assumptions.md` (A-1)

Thymeleaf 3.1's restriction mainly applies to `T(...)`, `new` and request parameters. Calls like
`${@bean.method()}` normally still work in `th:src`. The static-method design is fine and easy to
explain, but now the dto package depends on a class in `com.gameflix.web` that looks things up on
the classpath. If the error really came from something else in the expression, record what that was
so Debra can explain the choice on camera. If it did not, leave the design as it is.

### 10. nit: tests for the three other pages
`web-frontend/src/test/java/com/gameflix/web/CoverImagesWebTest.java`

The rendering tests only cover the catalog grid. The game page, favorites and history are checked
only by a grep for `th:src="${x.coverImage}"`. One `MockMvc` test of the game page would also
cover finding 4. Asserting the `<img>`'s `src` and alt `"<title> cover"` is enough.

### 11. nit: `wide()` is unused
`CoverResolver.wide` is tested but no page calls it yet. That is fine for run 33. Say so in its
Javadoc ("used from run 33") so a reader is not puzzled.

## Checked and fine
- **CoverController.** The slug is matched against `[a-z0-9-]{1,80}` before use and is never
  written into the SVG. All markup is constant strings, so nothing can be injected. The content
  type `image/svg+xml` is set explicitly, the cache header is written as text (A-3), and GET
  mappings also answer the flow check's HEAD requests. `floorMod(hash / 8, 4)` gives 32
  independent combinations.
- **CoverResolver.** `../` and upper-case slugs cannot reach the classpath lookup, and the tests
  cover this.
- **Jackson.** `coverUrl()` is not a record component and has no `get` prefix, so it is not
  serialized. These records are only ever deserialized in web-frontend anyway. The new `slug`
  field in `GameSummary` is filled from Catalog's summary, which already sends it.
- **Templates.** No direct `coverImage` image remains in any template, including the admin pages.
  The "Popular on GameFlix" list has no images, and neither has the play page. The alt text is
  "<title> cover" everywhere.
- **Import script.** It handles upper-case extensions (`tr`), spaces in names (quoted), an empty
  folder, a missing folder (exit 0) and missing tools (exit 1). The `$((x + 1))` counters are safe
  under `set -e`. For a wide crop of a tall image, the arithmetic gives a 1024 x 576 top crop. This
  will be correct once finding 1 is fixed.
- **Repository and code style.** `.gitignore` lists `cover-originals/` and no original is tracked.
  There is no `var` and no stream chain in the main code. The disclosure section matches D-116,
  apart from the "from the top" claim (finding 1).

## Fixes (Claude Code, after the review)
1. **Blocker, centre crop:** fixed. Offset `0 1` (full width) or `1 0` (full height), with a
   comment; all ten originals touched and imported again (each cover now equals a top crop of its
   original); acceptance check "the cover keeps the top of the original" added, and confirmed to
   FAIL on the old script; evidence rewritten (A-8).
2. **Flow-check SIGPIPE:** fixed in `expect_text` and `expect_match` (here-strings), which covers
   every caller; no expect line changed.
3. **One bad image stops the import:** fixed. Each `sips` call returns on failure; the import
   reports the file under a new `Failed:` line and removes the half-written cover.
4. **Slug on other pages:** recorded in KNOWN_LIMITATIONS and A-9 instead of changing three APIs.
- **Nits:** a warning is printed when a cover is still over 200 KB at quality 60 (5); the evidence
  is rewritten as whole reports (6); the space-in-names limit is a comment in the script (8);
  A-1 now states only what was observed (9). Left: `.heic` and other formats are skipped quietly
  (7: DESIGN.md lists the four formats); two originals for one game (8); rendering tests for the
  game, favorites and history pages (10: covered by the template search and run 35/36 pages);
  `wide()` is used from run 33 (11).
