// Node entry point, for self-hosting and local tests.
import { createServer } from "node:http";
import { pathToFileURL } from "node:url";
import { createHandler } from "./handler.mjs";
import { MemoryCache, memoryLimit } from "./memory.mjs";

/** The upstream address may only be changed to this computer, so a wrong setting cannot send the key elsewhere. */
export function upstreamBase(value) {
  if (!value) return undefined;
  const u = new URL(value);
  if (!["localhost", "127.0.0.1"].includes(u.hostname)) throw new Error("HYPIXEL_API_BASE is only for a mock on localhost");
  return u.origin;
}

export function start(env = process.env, log = (e) => console.log(JSON.stringify(e))) {
  const handle = createHandler({
    key: env.HYPIXEL_API_KEY || undefined,
    base: upstreamBase(env.HYPIXEL_API_BASE),
    ttl: Number(env.CACHE_SECONDS) || 600,
    fetch,
    cache: new MemoryCache(),
    limit: memoryLimit(Number(env.REQUESTS_PER_MINUTE) || 10),
    log,
  });
  // Only trust the forwarded address when a reverse proxy in front sets it.
  const client = (req) => (env.TRUST_PROXY === "1" && String(req.headers["x-forwarded-for"] ?? "").split(",").at(-1).trim()) || req.socket.remoteAddress || "unknown";
  const server = createServer(async (req, res) => {
    const out = await handle(new Request(new URL(req.url, "http://localhost"), { method: req.method }), client(req));
    res.writeHead(out.status, Object.fromEntries(out.headers));
    res.end(await out.text());
  });
  server.requestTimeout = 10_000;
  server.listen(Number(env.PORT) || 8787, env.HOST || "127.0.0.1");
  return server;
}

if (process.argv[1] && import.meta.url === pathToFileURL(process.argv[1]).href) {
  start().on("listening", function () {
    console.log(`Listening on ${this.address().address}:${this.address().port}, key ${process.env.HYPIXEL_API_KEY ? "set" : "missing"}`);
  });
}
