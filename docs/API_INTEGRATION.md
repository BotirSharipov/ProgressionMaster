# API use

| Request | When | Purpose |
|---|---|---|
| `api.hypixel.net/v2/skyblock/bazaar` | every 15 min while on SkyBlock or in the interface | prices |
| `lb.tricked.pro/lowestbins` | same, default auction source | lowest auction prices from a community list |
| `api.hypixel.net/v2/skyblock/auctions` | only if chosen in the settings | first-party auction prices, large |
| `api.hypixel.net/v2/resources/skyblock/election` | hourly | mayor perks for event availability |

None of these need a key, and none contain player information. HTTP 429 is respected through `Retry-After`; failures back off up to an hour.

## Profile data
Hypixel's profile and Museum endpoints need a key from a registered application. The developer policies do not allow asking players for keys or shipping one in a jar, so the mod does not use them. All core features work from in-game observation and manual entry.

An API import would need an approved application with its own server. It should be added as a source of `Reading` objects applied with `Origin.IMPORT`; nothing else has to change.

## ShardMaster and MuseumMaster
Neither mod offers a public interface today, so there is no integration. Both can be installed next to ProgressionMaster.
