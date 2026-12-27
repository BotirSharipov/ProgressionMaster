# ProgressionMaster

A Fabric mod for Minecraft 26.2 that answers one question for Hypixel SkyBlock: **what should I do next, and why?**

It reads your progress from the menus you open, compares it with over 2,800 sourced objectives, and ranks what is worth doing. It is passive: it never clicks, moves, sends commands or talks to the server.

## Install
1. Install [Fabric Loader](https://fabricmc.net/use/) 0.20.1 or newer for Minecraft 26.2 (Java 25).
2. Put [Fabric API](https://modrinth.com/mod/fabric-api) for 26.2 and `ProgressionMaster-1.0.0+26.2.jar` into your `mods` folder.
3. Mod Menu is optional.

## First steps
1. Join SkyBlock. The header shows "Tracking" once the server has named your profile.
2. Open **SkyBlock Menu > SkyBlock Leveling > Ways to Level Up** and click through its categories. This covers most XP tasks.
3. Open Your Skills, Collections, Bestiary, Your Museum, Pets, Accessory Bag, Slayer, Heart of the Mountain and the Hunting Box for details.
4. Press **P** or type `/pm`.

P is also Minecraft's Social Interactions key. Change one of them under Options > Controls; the settings page warns you while they collide.

Anything the mod cannot read can be entered by hand: open an objective and choose *Edit progress*. Each value shows where it came from, how old it is and how reliable it is. Values nobody has read yet say "Not synced" and are never counted as missing.

## What it does
- **Recommendations** with 16 focus modes and five priority sliders. Hover a card to see how its score was made.
- **Goals**: pick any objective, a whole area or a SkyBlock level and get the steps in a workable order.
- **SkyBlock Levels**: XP per task and a sortable list of everything that still gives XP.
- **Progression Guide**: the seven official stages.
- **19 checklists**, from Skills and Museum to Kuudra and the Rift, each with filters, sources and wiki links.
- **Equipment** by activity, with requirements and prices. **Economy** with a budget and your own coin rates.
- **Daily tasks and events** with the SkyBlock calendar and the current mayor.
- **HUD** with pinned objectives (`/pm hud`).

## Commands
`/pm` (or `/progressionmaster`) opens the dashboard. Also: `guide`, `next`, `xp`, `goals`, `search <text>`, `daily`, `sync`, `config`, `hud`, `debug`, `help`.

## Privacy and rules
Progress is stored in `config/progressionmaster` on your computer. There is no telemetry. The mod downloads public prices and the current mayor; both can be turned off, and nothing about you is sent.

ProgressionMaster is unofficial and not affiliated with Hypixel or Mojang. Hypixel lets you use modifications at your own risk; see the [allowed modifications](https://support.hypixel.net/hc/en-us/articles/6472550754962-Hypixel-Allowed-Modifications).

## More
[Architecture](docs/ARCHITECTURE.md), [data and how to update it](docs/PROGRESSION_DATA.md), [coverage](docs/FEATURE_MATRIX.md), [sources](docs/RESEARCH_SOURCES.md), [API use](docs/API_INTEGRATION.md), [status and known limits](docs/DEVELOPMENT_STATUS.md), [licenses](THIRD_PARTY_NOTICES.md).
