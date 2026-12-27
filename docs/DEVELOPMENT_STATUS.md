# Development status

1.0.0, 2026-12-27. All planned phases are implemented. Unit tests and the in-game test pass; the interface was checked at 854x480 to 2560x1440 and GUI scales 1 to 4.

## Not verified on live Hypixel
Everything below follows wiki captures and SkyHanni's patterns, but no live session was available:
- Menu titles and lore of Slayer, Trophy Fish, Garden, Dungeoneering and essence shops
- The tick and cross marks in "Ways to Level Up" after recent menu changes
- Level-up messages for Bestiary, garden milestones and SkyBlock Level
- Profile symbols in the tab list
- SkyBlock item models with the server resource pack
- Behaviour next to Sodium, Lithium, ImmediatelyFast, SkyHanni, Skyblocker and Mod Menu. There are no mixins, so conflicts are unlikely, but none of them was run together with this mod.

If a menu does not match, nothing is recorded from it. Capture its text and add a case to `TrackingTest`.

## Known limits
- See `FEATURE_MATRIX.md` for limits per area and unexplained XP differences.
- Equipment is ranked by base stats. Enchantments, reforges, gemstones, stars and potato books are not evaluated.
- Not tracked: RNG meters, personal records, individual Fairy Soul locations, Kuudra gear upgrades per piece, cosmetics.
- Accessory recombobulation is only visible through Accessory Power.
- Time estimates need at least three minutes of observed progress on the same objective.
- Yearly events and the Great Spook have no calculable date.
- Interface text is English only.
- No profile import: it would need an approved Hypixel application (`API_INTEGRATION.md`).

## Next steps
1. Play a session with each menu open once and compare with `/pm debug` (known values should rise).
2. Replace the constructed fixtures in `TrackingTest` with real captures.
3. Clear up the unexplained caps in `FEATURE_MATRIX.md`.
