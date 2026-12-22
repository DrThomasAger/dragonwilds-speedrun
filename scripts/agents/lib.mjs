// Shared helpers for the Agent Observatory (scripts/agents/*).
// Writes to D: whenever D: exists (never C: on multi-drive PCs), with clean fallback on single-drive PCs.
import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';

export function exists(p) { try { fs.accessSync(p); return true; } catch { return false; } }

export const ROOT = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '..', '..');
export const HAS_D = exists('D:\\');
export const TEMP_ROOT = process.env.SMILE_TEMP || (HAS_D ? 'D:\\claude-temp' : path.join(ROOT, '.tmp'));
// SANGHA_KB_OUT names the store folder on a PC where this repo is not on D:.
export const OUT = process.env.SANGHA_KB_OUT || (exists('D:\\Work\\Sangha History\\agents') ? 'D:\\Work\\Sangha History\\agents' : path.join(ROOT, 'data', 'kb', 'agents'));
export const CONV_DIR = path.join(OUT, 'conversations');
export const SCRATCH = path.join(TEMP_ROOT, 'agents');
export const HOME = process.env.USERPROFILE || process.env.HOME || 'C:\\Users\\Hanjo';
// Raised when the reading of a transcript changes, so transcripts that are as they were are read again once, a part of
// them each run. 1 keeps each turn whole (2026-12-21). 2 has a prompt typed again each time it was typed, the words after
// a slash command, a message with a command inside it whole, and a queued prompt that is a list of parts (2026-12-22).
// 3 has the thinking beside the turn it came before (2026-12-22).
export const CLAUDE_READING = 3;
export const TEXT_MAX = 4000;

export function ensureDirs() {
  for (const d of [OUT, CONV_DIR, SCRATCH]) fs.mkdirSync(d, { recursive: true });
}

// On machines with D:, refuse to write anywhere outside D:. On single-drive machines, restrict to ROOT or TEMP_ROOT.
function guard(p) {
  const abs = path.resolve(p);
  if (HAS_D) {
    if (!/^d:/i.test(abs)) throw new Error(`refusing to write outside D: -> ${abs}`);
    return abs;
  }
  const allowed = [path.resolve(ROOT).toLowerCase(), path.resolve(TEMP_ROOT).toLowerCase()];
  if (!allowed.some(base => abs.toLowerCase().startsWith(base))) {
    throw new Error(`refusing to write outside workspace/temp -> ${abs}`);
  }
  return abs;
}

// Puts a written file in the place of another in one step, so a program that reads it meets one of them whole. Windows
// refuses that while a program has the earlier file open, and still lets its name be taken away, so then that comes first.
export function putInPlace(tmp, p) {
  for (let i = 0; ; i++) {
    try { return fs.renameSync(tmp, p); } catch (e) { if (i > 2) throw e; if (i) try { fs.unlinkSync(p); } catch {} }
  }
}

export function writeJSON(p, obj, pretty = false) {
  const text = pretty ? JSON.stringify(obj, null, 1) : JSON.stringify(obj), tmp = path.join(OUT, `writing.${process.pid}.tmp`);
  guard(p);
  try { fs.writeFileSync(tmp, text); putInPlace(tmp, p); } catch { try { fs.unlinkSync(tmp); } catch {} fs.writeFileSync(p, text); }
}
export function readJSON(p) { return JSON.parse(fs.readFileSync(p, 'utf8')); }

// The first n characters. An emoji is two of them, and a cut that falls between the two leaves the whole emoji out.
export const firstOf = (s, n) => { const c = String(s ?? '').charCodeAt(n - 1); return String(s ?? '').slice(0, c >= 0xD800 && c <= 0xDBFF ? n - 1 : n); };

export function trunc(s, n = TEXT_MAX) {
  if (s == null) return '';
  s = String(s);
  return s.length > n ? firstOf(s, n) + `…[+${s.length - firstOf(s, n).length} chars]` : s;
}
export function safeId(s) { return String(s).replace(/[^A-Za-z0-9._-]+/g, '_').slice(0, 120); }
export function iso(t) {
  if (t == null || t === '') return null;
  if (typeof t === 'number') return new Date(t < 1e12 ? t * 1000 : t).toISOString();
  const d = new Date(t); return isNaN(d) ? null : d.toISOString();
}

// Normalised conversation shape:
// {source, model, id, title, started, ended, project, turns:[{role,t,text}], ...extra}
export function saveConversation(conv) {
  const turns = conv.turns.filter(t => String(t.text ?? '').trim() || t.thinking);
  // A source that gives the order of its turns says so, since the time of a reply can be before the time of its prompt.
  if (!conv.inOrder) turns.sort((a, b) => (a.t && b.t ? (a.t < b.t ? -1 : a.t > b.t ? 1 : 0) : 0));
  const c = {
    source: conv.source, model: conv.model || null, id: String(conv.id),
    title: conv.title || null,
    started: conv.started || turns.find(t => t.t)?.t || null,
    ended: conv.ended || [...turns].reverse().find(t => t.t)?.t || null,
    project: conv.project || null,
    ...conv.extra,
    // Each turn is kept whole. Until 2026-12-21 a turn was kept to its first TEXT_MAX characters, which left
    // 592,998,700 characters of 65,305 turns only in their transcripts, a reply's later part among them.
    turns: turns.map(t => ({ role: t.role, t: t.t || null, text: String(t.text ?? ''), ...(t.name ? { name: t.name } : {}), ...(t.thinking ? { thinking: String(t.thinking) } : {}), ...(t.again ? { again: true } : {}), ...(t.sent ? { sent: t.sent } : {}) })),
  };
  const file = `${safeId(c.source)}-${safeId(c.id)}.json`;
  writeJSON(path.join(CONV_DIR, file), c);
  const roles = {};
  for (const t of c.turns) roles[t.role] = (roles[t.role] || 0) + 1;
  return {
    file, source: c.source, model: c.model, id: c.id, title: c.title, started: c.started, ended: c.ended,
    project: c.project, turns: c.turns.length, roles, ...(conv.extra?.parent ? { parent: conv.extra.parent } : {}),
    ...(conv.extra?.automated ? { automated: true } : {}),
  };
}
