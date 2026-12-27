// Cache and request limiter for a single process.
export class MemoryCache {
  #entries = new Map();
  constructor(max = 500, now = Date.now) {
    this.max = max;
    this.now = now;
  }
  async get(k) {
    const e = this.#entries.get(k);
    if (!e) return null;
    if (e.until <= this.now()) {
      this.#entries.delete(k);
      return null;
    }
    return e.value;
  }
  async set(k, value, seconds) {
    this.#entries.delete(k);
    this.#entries.set(k, { value, until: this.now() + seconds * 1000 });
    while (this.#entries.size > this.max) this.#entries.delete(this.#entries.keys().next().value);
  }
}

/** Fixed window per client. Returns the seconds to wait, or 0. */
export function memoryLimit(perMinute = 10, now = Date.now, max = 10_000) {
  let windowStart = 0;
  let counts = new Map();
  return async (client) => {
    if (now() - windowStart >= 60_000 || counts.size > max) {
      windowStart = now();
      counts = new Map();
    }
    const n = (counts.get(client) ?? 0) + 1;
    counts.set(client, n);
    return n > perMinute ? Math.ceil((windowStart + 60_000 - now()) / 1000) : 0;
  };
}
