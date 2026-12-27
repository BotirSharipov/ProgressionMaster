// Request handling, independent of the platform it runs on.
import { SCHEMA, dash, listed, shapeGarden, shapeMuseum, shapeProfile, undash } from "./shape.mjs";

const UUID = /^(?:[0-9a-f]{32}|[0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12})$/i;
// The only upstream requests this service can make. Callers choose ids, never paths.
const UPSTREAM = { profiles: ["/v2/skyblock/profiles", "uuid"], museum: ["/v2/skyblock/museum", "profile"], garden: ["/v2/skyblock/garden", "profile"] };

class Problem extends Error {
  constructor(status, code, message, retryAfter) {
    super(message);
    Object.assign(this, { status, code, retryAfter });
  }
}

const reply = (status, body, headers = {}) =>
  new Response(JSON.stringify(body), { status, headers: { "content-type": "application/json; charset=utf-8", "cache-control": "no-store", "x-content-type-options": "nosniff", ...headers } });

/**
 * @param {object} o
 * @param {string|undefined} o.key       Hypixel application key; without it only /v1/status works
 * @param {typeof fetch} o.fetch
 * @param {{get(k:string):Promise<any>, set(k:string,v:any,seconds:number):Promise<void>}} o.cache
 * @param {(client:string)=>Promise<number>} o.limit   0 when allowed, otherwise seconds to wait
 * @param {string} [o.base]              upstream origin, only changed for the local mock
 * @param {number} [o.ttl]               seconds a profile stays cached
 * @param {(event:object)=>void} [o.log] receives codes and timings, never ids, addresses or keys
 */
