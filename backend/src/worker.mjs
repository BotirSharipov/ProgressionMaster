// Cloudflare Worker entry point.
import { createHandler } from "./handler.mjs";
import { memoryLimit } from "./memory.mjs";

/** Cloudflare's per-location cache, addressed with made-up internal URLs. */
const edgeCache = {
  url: (k) => `https://cache.progressionmaster.invalid/${encodeURIComponent(k)}`,
  async get(k) {
    const hit = await caches.default.match(this.url(k));
    return hit ? hit.json() : null;
  },
  async set(k, v, seconds) {
    await caches.default.put(this.url(k), new Response(JSON.stringify(v), { headers: { "cache-control": `max-age=${seconds}` } }));
  },
};

let handler;
const fallback = memoryLimit(10);

export default {
  async fetch(request, env) {
    handler ??= createHandler({
      key: env.HYPIXEL_API_KEY,
      ttl: Number(env.CACHE_SECONDS) || 600,
      fetch: (...a) => fetch(...a),
      cache: edgeCache,
      // The rate limit binding counts across all instances; without it each instance counts for itself.
      limit: async (client) => (env.LIMITER ? ((await env.LIMITER.limit({ key: client })).success ? 0 : 60) : fallback(client)),
      log: (e) => console.log(JSON.stringify(e)),
    });
    return handler(request, request.headers.get("cf-connecting-ip") ?? "unknown");
  },
};
