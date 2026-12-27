# Architecture

```
menus, chat, tab list, items          tools/generate_dataset.py
            |                                     |
   game/GameWatcher (client)            data/*.json (bundled or update)
            |                                     |
   track/MenuParser, TextParser            data/DatasetLoader + Validator
            |  Reading                            |
   track/Tracker  ->  ProfileData  --copy-->  View (worker thread)
                                               Evaluator -> Progress
                                               Costs, Recommender, GoalPlanner
                                                    |
                                          ui pages, HUD, /pm next
```

Profile import joins at the same place as menus:

```
SyncPage, /pm sync -> ProfileSyncService (own thread) -> backend/ -> api.hypixel.net
                              |
        ProfilePayload -> ProgressionDataMapper (rules: data/api_map.json) -> Reading
                              |                 InventoryDecoder -> OwnedItem
                       ProfileImport (client thread) -> Tracker
```

**Profile identity.** `ProfileManager` names a profile by its SkyBlock id once the server has announced it; the fruit name is only a hint, because names are reused. Every switch raises a generation in `ProfileContext`. Background results and network answers carry the context they started in and are dropped when it changed. Menus are ignored for five seconds after a switch, since they can still show the old profile.

**Threads.** The client thread owns `ProfileData`. When something changes, `App` copies it and a worker builds a `View` holding all results. The interface only reads finished views, so drawing never waits. Prices and the mayor use their own threads, files are written by one background thread.

**States.** `Evaluator` gives each objective one of eight states, shown to the player through `Eligibility`. A requirement check has three answers: met, unmet, unknown. Unknown never locks and never completes anything.

**Dependencies.** Requirements form a graph over (objective, value). The validator follows it per tier and rejects cycles and unknown references. `Roadmap` walks it to list missing steps in order and picks the closest of several alternatives.

**Score.** `Recommender` rates each open objective from 0 to 1 on XP, cost, closeness, content it opens and permanent stats. The score is the average weighted by focus mode and sliders. Missing cost or time counts as 0.3, below average, and is named in the explanation. `ActivityReport` finds the open step that most locked objectives of an activity wait for.

**Level goals.** `LevelSimulator` takes the best open tier, marks it finished in its own maps, checks what that opens and repeats until the level is covered. XP is capped per task, so nothing counts twice. It never touches the profile and stops after 6,000 tiers.

**Equipment.** `GearAdvisor` ranks by published base stats. For owned items it adds reforge, potato books and stars, which have published numbers, and lists gemstones, enchantments and master stars without a score. Abilities and set bonuses are not calculated.

**When a new value replaces an old one** (`Tracker`): things that can be sold or reset follow the latest observation. Permanent progress keeps the higher value; a lower one from the game replaces guesses at once and firm values after a second reading. Trophy rarities and crafted minions can be finished out of order, so tiers after a gap are stored in `extraTiers`. The full table, including imports, is in `API_INTEGRATION.md`.

**Storage.** `config/progressionmaster/profiles/<account>/<profile>.json`, written atomically with a `.bak`. Damaged files are moved aside, never deleted. Files carry a schema version and are migrated.

**Dataset updates.** Put a dataset folder at `config/progressionmaster/dataset/incoming`. On the next start it is checked (checksums, schema, references, cycles) and becomes `current`; the one before is kept as `previous`. A broken update is ignored and the last working data is used. Nothing is downloaded automatically and data files are only parsed, never executed.
