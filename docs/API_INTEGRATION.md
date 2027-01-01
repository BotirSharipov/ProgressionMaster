# API use

## Public data
| Request | When | Purpose |
|---|---|---|
| `api.hypixel.net/v2/skyblock/bazaar` | every 15 min while on SkyBlock or in the interface | prices |
| `lb.tricked.pro/lowestbins` | same, default auction source | lowest auction prices from a community list |
| `api.hypixel.net/v2/skyblock/auctions` | only if chosen in the settings | first-party auction prices, large |
| `api.hypixel.net/v2/resources/skyblock/election` | hourly | mayor perks for event availability |

None of these need a key or contain player information. HTTP 429 is respected through `Retry-After`; failures back off up to an hour.

## Profile import
Off until an address is entered on the Sync page. **No live request has been made with it so far.** It was developed against Hypixel's published API description, field names that open-source readers agree on, and an invented upstream (`backend/mock`).

```
mod  --HTTPS, account id + profile id-->  backend  --API-Key-->  api.hypixel.net
     <--only fields in fields.json------  (cache, limits)
```

A backend is needed because Hypixel's profile endpoints require an application key, keys must not be shipped in a jar, and players may not be asked for theirs. The code is in `backend/`; see its README for running, hosting and registration.

### Steps in the mod
1. The player presses *Sync profile* or types `/pm sync`. A profile that was never imported is also imported once by itself after the server has named it and sent its id (`App.importOnce`, setting `autoImport`). A failed automatic import is not repeated until the next game start. Nothing runs on a timer, and there is a one minute pause between imports.
2. `ProfileSyncService` finds the profile by id, or by name the first time, and downloads it on its own thread.
3. `ProgressionDataMapper` turns the answer into a `Reading`, the same object menus produce, following the rules in `data/api_map.json`. A renamed API field is a data change.
4. `ProfileImport` stores it on the client thread with the origin *API* and the time Hypixel's data was fetched. If the profile changed meanwhile, the answer is dropped.
5. The report lists every area as imported, partly imported or unavailable, with the reason.

### Missing is not zero
A field that is absent yields nothing. The one exception: some maps, such as kills per boss, leave out entries that are zero. If the map itself is present, a missing key in it is a confirmed zero. These rules carry `"zero": true`.

### Which value wins
| Kind | Rule |
|---|---|
| Balances, items, pets, perks | The later observation wins, whether it is higher or lower |
| Permanent progress | Higher wins. A lower import never replaces a value read in game |
| A lower value from a menu | Accepted once a menu shows it again at least a minute later, so one misreading does no harm |
| Your own entries | Never lowered by an import. The difference is listed on the Sync page, where you choose |
| Trophy rarities, crafted minions | Tiers can be finished in any order. Both sides are combined |
| Accessory XP, SkyBlock XP | The later observation wins |

Imports create no notifications about milestones, no session XP and no pace.

### Looking up other players
`/pcheck <player> [profile]` and the *Player check* page use the same backend and mapping.
1. `PlayerLookup` asks Mojang's public name lookup (`api.mojang.com/users/profiles/minecraft/<name>`, no key) for the account id. Only the name is sent. Your own name skips this step.
2. It fetches the profile list and then one profile: the named one, or the one that player has selected.
3. The result becomes a separate `ProfileData` and `View`. It stays in memory, is never saved and never mixes with your own profiles. It cannot be edited.

Results are reused for ten minutes, at most five lookups start per minute, and nothing repeats by itself. A player's API settings decide what is visible; hidden areas are named instead of being shown as zero.

### Mapping
`docs/api_mapping.json` lists every rule with its path, status and the projects that read the same field. `docs/FEATURE_MATRIX.md` has the counts. "Corroborated" means two or more independent readers, "partial" one reader or a field that only proves a minimum.

Not in the API or not known to be: event shop purchases, story chapters, museum special items, reputation and hunting milestones, single travel scrolls (only their total). These stay on the menu checklist or are entered by hand.

## ShardMaster and MuseumMaster
Neither mod offers a public interface today, so there is no integration. Both can be installed next to ProgressionMaster.
