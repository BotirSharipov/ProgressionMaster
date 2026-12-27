# Sources

Priority when sources disagree: Hypixel's public resources, then cross-checks against published totals, then wiki mechanic pages, then community repositories. Machine-readable details (URL, date, version, commit, 90+ wiki revisions, license) are in `src/main/resources/assets/progressionmaster/data/sources.json`.

| Source | Used for |
|---|---|
| Hypixel resources API, game version 0.28.0.15 | skills, collections, items, stats, requirements, minions |
| hypixelskyblock.minecraft.wiki | XP tasks and caps, guide stages, chapters, quests, Rift guide, events, consumables, slayer and skill guides |
| NotEnoughUpdates-REPO | recipes, Bestiary, garden, essence shops, pets, museum, contacts |
| SkyShards | shards, fusions |
| SkyHanni-REPO | in-game text formats for the parsers |

`wiki.hypixel.net` redirected automated requests when this was built, so it was not used. The Hypixel forum patch notes, SkyCrypt and Skyblocker were not used as data sources either.

## Disagreements found
| Topic | Finding | Decision |
|---|---|---|
| Slayer level 5 | Task page says 70 XP, slayer pages say 75 | 75, the only value that adds up to the published cap |
| Sven Packmaster V | On the boss page and in the cap, missing from the task table | Included |
| Rift Guide | 63 tasks at the listed 3 XP give 189, the cap is 360 | 3 XP kept and marked unverified |
| Garden visitors | 32 milestones give 96 XP, the task page says 48 | Milestones kept; the game's own total wins once synced |
| Powder and whispers | XP above 600,000 falls on an unpublished curve | Only the linear part is counted; read the rest from the game |
