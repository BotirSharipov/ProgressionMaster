# Coverage

Generated from game data 0.28.0.15 by `tools/coverage_matrix.py`. "Unverified" means a value could not be confirmed by a second source. Every objective can be entered by hand and every open one can be recommended.

| Area | Objectives | Tiers | Unverified | Read automatically from | Known limits |
|---|---:|---:|---:|---|---|
| Accessories | 178 | 435 | 0 | Accessory Bag, seen items | Recombobulated accessories only through the in-game Accessory Power |
| Bestiary | 361 | 5,178 | 0 | Bestiary menus, chat |  |
| Collections | 91 | 792 | 0 | Collection menus, chat |  |
| Combat | 28 | 210 | 0 | Task menu |  |
| Crimson | 13 | 65 | 0 | Task menu | Reputation and Dojo by hand or through task XP |
| Dungeons | 35 | 458 | 0 | Dungeon menus, chat, task menu |  |
| Events | 37 | 1,099 | 0 | Task menu | Yearly events have no calculable date |
| Farming | 75 | 1,307 | 0 | Garden menus, task menu, chat |  |
| Fishing | 43 | 148 | 0 | Trophy Fish menu, chat, task menu |  |
| Foraging | 53 | 1,376 | 1 | Heart of the Forest, task menu |  |
| Hunting | 347 | 3,507 | 0 | Hunting Box, Attribute Menu | Safari and hunting milestones only by hand |
| Mining | 78 | 2,217 | 0 | Heart of the Mountain, task menu |  |
| Minions | 73 | 844 | 0 | Crafted Minions menu, task menu |  |
| Museum | 987 | 987 | 0 | Museum menus, chat | Counts only after Your Museum was opened |
| Pets | 93 | 465 | 0 | Pets menu | Price of pets unknown |
| Quests | 277 | 482 | 0 | Task menu, Abiphone | Scrolls, quests and chapters mostly by hand unless the task menu lists them |
| Rift | 130 | 181 | 0 | Task menu totals | Single guide tasks only through an import or by hand |
| Skills | 12 | 607 | 0 | Your Skills menu, chat, tab list |  |
| Slayers | 12 | 78 | 0 | Slayer menu, task menu, chat |  |

## XP check

121 XP tasks with a published total of 62,577 XP. 110 match their cap exactly; 61,696 XP (99%) is attributed to single objectives. Once a task was seen in the in-game menu, its real numbers are used instead.

| Task | Attributed | Published cap | Reason |
|---|---:|---:|---|
| Museum Progression | 3,699 | 3,698 | Two sources differ by 1 |
| Accessory Bag | 1,460 | 2,304 | The cap includes recombobulated accessories, Abicase and Rift Prism power. That explains about 2,125; the rest is unexplained |
| Pet Score | 1,662 | 1,575 | Probably pets newer than the wiki cap |
| Craft Minions | 3,621 | 3,443 | The API lists more minion tiers than the cap covers |
| Fast Travels Unlocked | 555 | 405 | The cap covers 27 scrolls, the wiki lists 37; which ones count is unknown |
| Safari Essence Shop | 416 | 414 | Published total differs by 2 |
| Bestiary Progress | 5,637 | 5,635 | Differs by 2 |
| Garden Visitors Served | 96 | 48 | The wiki cap covers 16 of 32 milestones |
| Center of the Forest | 250 | 255 | The wiki's tiers add up to 250 |
| Abiphone Contacts | 870 | 850 | Two more contacts listed than the cap covers |
| Complete Objectives | 170 | 202 | Not every counted quest has a published XP value |

## SkyBlock Guide

1,615 guide entries are linked to objectives. 42 are shown as text because their name could not be matched, mostly Museum Progression, Accessory Bag, Collect unique Mob Types.

## Where progress comes from

Counted over all 2,923 objectives of the dataset. "Two readers" means at least two independent open-source projects read the same field; none of it was checked against a live request.

| Way | Objectives |
|---|---:|
| Import, field confirmed by two readers | 1,994 (68.2%) |
| Import, field known from one reader or only partly usable | 142 (4.9%) |
| Import, through decoded inventories | 155 (5.3%) |
| Worked out from other objectives | 22 (0.8%) |
| No import field known | 610 (20.9%) |
| Read passively from menus, chat or the tab list | 2,290 (78.3%) |
| Only by hand | 111 (3.8%) |
| Only by hand, optional completionist entries | 340 (11.6%) |
