// (: SMILE (PROMPT SYSTEM) SYNTAX :)
// The rows of the index for conversation files that have none. The reader leaves a transcript it has read before as it is
// and takes its row from the index before, so when that index is lost or short its conversations stay in the store with no
// row. Each such file is read here once and given the row it would have had. An agent was once stored under its own name
// alone, and that earlier file is left without a row when the agent has one under a session, as store-checks.mjs counts it.
import fs from 'node:fs';
import path from 'node:path';

const EXTRA = ['account', 'downloaded', 'continues', 'continuesSource'];
export function rowOfFile(file, c) {
  if (!c || !Array.isArray(c.turns) || !c.source || c.id == null) return null;
  const roles = {};
  for (const t of c.turns) roles[t?.role] = (roles[t?.role] || 0) + 1;
  return {
    file, source: c.source, model: c.model ?? null, id: c.id, title: c.title ?? null, started: c.started ?? null, ended: c.ended ?? null,
    project: c.project ?? null, turns: c.turns.length, roles, ...(c.parent ? { parent: c.parent } : {}), ...(c.automated ? { automated: true } : {}),
    ...Object.fromEntries(EXTRA.filter(k => c[k] != null).map(k => [k, c[k]])),
  };
}

const agentOf = f => (/(agent-[A-Za-z0-9]+)\.json$/.exec(f) || [])[1], alone = f => /^claude-code-subagent-agent-[A-Za-z0-9]+\.json$/.test(f);
export function missingRows(dir, rows) {
  const named = new Set(rows.map(r => r.file)), out = [], earlier = [], unread = [];
  const read = f => { try { const row = rowOfFile(f, JSON.parse(fs.readFileSync(path.join(dir, f), 'utf8'))); if (row) out.push(row); else unread.push(f); } catch { unread.push(f); } };
  for (const f of fs.readdirSync(dir)) { if (!f.endsWith('.json') || named.has(f)) continue; if (alone(f)) earlier.push(f); else read(f); }
  const has = new Set([...named, ...out.map(r => r.file)].filter(f => !alone(f)).map(agentOf).filter(Boolean));
  for (const f of earlier) if (!has.has(agentOf(f))) read(f);
  return { rows: out, unread };
}
