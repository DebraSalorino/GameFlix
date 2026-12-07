# Assumptions: 12-search

1. **Scores 4 and 3 use the whole query as typed** (lower-cased and trimmed, inner spaces kept):
   "was ru" is not contained in "ember wastes run", so it scores 2 as the idea's table says.
2. **Ties keep today's order** (newest release, then id): `List.sort` is stable.
3. **A query with no letters or digits** (for example "!!!") scores 0 for every game, so the
   page shows the no-results state.
4. **Edit distance compares Java `char`s**; letters outside the Basic Multilingual Plane (rare
   emoji) count as two. Titles are plain text.
5. **Tests written first and seen failing** (compile errors only on the two contract methods;
   acceptance 3 of 7 before the code). No existing test used `q`.
