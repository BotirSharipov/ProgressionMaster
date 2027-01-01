# Bestiary at a glance

Approved 2026-12-31 in conversation.

**Why:** see quickly which Bestiary families are closest to, or easiest to bring to, their next tier.

**Approaches:** A, only the page; B, only the HUD; C, both. C was chosen: the HUD for a glance, the page for the full list.

**Decided**
- Kills are loaded by one automatic import per profile, which can be turned off. During play only level-ups in chat are followed, not single kills.
- After a level-up the kills are the minimum of that tier, so the kills left are shown as "up to".
- Orders: *Easiest* (default) and *Closest*. Finished families are hidden, locked and out of season ones follow with the reason, unread ones come last as "Not synced".

**Left to the builder**
- *Easiest* divides the kills left by the kills of the family's fifth tier, the highest that every ladder has.
- The page shows one list at a time; *All families* opens the earlier checklist.
- The HUD uses the order chosen on the page and lists only families that can be worked on now.
- Names shared by two islands (Bat, Enderman) are resolved by the island in the tab list, otherwise skipped.
- A failed automatic import waits for the next game start.

**Parts:** `engine/BestiaryRanking`, `track/TextParser` (message block), `App.importOnce`, `ui/BestiaryPage`, `ui/HudRenderer`.
