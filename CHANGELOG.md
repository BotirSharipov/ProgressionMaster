# Changelog

## 1.3.0
**Bestiary at a glance.** The Bestiary page now opens with the families nearest to their next tier.
- *Easiest* weighs the kills left by how hard the mob is to farm, an estimate based on Hypixel's tier sizes. *Closest* goes by kills alone. *All families* is the list from before
- The HUD shows the first three. Turn it off under `/pm hud`
- Level-ups in chat move a family to its new tier. Kills in between are not seen, so numbers read "up to"

**Changed**
- If an import address is set, a profile that was never imported is imported once by itself when you play it. Turn it off in the settings. If it fails, it is tried again after the next game start

**Fixed**
- Bestiary level-ups in chat were never recognised, because the message is spread over several lines

## 1.2.1
**Fixed**
- In the Rift the tab list prints the profile name backwards, which created a second, empty profile such as "IwiK" and made imports fail
- Items carried in the Rift could replace the ordinary inventory

## 1.2.0
**Player check.** A new page shows the progression of any player, area by area, with filters and details.
- `/pcheck` opens your own progression on the profile you are playing
- `/pcheck <player> [profile]` looks up someone else. Without a profile name it takes the one they have selected
- Needs an import address, like the profile import, and has not been tried against the live API yet
- Shows only what that player's API settings share. Results are read-only and are not saved

## 1.1.0
**Profile import (optional).** The mod can fill in most progress from Hypixel's API through a small backend you run yourself. It is off by default, starts only on request and has not been tried against the live API yet.
- Sync page with setup guide, import report, differences to decide, and a checklist of menus that still help
- `/pm sync`, `/pm sync status`, `/pm sync help`, and a sync button on the dashboard

**Fixed**
- Switching profiles could show or save results of the previous profile, and unsaved changes were lost
- Profiles are told apart by their id, so a reused name no longer mixes two profiles
- Common accessories such as the Speed Talisman were missing. Saved progress moves over by itself
- Minion tiers and trophy fish finished out of order now count
- Reset perks, sold items and reopened Accessory Bag pages are followed correctly
- A failed save is tried again before the game closes

**Better advice**
- Two more ways to rank, equipment and money-making; activity modes name what holds you back
- Recommendations show how to do them, what they give and which currencies are missing; locked ones are listed with the reason
- Level goals include several tiers per objective, new unlocks, XP caps and your budget, which can be a share of your purse and bank
- Equipment lists missing reforges, stars, potato books, gemstones and enchantments, and compares improving with replacing
- Instructions for 9 of 10 objectives

**Data**
- 2,923 objectives. Rift Guide, powder, whispers and Safari milestones now match their published XP exactly; 110 of 121 tasks do
- 126 more guide entries are linked

**Diagnostics.** `/pm debug capture` saves one menu without names, ids or coordinates. Off by default, never uploaded.

## 1.0.0
First release for Minecraft 26.2, with SkyBlock data from game version 0.28.
- Tracks progress from menus, chat, the tab list and seen items, separately per account and profile
- 2,853 objectives in 19 areas with requirements, rewards, costs and sources
- Recommendations with explained scores, goals with ordered steps, the official guide stages
- Equipment, economy, shard, daily task and event pages, search and a HUD
