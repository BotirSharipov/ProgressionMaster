# ProgressionMaster

A Fabric mod for Minecraft 26.2 that answers one question for Hypixel SkyBlock: **what should I do next, and why?**

It reads your progress from the menus you open, compares it with over 2,900 sourced objectives, and ranks what is worth doing. It is passive: it never clicks, moves, sends commands or talks to the server.

## Install
1. Install [Fabric Loader](https://fabricmc.net/use/) 0.20.1 or newer for Minecraft 26.2 (Java 25).
2. Put [Fabric API](https://modrinth.com/mod/fabric-api) for 26.2 and `ProgressionMaster-1.3.0+26.2.jar` into your `mods` folder.
3. Mod Menu is optional.

## First steps
1. Join SkyBlock. The header shows "Tracking" once the server has named your profile.
2. Open **SkyBlock Menu > SkyBlock Leveling > Ways to Level Up** and click through its categories. This covers most XP tasks.
3. Open Your Skills, Collections, Bestiary, Your Museum, Pets, Accessory Bag, Slayer, Heart of the Mountain and the Hunting Box for details.
4. Press **P** or type `/pm`.

P is also Minecraft's Social Interactions key. Change one of them under Options > Controls; the settings page warns you while they collide.

Anything the mod cannot read can be entered by hand: open an objective and choose *Edit progress*. Each value shows where it came from, how old it is and how reliable it is. Values nobody has read yet say "Requires synchronisation" and are never counted as missing.

The **Sync** page lists the menus that would still add something.

## Profile import (optional)
Instead of opening every menu, the mod can import your profile from Hypixel's API, but only through a small service that holds an approved API key. **There is no public service yet**, and the import has not been tried against the live API. The code and instructions to run your own are in [backend](backend/README.md). Enter its address on the Sync page, then press *Sync profile* or type `/pm sync`. A profile that was never imported is also imported once by itself when you play it; the settings can turn that off. Your own entries and anything read in game later are kept; differences are listed for you to decide.

## What it does
- **Recommendations** with 18 focus modes and five priority sliders. Each says how to do it, what it gives and how its score was made. Activity modes also name what holds you back.
- **Goals**: pick any objective, a whole area or a SkyBlock level and get the steps in a workable order. Level goals are played through on paper, with unlocks, XP caps and your budget.
- **SkyBlock Levels**: XP per task and a sortable list of everything that still gives XP.
- **Progression Guide**: the seven official stages.
- **19 checklists**, from Skills and Museum to Kuudra and the Rift, each with filters, sources and wiki links.
- **Equipment** by activity, with requirements and prices. For items you own it lists missing reforges, stars, books, gemstones and enchantments, and compares improving with replacing. **Economy** with a budget and your own coin rates.
- **Daily tasks and events** with the SkyBlock calendar and the current mayor.
- **Bestiary** families nearest to their next tier, by effort or by kills left. Level-ups are followed in chat.
- **HUD** with pinned objectives and the next three Bestiary tiers (`/pm hud`).

## Commands
`/pm` (or `/progressionmaster`) opens the dashboard. Also: `guide`, `next`, `xp`, `goals`, `search <text>`, `daily`, `sync`, `sync status`, `sync help`, `config`, `hud`, `debug`, `debug capture`, `help`.

`/pcheck` opens your own progression on the profile you are playing. `/pcheck <player> [profile]` shows another player's, read-only; without a profile name it takes the one they have selected. This needs an import address, like the import.

## Privacy and rules
Progress is stored in `config/progressionmaster` on your computer. There is no telemetry. The mod downloads public prices and the current mayor; both can be turned off. Nothing about you is sent, with one exception you control: if you set an import address, your Minecraft account id and profile id go to that address when you import, and once by itself for each new profile unless you turn that off. Looking up a player sends their name to Mojang and their account id to that address; the result is not saved. `/pm debug capture` saves one menu for a bug report, without names, ids or coordinates, and never uploads it.

ProgressionMaster is unofficial and not affiliated with Hypixel or Mojang. Hypixel lets you use modifications at your own risk; see the [allowed modifications](https://support.hypixel.net/hc/en-us/articles/6472550754962-Hypixel-Allowed-Modifications).

## More
[Architecture](docs/ARCHITECTURE.md), [data and how to update it](docs/PROGRESSION_DATA.md), [coverage](docs/FEATURE_MATRIX.md), [sources](docs/RESEARCH_SOURCES.md), [API use](docs/API_INTEGRATION.md), [status and known limits](docs/DEVELOPMENT_STATUS.md), [licenses](THIRD_PARTY_NOTICES.md).
