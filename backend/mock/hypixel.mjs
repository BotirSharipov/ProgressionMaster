// Stand-in for api.hypixel.net with invented data, so the backend can be run and tested without a key.
import { readFileSync } from "node:fs";
import { createServer } from "node:http";
import { pathToFileURL } from "node:url";

const load = (n) => JSON.parse(readFileSync(new URL(`../fixtures/${n}.json`, import.meta.url), "utf8"));
const profiles = load("profiles"), garden = load("garden"), museum = load("museum");
export const MOCK_KEY = "mock-key-for-local-tests";

export function answer(url, headers) {
  const u = new URL(url);
  const json = (status, body, extra = {}) => new Response(JSON.stringify(body), { status, headers: { "ratelimit-limit": "300", "ratelimit-remaining": "250", "ratelimit-reset": "30", ...extra } });
  if (new Headers(headers).get("api-key") !== MOCK_KEY) return json(403, { success: false, cause: "Invalid API key" });
  if (u.pathname === "/v2/skyblock/profiles") return json(200, profiles[u.searchParams.get("uuid")] ?? { success: true, profiles: null });
  const table = { "/v2/skyblock/garden": garden, "/v2/skyblock/museum": museum }[u.pathname];
  if (!table) return json(404, { success: false });
  const hit = table[u.searchParams.get("profile")];
  if (hit) return json(200, hit);
  return u.pathname.endsWith("garden") ? json(404, { success: false, cause: "No garden" }) : json(200, { success: true, members: {} });
}

if (process.argv[1] && import.meta.url === pathToFileURL(process.argv[1]).href) {
  createServer(async (req, res) => {
    const r = answer(new URL(req.url, "http://127.0.0.1:8788"), req.headers);
    res.writeHead(r.status, Object.fromEntries(r.headers));
    res.end(await r.text());
  }).listen(8788, "127.0.0.1", () => console.log(`Mock API on http://127.0.0.1:8788, key ${MOCK_KEY}`));
}
