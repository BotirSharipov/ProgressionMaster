# ProgressionMaster backend

Reads SkyBlock profiles for the ProgressionMaster mod: your own for the import, or that of a player you look up with `/pcheck`. It is optional: the mod works fully without it.

**State: tested only against invented data** (`npm test`, `npm run mock`). It has never talked to the real Hypixel API, because that needs an approved application.

## Why it looks like this
Plain JavaScript on the web's `Request`/`Response`, without any dependency, in one handler with two entry points:
- **Cloudflare Worker** (`src/worker.mjs`): free tier, HTTPS and a secret store included, nothing to patch. Recommended.
- **Node server** (`src/server.mjs`): for local tests and self-hosting.

A database was left out on purpose. Answers are kept in a cache for ten minutes and nowhere else.

## Try it without a key
```
cd backend
npm test
npm run mock                      # terminal 1, invented Hypixel API on port 8788
cp .env.example .env              # set HYPIXEL_API_KEY=mock-key-for-local-tests
                                  # and HYPIXEL_API_BASE=http://127.0.0.1:8788
node --env-file=.env src/server.mjs   # terminal 2
curl http://127.0.0.1:8787/v1/status
```
The invented account is `00000000-0000-4000-8000-00000000000a`. In the mod, enter `http://127.0.0.1:8787` on the Sync page. Your own account has no profiles in the invented data, so the mod will say so.

## Addresses
| Request | Answer |
|---|---|
| `GET /v1/status` | whether a key is configured |
| `GET /v1/profiles/{account}` | id, name, mode and member count of each profile |
| `GET /v1/sync/{account}/{profile}` | whitelisted fields of that player as far as their API settings share them, co-op totals, garden, museum ids |

Everything else is refused. Ids must be UUIDs, and callers can never choose an upstream address, so this cannot be used as a general API proxy.

## Protection
- The key comes from the environment. It is sent only to `api.hypixel.net`, or to localhost for the mock.
- `fields.json`, generated with the dataset, lists what is passed on. Other co-op members appear only inside sums, never by themselves.
- 10 requests per minute and address, ten minutes of cache (never below five), one upstream request per question at a time, and a stop when Hypixel's remaining limit gets low.
- Errors carry a short code. The log holds codes and durations, no ids, addresses or keys.
- Anyone can ask for any account id, the same as on public profile websites. `/pcheck` relies on that. Only what a player's own API settings share is ever returned.

## Register the application (you need to do this)
1. Read the [Hypixel developer policies](https://developer.hypixel.net/policies).
2. Sign in at [developer.hypixel.net](https://developer.hypixel.net) and create an application for this project. A *Personal* application is meant for non-monetised projects; a *Production* one is needed for monetised services. Check the current wording before choosing.
3. Suggested description: "Backend of the ProgressionMaster Fabric mod. When a player asks for it, reads a SkyBlock profile, museum and garden, either their own to fill in a progress checklist or that of another player they look up by name to view that player's progress. At most three requests per import or lookup, cached for ten minutes, no polling, no resale, not a general proxy."
4. Keep the key out of Git, chats and the mod. Applications without requests for some weeks can be removed.

## Host it on Cloudflare
Nothing here has been deployed. Check Cloudflare's current free limits first.
```
cd backend
npx wrangler login
npx wrangler secret put HYPIXEL_API_KEY
npx wrangler deploy
```
Then open `https://<your worker>/v1/status`; it must say `"configured":true`. Enter `https://<your worker>` on the mod's Sync page.

## Host it yourself
```
docker build -t progressionmaster-backend .
docker run -p 127.0.0.1:8787:8787 --env-file .env progressionmaster-backend
```
Put a reverse proxy with HTTPS in front; the mod refuses plain HTTP except on localhost. Set `TRUST_PROXY=1` only if that proxy appends the client address to `X-Forwarded-For`.

## Troubleshooting
| Message in the mod | Cause |
|---|---|
| The backend has no Hypixel API key yet | `HYPIXEL_API_KEY` is missing, or Hypixel rejected it |
| Hypixel lists no SkyBlock profiles | wrong account, or it never joined SkyBlock |
| Too many requests | the limit per address, or Hypixel's limit; the button shows when to try again |
| An area is unavailable | the player's SkyBlock API settings hide it |
| The backend uses a newer format | update the mod |

After changing the dataset, run `python tools/make_api_fixtures.py`, then `UPDATE_FIXTURES=1 npm test`.
