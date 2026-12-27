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

**Threads.** The client thread owns `ProfileData`. When something changes, `App` copies it and a worker builds a `View` holding all results. The interface only reads finished views, so drawing never waits. Prices and the mayor use their own threads, files are written by one background thread.

**States.** `Evaluator` gives each objective one of eight states. A requirement check has three answers: met, unmet, unknown. Unknown never locks and never completes anything.

**Dependencies.** Requirements form a graph over (objective, value). The validator follows it per tier and rejects cycles and unknown references. `Roadmap` walks it to list missing steps in order and picks the closest of several alternatives.

**Score.** `Recommender` rates each open objective from 0 to 1 on XP, cost, closeness, content it opens and permanent stats. The score is the average weighted by focus mode and sliders. Missing cost or time counts as 0.3, below average, and is named in the explanation.

**When a new value replaces an old one** (`Tracker`): higher always wins. A lower exact value only replaces manual, item-based or derived values, or accessories and pets, which can be sold. A value read from a menu cannot be lowered by a later misreading.

**Storage.** `config/progressionmaster/profiles/<account>/<profile>.json`, written atomically with a `.bak`. Damaged files are moved aside, never deleted. Files carry a schema version and are migrated.

**Dataset updates.** Put a dataset folder at `config/progressionmaster/dataset/incoming`. On the next start it is checked (checksums, schema, references, cycles) and becomes `current`; the one before is kept as `previous`. A broken update is ignored and the last working data is used. Nothing is downloaded automatically and data files are only parsed, never executed.