export function createHandler({ key, fetch: request, cache, limit, base = "https://api.hypixel.net", ttl = 600, log = () => {}, now = Date.now }) {
  ttl = Math.max(300, ttl);
  const running = new Map();
  let pausedUntil = 0;

  async function upstream(kind, id) {
    const wait = Math.ceil((pausedUntil - now()) / 1000);
    if (wait > 0) throw new Problem(429, "rate_limited", "Hypixel's request limit is used up", wait);
    const [path, param] = UPSTREAM[kind];
    let res;
    try {
      res = await request(`${base}${path}?${param}=${undash(id)}`, { headers: { "API-Key": key, "user-agent": "ProgressionMaster-Backend/1.1" }, signal: AbortSignal.timeout(15_000), redirect: "error" });
    } catch {
      throw new Problem(502, "upstream_unavailable", "Hypixel's API did not answer");
    }
    const reset = Number(res.headers.get("ratelimit-reset")) || 60;
    // Leave a reserve so that a burst cannot run into the hard limit.
    if (res.status === 429 || (res.headers.has("ratelimit-remaining") && Number(res.headers.get("ratelimit-remaining")) < 5)) pausedUntil = now() + reset * 1000;
    log({ event: "upstream", kind, status: res.status });
    if (res.status === 429) throw new Problem(429, "rate_limited", "Hypixel's request limit is used up", reset);
    if (res.status === 404) return null;
    if (res.status === 403) throw new Problem(503, "not_configured", "Hypixel did not accept the application key");
    if (!res.ok) throw new Problem(502, "upstream_unavailable", "Hypixel's API reported an error");
    let body;
    try {
      body = await res.json();
    } catch {
      throw new Problem(502, "upstream_unavailable", "Hypixel's API sent an unreadable answer");
    }
    if (body?.success !== true) throw new Problem(502, "upstream_unavailable", "Hypixel's API reported a failure");
    return body;
  }

  /** Cached value, or one shared computation for simultaneous requests. */
  async function cached(name, make) {
    const hit = await cache.get(name);
    if (hit) return { ...hit, cached: true };
    if (!running.has(name)) {
      running.set(name, (async () => {
        const value = { fetchedAt: now(), data: await make() };
        await cache.set(name, value, ttl);
        return value;
      })().finally(() => running.delete(name)));
    }
    return { ...(await running.get(name)), cached: false };
  }

  /** Every profile of an account comes in one upstream request, so all of them are shaped and cached together. */
  const account = (id) =>
    cached(`account:${id}`, async () => {
      const body = await upstream("profiles", id);
      const all = (body?.profiles ?? []).filter((p) => p?.profile_id && p.members);
      return { list: all.map((p) => listed(p, id)), profiles: Object.fromEntries(all.map((p) => [undash(p.profile_id), shapeProfile(p, id)]).filter(([, v]) => v)) };
    });

  async function sync(id, profileId) {
    const base_ = await account(id);
    const own = base_.data.profiles[profileId];
    // Museum and garden are only requested for a profile this account is a member of.
    if (!own) throw new Problem(404, base_.data.list.length ? "not_found" : "no_profiles", "The account has no such profile");
    const unavailable = { ...own.unavailable };
    const part = async (kind, shape, none) => {
      try {
        const got = await cached(`${kind}:${id}:${profileId}`, async () => shape(await upstream(kind, profileId)));
        if (!got.data) unavailable[kind] = none;
        return got.data;
      } catch (e) {
        if (!(e instanceof Problem)) throw e;
        // The profile itself is still useful without this part.
        unavailable[kind] = e.code === "rate_limited" ? "Skipped because Hypixel's request limit is used up." : "Hypixel's API did not return this part.";
        return null;
      }
    };
    const [garden, museum] = await Promise.all([
      own.profile.mode === "bingo" ? null : part("garden", shapeGarden, "This profile has no garden yet."),
      part("museum", (b) => shapeMuseum(b, id), "The Museum is hidden by the API settings or was never used."),
    ]);
    return { ok: true, schema: SCHEMA, account: dash(id), fetchedAt: base_.fetchedAt, cached: base_.cached, profile: own.profile, member: own.member, shared: own.shared, garden, museum, unavailable };
  }

  return async function handle(req, client = "unknown") {
    const started = now();
    let code = "ok";
    try {
      if (req.method !== "GET") throw new Problem(405, "invalid_request", "Only GET is supported");
      const parts = new URL(req.url).pathname.split("/").filter(Boolean);
      if (parts.length === 2 && parts[0] === "v1" && parts[1] === "status") return reply(200, { ok: true, service: "progressionmaster", schema: SCHEMA, configured: Boolean(key), cacheSeconds: ttl });
      const [version, action, a, b] = parts;
      const profiles = action === "profiles" && parts.length === 3;
      const one = action === "sync" && parts.length === 4;
      if (version !== "v1" || !(profiles || one)) throw new Problem(404, "invalid_request", "Unknown address");
      if (!UUID.test(a) || (one && !UUID.test(b))) throw new Problem(400, "invalid_request", "Ids must be UUIDs");
      const wait = await limit(client);
      if (wait > 0) throw new Problem(429, "rate_limited", "Too many requests", wait);
      if (!key) throw new Problem(503, "not_configured", "The service has no Hypixel key");
      const id = undash(a);
      if (one) return reply(200, await sync(id, undash(b)));
      const got = await account(id);
      if (!got.data.list.length) throw new Problem(404, "no_profiles", "The account has no SkyBlock profiles");
      return reply(200, { ok: true, account: dash(id), fetchedAt: got.fetchedAt, cached: got.cached, profiles: got.data.list });
    } catch (e) {
      const p = e instanceof Problem ? e : new Problem(500, "internal", "Something went wrong");
      code = p.code;
      // Unexpected errors are logged by type only; their text could contain an address with ids.
      if (!(e instanceof Problem)) log({ event: "error", type: e?.name ?? "Error" });
      return reply(p.status, { ok: false, error: { code: p.code, message: p.message, ...(p.retryAfter ? { retryAfter: p.retryAfter } : {}) } }, p.retryAfter ? { "retry-after": String(p.retryAfter) } : {});
    } finally {
      log({ event: "request", code, ms: now() - started });
    }
  };
}
