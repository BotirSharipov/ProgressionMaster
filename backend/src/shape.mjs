// Cuts Hypixel's answer down to what the mod uses. Everything not listed in fields.json stays on the server.
import fields from "../fields.json" with { type: "json" };

export const SCHEMA = 1;

const isMap = (v) => v !== null && typeof v === "object" && !Array.isArray(v);

/** Copies the listed dotted paths. Missing paths stay missing. */
export function pick(source, paths) {
  const out = {};
  for (const path of paths) {
    const parts = path.split(".");
    let from = source;
    for (const p of parts) from = isMap(from) && Object.hasOwn(from, p) ? from[p] : undefined;
    if (from === undefined || from === null) continue;
    let to = out;
    for (const p of parts.slice(0, -1)) to = to[p] ??= {};
    to[parts.at(-1)] = from;
  }
  return out;
}

export const undash = (id) => id.replaceAll("-", "").toLowerCase();
export const dash = (id) => undash(id).replace(/^(.{8})(.{4})(.{4})(.{4})(.{12})$/, "$1-$2-$3-$4-$5");

function memberOf(profile, account) {
  for (const [id, m] of Object.entries(profile.members ?? {})) if (undash(id) === account && isMap(m)) return m;
  return null;
}

/** Invited or removed co-op members do not count. */
const active = (m) => isMap(m) && !m.profile?.deletion_notice && m.profile?.coop_invitation?.confirmed !== false;

export function listed(profile, account) {
  const members = Object.values(profile.members ?? {}).filter(active).length;
  return { id: dash(profile.profile_id), name: String(profile.cute_name ?? "Unknown"), mode: profile.game_mode ?? null, selected: profile.selected === true, members: Math.max(1, members) };
}

/**
 * The requested player's fields plus co-op totals. Other members never appear individually: their collections are only
 * part of a sum and their minions part of a set.
 */
export function shapeProfile(profile, account) {
  const own = memberOf(profile, account);
  if (!own) return null;
  const shared = pick(profile, fields.profile);
  const crafted = new Set();
  const collection = {};
  let anyCollection = false;
  let anyMinions = false;
  let hidden = 0;
  for (const m of Object.values(profile.members).filter(active)) {
    if (isMap(m.collection)) {
      anyCollection = true;
      for (const [k, v] of Object.entries(m.collection)) if (Number.isFinite(v)) collection[k] = (collection[k] ?? 0) + v;
    } else hidden++;
    if (Array.isArray(m.player_data?.crafted_generators)) {
      anyMinions = true;
      m.player_data.crafted_generators.forEach((g) => crafted.add(String(g)));
    }
  }
  if (anyCollection) shared.collection = collection;
  if (anyMinions) shared.crafted_generators = [...crafted].sort();
  const member = pick(own, fields.member);
  delete member.collection;
  if (member.player_data) delete member.player_data.crafted_generators;
  const unavailable = {};
  if (!anyCollection) unavailable.collection = "Collections are hidden by the API settings.";
  else if (hidden > 0) unavailable.collectionMembers = `${hidden} co-op member${hidden > 1 ? "s hide" : " hides"} collections, so totals can be too low.`;
  if (!own.inventory) unavailable.inventory = "Inventories are hidden by the API settings.";
  return { profile: listed(profile, account), member, shared, unavailable };
}

export function shapeGarden(body) {
  return isMap(body?.garden) ? pick(body.garden, fields.garden) : null;
}

/** Only the ids of donated entries. Item contents and other members are dropped. */
export function shapeMuseum(body, account) {
  const members = body?.members ?? body?.profile?.members ?? body?.profile;
  if (!isMap(members)) return null;
  const own = Object.entries(members).find(([id]) => undash(id) === account)?.[1];
  return isMap(own?.items) ? { items: Object.keys(own.items).sort() } : null;
}
