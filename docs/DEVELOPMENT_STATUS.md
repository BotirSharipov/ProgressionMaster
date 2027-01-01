# Development status

1.3.0, 2026-12-31, on branch `feature/1.1.0`. Unit tests, backend tests and the in-game test pass; the interface was checked at 854x480 to 2560x1440 and GUI scales 1 to 4.

## Needs the owner
1. Register a Hypixel application (`backend/README.md`). Without its key no profile can be imported.
2. Decide where the backend runs and deploy it. Nothing was deployed and no cost was caused.
3. Try one import and one `/pcheck <player>` with real accounts and compare a few values with the game.
4. Merge and push `feature/1.1.0`.

## Not verified on live Hypixel
**Profile import and player check.** On 2026-12-29 one real answer was fetched through the backend and mapped outside the game: all 129 Rift entries were read. A complete import inside the game has not been confirmed; everything else was tested only with invented answers. Wrong or renamed fields would show up as unavailable areas or under "unknown fields" in `/pm debug`.

Everything below follows wiki captures and SkyHanni's patterns, but no live session was available:
- Menu titles and lore of Slayer, Trophy Fish, Garden, Dungeoneering and essence shops
- The tick and cross marks in "Ways to Level Up" after recent menu changes
- Level-up messages for garden milestones and SkyBlock Level
- The Bestiary level-up message. That it has a border and a title on its own line comes from SkyHanni's `CompactBestiaryChatMessage`; the wording of the family line ("Zealot XI➡XII") is assumed
- Profile symbols in the tab list
- SkyBlock item models with the server resource pack
- Behaviour next to Sodium, Lithium, ImmediatelyFast, SkyHanni, Skyblocker and Mod Menu. There are no mixins, so conflicts are unlikely, but none of them was run together with this mod.

If a menu does not match, nothing is recorded from it. Turn diagnostics on, use `/pm debug capture`, and load the file with `MenuCapture.read` in a test.

## Known limits
- See `FEATURE_MATRIX.md` for limits per area and unexplained XP differences.
- Equipment is ranked by base stats. For owned items reforges, books and stars are calculated; enchantments, gemstones and master stars are listed without a score; abilities, set bonuses and pets are not evaluated.
- Whether a pet is at its maximum level is read from the menu only.
- 58 Rift tasks and some museum specials have no published instructions.
- Anyone who knows an account id could query a public backend for it, as on public profile sites.
- Not tracked: RNG meters, personal records, individual Fairy Soul locations, Kuudra gear upgrades per piece, cosmetics.
- Bestiary kills between two level-ups are not counted, so the kills left are an upper limit. "Easiest" compares them with the fifth tier of the family's ladder; it is not a measured time. The optional Bestiary tab list widget would give exact counts ("Ghost 21: 29,614/40,000") but is not read.
- Accessory recombobulation is only visible through Accessory Power.
- Time estimates need at least three minutes of observed progress on the same objective.
- Yearly events and the Great Spook have no calculable date.
- Interface text is English only.

## Next steps
1. Play a session with each menu open once and compare with `/pm debug` (known values should rise).
2. Replace the constructed fixtures in `TrackingTest` with real captures.
3. Clear up the remaining caps in `FEATURE_MATRIX.md`.
