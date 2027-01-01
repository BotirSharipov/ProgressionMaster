# ProgressionMaster

Client-only Fabric mod for Minecraft 26.2: Hypixel SkyBlock progress tracking, recommendations and goal planning. Read `docs/DEVELOPMENT_STATUS.md` first when resuming.

## Versions
Minecraft 26.2 (unobfuscated, Mojang names, no mappings), Java 25, Loader 0.20.1, Loom 1.20.2, Fabric API 0.161.2+26.2, Gradle 9.9.4. All in `gradle.properties`.

## Commands (Git Bash; `.\gradlew.bat` in PowerShell)
- `./gradlew compileClientJava -q` quick check (10 s)
- `sh tools/check.sh` unit tests and the in-game test side by side (about 70 s); screenshots in `build/run/clientGameTest/screenshots`
- `python tools/testfail.py` failures of the last unit test run, grouped
- `(cd backend && npm test)` backend tests; `UPDATE_FIXTURES=1` rewrites `src/test/resources/api` after the mapping or `fields.json` changed
- `./gradlew build` release jar in `build/libs`
- `python tools/generate_dataset.py [--refresh]` regenerate data and `docs/coverage.json`; then `python tools/coverage_matrix.py`

## Layout
- `src/main`: pure Java, no Minecraft imports. `data` (dataset, validation), `engine` (evaluation, roadmap, costs, ranking, goals, gear, shards), `track` (menu, chat and tab parsers, `Tracker`), `sync` (import: payload, mapper, decoder, service), `profile`, `calendar`, `price`, `storage`, `search`, `config`.
- `src/client`: `App` wires services, `View` is one immutable result, `game` reads the client, `ui` is an immediate-mode toolkit (`Ui`) with one class per page.
- `src/gametest`: in-game test and the mock profile. Mock data never ships.
- `backend`: optional import service (Cloudflare Worker or Node, no dependencies) with an invented upstream in `mock`.
- `tools`: dataset generator; `api_map.py` holds the API field rules; `curated/` holds the only hand-written data (event dates, advice).

## Rules
- Passive only: never send packets, clicks or commands.
- API keys live only in the backend's environment. Imports start when the player asks, and once by themselves for a profile that was never imported (`autoImport`); never on a timer. Lookups of other players only on request.
- An API field that is missing is unknown, not zero, unless its rule says `zero`. Imports create no milestones or session XP. Precedence rules: `docs/API_INTEGRATION.md`.
- Looked-up players (`PlayerLookup`, `PlayerPage`) stay in memory and read-only; never write them to `ProfileManager`.
- Never claim the import or lookups work live: they were only tested with invented answers.
- Unknown is never incomplete and an unknown price is never 0. `Evaluator.Check.UNKNOWN` must stay distinct from `UNMET`.
- Nothing is recorded until the server names the profile.
- The client thread owns `ProfileData`; workers get `ProfileData.copy()`.
- Game facts belong in the generator with a source, not in Java. Never invent values; list disagreements as warnings.
- XP per task is compared with the published cap. Do not hide a mismatch, explain it in `docs/PROGRESSION_DATA.md`.
- No mixins so far; use Fabric events.
- Changing a stored class: bump its schema, add a migration and a test.
- Look at the screenshots after visual changes.
