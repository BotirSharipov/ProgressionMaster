import assert from "node:assert/strict";
import { mkdirSync, readFileSync, writeFileSync } from "node:fs";
import { test } from "node:test";
import { MOCK_KEY, answer } from "../mock/hypixel.mjs";
import { createHandler } from "../src/handler.mjs";
import { MemoryCache, memoryLimit } from "../src/memory.mjs";
import { upstreamBase } from "../src/server.mjs";

const A = "00000000-0000-4000-8000-00000000000a";
const EMPTY = "00000000-0000-4000-8000-00000000000c";
const MANGO = "11111111-1111-4111-8111-111111111111";
const HIDDEN = "33333333-3333-4333-8333-333333333333";
const BINGO = "66666666-6666-4666-8666-666666666666";

function service(options = {}) {
  const calls = [];
  const logs = [];
  let time = 1_800_000_000_000;
  const now = () => time;
  const handle = createHandler({
    key: MOCK_KEY, now, cache: new MemoryCache(500, now), limit: memoryLimit(1000, now), log: (e) => logs.push(e),
    fetch: async (url, init) => { calls.push(url); return answer(url, init.headers); },
    ...options,
  });
  const get = async (path, client, init) => {
    const r = await handle(new Request("https://backend.test" + path, init), client);
    return { status: r.status, headers: r.headers, body: await r.json() };
  };
  return { get, calls, logs, tick: (ms) => (time += ms) };
}

test("lists profiles without details", async () => {
  const { get } = service();
  const { body } = await get(`/v1/profiles/${A}`);
  assert.equal(body.profiles.length, 7);
  assert.deepEqual(body.profiles[0], { id: MANGO, name: "Mango", mode: null, selected: true, members: 2 });
  assert.equal(JSON.stringify(body).includes("coin_purse"), false);
});

test("returns the player's own data and only totals of the co-op", async () => {
  const { get } = service();
  const { status, body } = await get(`/v1/sync/${A}/${MANGO}`);
  assert.equal(status, 200);
  const raw = JSON.parse(readFileSync(new URL("../fixtures/profiles.json", import.meta.url), "utf8"));
  const own = raw[A.replaceAll("-", "")].profiles[0].members[A.replaceAll("-", "")];
  assert.equal(body.shared.collection.WHEAT, (own.collection.WHEAT ?? 0) + 1000, "deleted and unconfirmed members do not count");
  assert.ok(body.shared.crafted_generators.includes("WHEAT_12"));
  const text = JSON.stringify(body);
  for (const secret of ["77777777", "SomeoneElse", "PRIVATE", "MATE_ONLY", "some_future_section", "active_commissions", "999999,", MOCK_KEY]) assert.equal(text.includes(secret), false, secret + " leaked");
  assert.ok(Array.isArray(body.museum.items));
  assert.equal(body.member.collection, undefined);
});

test("says what is hidden instead of sending zeros", async () => {
  const { get } = service();
  const { body } = await get(`/v1/sync/${A}/${HIDDEN}`);
  assert.equal(body.member.inventory, undefined);
  assert.equal(body.member.player_data.experience, undefined);
  assert.equal(body.shared.collection, undefined);
  assert.equal(body.garden, null);
  assert.equal(body.museum, null);
  assert.deepEqual(Object.keys(body.unavailable).sort(), ["collection", "garden", "inventory", "museum"]);
});

test("caches, shares simultaneous requests and expires", async () => {
  const s = service();
  await Promise.all([s.get(`/v1/sync/${A}/${MANGO}`), s.get(`/v1/sync/${A}/${MANGO}`)]);
  assert.equal(s.calls.length, 3, "profiles, garden and museum once each");
  s.tick(300_000);
  const again = await s.get(`/v1/sync/${A}/${MANGO}`);
  assert.equal(again.body.cached, true);
  assert.equal(again.body.fetchedAt, 1_800_000_000_000, "the original time is kept");
  assert.equal(s.calls.length, 3);
  s.tick(301_000);
  assert.equal((await s.get(`/v1/sync/${A}/${MANGO}`)).body.cached, false);
  assert.equal(s.calls.length, 6);
});

test("only talks to three fixed upstream addresses", async () => {
  const s = service();
  for (const p of ["/v1/proxy/x", "/v2/skyblock/auctions", "/v1/sync/" + A, `/v1/profiles/${A}/extra`, "/"]) assert.equal((await s.get(p)).status, 404);
  for (const p of ["/v1/profiles/Notch", `/v1/sync/${A}/..%2Fbazaar`, "/v1/profiles/" + "a".repeat(33)]) assert.equal((await s.get(p)).status, 400);
  assert.equal((await s.get(`/v1/profiles/${A}`, "c", { method: "POST" })).status, 405);
  assert.equal(s.calls.length, 0);
  await s.get(`/v1/sync/${A}/${MANGO}`);
  for (const c of s.calls) assert.match(c, /^https:\/\/api\.hypixel\.net\/v2\/skyblock\/(profiles\?uuid|museum\?profile|garden\?profile)=[0-9a-f]{32}$/);
});

