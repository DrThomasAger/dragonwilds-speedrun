// (: SMILE (PROMPT SYSTEM) SYNTAX :)
// Antigravity writes each step of a conversation to its transcript and to conversations\<id>.db. A few model replies are
// in the database alone, such as one that was stopped while it was written, and the last ones of a transcript that ends
// in zero bytes. This reads those replies as rows of the form the transcript has, so one parser reads both. For a step
// that both have the transcript is used, since the database leaves out the tool calls of some replies.
import fs from 'node:fs';
import { pathToFileURL } from 'node:url';

export const PLANNER_RESPONSE = 15;                   // steps.step_type of a model reply, the kind both places call PLANNER_RESPONSE

// The fields of one protobuf message, [number, wire type, value], or null when the bytes are not one.
export function fieldsOf(b) {
  const out = []; let p = 0;
  const varint = () => { let r = 0n, s = 0n; for (;;) { if (p >= b.length || s > 63n) return null; const x = b[p++]; r |= BigInt(x & 127) << s; if (!(x & 128)) return r; s += 7n; } };
  while (p < b.length) {
    const k = varint(); if (k === null) return null;
    const n = Number(k >> 3n), w = Number(k & 7n); if (!n) return null;
    if (w === 0) { const v = varint(); if (v === null) return null; out.push([n, w, v]); }
    else { const len = w === 1 ? 8 : w === 5 ? 4 : w === 2 ? Number(varint() ?? -1n) : -1; if (len < 0 || p + len > b.length) return null; out.push([n, w, b.subarray(p, p += len)]); }
  }
  return out;
}
const inside = (fields, n) => (fields || []).filter(f => f[0] === n && f[1] === 2).map(f => Buffer.from(f[2]));
const text = b => (b ? b.toString('utf8') : '');

// The payload of a model reply has it in field 20, its text in 1, its thinking in 3 and each tool call in 7, with the name in 2 and the
// arguments as JSON in 3.
export function replyOf(payload) {
  const reply = inside(fieldsOf(Buffer.from(payload)), 20)[0]; if (!reply) return null;
  const f = fieldsOf(reply), calls = inside(f, 7).map(c => { const cf = fieldsOf(c); let args = {}; try { args = JSON.parse(text(inside(cf, 3)[0]) || '{}'); } catch {} return { name: text(inside(cf, 2)[0]) || 'tool', args }; });
  const thinking = text(inside(f, 3)[0]);
  return { content: text(inside(f, 1)[0]), tool_calls: calls, ...(thinking.trim() ? { thinking } : {}) };
}
// The first time in the step's metadata, in seconds since 1970 with its nanoseconds.
export function timeOf(metadata) {
  for (const m of (metadata ? fieldsOf(Buffer.from(metadata)) : null) || []) if (m[1] === 2) {
    const f = fieldsOf(Buffer.from(m[2])), s = f?.find(x => x[0] === 1 && x[1] === 0)?.[2];
    if (s > 1600000000n && s < 4000000000n) return new Date(Number(s) * 1000).toISOString();
  }
  return null;
}
// The model replies of a database whose step number is not in `have`, as rows of a transcript. A database that cannot be
// read gives none, and its transcript is read as before.
const sqlite = () => { try { return process.getBuiltinModule('node:sqlite').DatabaseSync; } catch { return null; } };
export function repliesOnlyIn(dbFile, have, Database = sqlite()) {
  if (!Database || !fs.existsSync(dbFile)) return [];
  let db; const rows = [];
  try {
    const u = pathToFileURL(dbFile); u.searchParams.set('immutable', '1'); u.searchParams.set('mode', 'ro');
    db = new Database(u, { readOnly: true });
    const one = db.prepare('select metadata, step_payload from steps where idx = ?');
    for (const { idx } of db.prepare('select idx from steps where step_type = ? order by idx').all(PLANNER_RESPONSE)) {
      if (have.has(Number(idx))) continue;
      const s = one.get(idx), r = s?.step_payload && replyOf(s.step_payload); if (!r || !(r.content.trim() || r.tool_calls.length || r.thinking)) continue;
      rows.push({ step_index: Number(idx), type: 'PLANNER_RESPONSE', created_at: timeOf(s.metadata), ...r });
    }
  } catch {} finally { try { db?.close(); } catch {} }
  return rows;
}
