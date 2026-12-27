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

For the API mapping, Hypixel's published API description was compared with the field names that SkyCrypt, NotEnoughUpdates, SkyHanni and Skyblocker read. Only field names were taken, no code. `docs/api_mapping.json` names the readers per rule.

## Disagreements found
| Topic | Finding | Decision |
|---|---|---|
| Slayer level 5 | Task page says 70 XP, slayer pages say 75 | 75, the only value that adds up to the published cap |
| Sven Packmaster V | On the boss page and in the cap, missing from the task table | Included |
| Rift Guide | The wiki lists 63 tasks, the cap is 360 XP | NEU's list of task ids has 120 entries; at 3 XP each that is 360 |
| Safari milestones | The task page only says "1 to 10 XP" | The menu copied on the wiki page Andrea/UI has 10 milestones for each of 4 biomes, 220 XP in total like the cap |
| Bestiary | NEU uses short brackets for huntable creatures | Their wiki pages use ten-tier "Hunting" brackets; with them the total is 2 XP from the cap |
| Common accessories | Hypixel's item list leaves the rarity out for common items | Treated as common. Version 1.0.0 dropped them |
| Garden visitors | 32 milestones give 96 XP, the task page says 48 | Milestones kept; the game's own total wins once synced |
| Powder and whispers | XP above 600,000 falls on a curve the wiki does not give | Formula from NotEnoughUpdates; it reaches the published caps of 1,942 and 620 exactly |