test("a profile must belong to the account", async () => {
  const s = service();
  const r = await s.get(`/v1/sync/${A}/${A}`);
  assert.equal(r.body.error.code, "not_found");
  assert.equal(s.calls.length, 1, "no museum or garden request for a foreign profile");
  assert.equal((await s.get(`/v1/profiles/${EMPTY}`)).body.error.code, "no_profiles");
});

test("limits each client", async () => {
  const s = service({ limit: memoryLimit(2, () => 5) });
  await s.get(`/v1/profiles/${A}`, "a");
  await s.get(`/v1/profiles/${A}`, "a");
  const r = await s.get(`/v1/profiles/${A}`, "a");
  assert.equal(r.status, 429);
  assert.ok(Number(r.headers.get("retry-after")) > 0);
  assert.equal((await s.get(`/v1/profiles/${A}`, "b")).status, 200);
});

test("stops asking Hypixel when the limit is nearly used up", async () => {
  let n = 0;
  const s = service({ fetch: async (u, i) => { n++; const r = answer(u, i.headers); r.headers.set("ratelimit-remaining", "2"); return r; } });
  const r = await s.get(`/v1/sync/${A}/${MANGO}`);
  assert.equal(n, 1);
  assert.equal(r.status, 200, "the profile itself still arrives");
  assert.match(r.body.unavailable.museum, /limit/);
  assert.equal((await s.get(`/v1/profiles/${EMPTY}`)).status, 429);
  s.tick(31_000);
  assert.equal((await s.get(`/v1/profiles/${EMPTY}`)).status, 404);
});

test("upstream trouble becomes a clean error and is not cached", async () => {
  const bad = [async () => { throw new Error("socket https://api.hypixel.net?key=" + MOCK_KEY); }, async () => new Response("<html>", { status: 200 }), async () => new Response("{}", { status: 500 }), async () => new Response('{"success":false}', { status: 200 }),
    async () => new Response("{}", { status: 429, headers: { "ratelimit-reset": "12" } })];
  for (const f of bad) {
    const s = service({ fetch: f });
    const r = await s.get(`/v1/profiles/${A}`);
    assert.ok([502, 429].includes(r.status));
    assert.equal(JSON.stringify([r.body, s.logs]).includes(MOCK_KEY), false);
  }
});

test("works without a key only for the status page", async () => {
  const s = service({ key: undefined });
  assert.deepEqual((await s.get("/v1/status")).body, { ok: true, service: "progressionmaster", schema: 1, configured: false, cacheSeconds: 600 });
  assert.equal((await s.get(`/v1/profiles/${A}`)).body.error.code, "not_configured");
  assert.equal((await service({ key: "wrong" }).get(`/v1/profiles/${A}`)).body.error.code, "not_configured");
});

test("logs contain no ids, addresses or keys", async () => {
  const s = service();
  await s.get(`/v1/sync/${A}/${MANGO}`, "203.0.113.9");
  const text = JSON.stringify(s.logs);
  for (const x of [A, A.replaceAll("-", ""), MANGO, "203.0.113.9", MOCK_KEY]) assert.equal(text.includes(x), false);
});

test("the key can only be sent to Hypixel or this computer", () => {
  assert.throws(() => upstreamBase("https://evil.example"));
  assert.equal(upstreamBase("http://127.0.0.1:8788/x"), "http://127.0.0.1:8788");
  assert.equal(upstreamBase(""), undefined);
});

test("answers for the mod's own tests are current", async () => {
  const dir = new URL("../../src/test/resources/api/", import.meta.url);
  mkdirSync(dir, { recursive: true });
  const { get } = service();
  const out = { profiles: await get(`/v1/profiles/${A}`) };
  for (const p of out.profiles.body.profiles) out[p.name.toLowerCase()] = await get(`/v1/sync/${A}/${p.id}`);
  assert.equal(out.peach.body.garden, null, "bingo profiles have no garden");
  assert.equal(out.peach.body.profile.id, BINGO);
  for (const [k, v] of Object.entries(out)) {
    const text = JSON.stringify(v.body);
    let old = "";
    try { old = readFileSync(new URL(`${k}.json`, dir), "utf8"); } catch { /* first run */ }
    if (process.env.UPDATE_FIXTURES) writeFileSync(new URL(`${k}.json`, dir), text);
    else assert.equal(old === text, true, `${k}.json is out of date; run with UPDATE_FIXTURES=1`);
  }
});
