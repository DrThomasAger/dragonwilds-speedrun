// (: SMILE (PROMPT SYSTEM) SYNTAX :)
// Where the ChatGPT exports are on this PC, for ingest.mjs.
// OpenAI names an export by 64 characters of the account, then its date, as a zip and, once unpacked, as a folder of
// the same name. It is found by that name anywhere in the Downloads folder, so an export moved into a folder of
// Downloads is still read. On 2026-12-04 the one export with the store's newest conversations was moved to
// Downloads\Private\Archive, the reader named its earlier place, and 5,764 turns stayed at their first 4,000 characters.
import fs from 'node:fs';
import path from 'node:path';
import { spawnSync } from 'node:child_process';

const ls = dir => { try { return fs.readdirSync(dir, { withFileTypes: true }); } catch { return []; } };
export const CHATGPT_FILE = /^conversations(-\d+)?\.json$/;          // a newer export has its conversations in numbered parts
const WANTED = /^(conversations(-\d+)?|codex|user)\.json$/;
const EXPORT = /^([0-9a-f]{64}-\d{4}-\d{2}-\d{2}-.*?)(?: \(\d+\))?(\.zip)?$/i;
const TAR = process.platform === 'win32' ? path.join(process.env.SystemRoot || 'C:\\Windows', 'System32', 'tar.exe') : 'bsdtar';

// Every export under the places and two folders down, each once. One folder deeper took 44 seconds on 2026-12-22, two take 3 ms.
// An unpacked folder with conversations in it is read before the zip of its name.
export function findExports(places, depth = 2) {
  const folders = new Map(), zips = new Map();
  const walk = (dir, left) => {
    for (const e of ls(dir)) {
      const p = path.join(dir, e.name), named = EXPORT.exec(e.name);
      if (named && e.isDirectory()) { if (!folders.has(named[1]) && ls(p).some(x => CHATGPT_FILE.test(x.name))) folders.set(named[1], p); }
      else if (named && named[2] && e.isFile()) { if (!zips.has(named[1])) zips.set(named[1], p); }
      else if (e.isDirectory() && left > 0 && !/^(node_modules|\.git)$/.test(e.name)) walk(p, left - 1);
    }
  };
  for (const p of places) walk(p, depth);
  for (const n of folders.keys()) zips.delete(n);
  return [...folders.values()].map(at => ({ at, zip: false })).concat([...zips.values()].map(at => ({ at, zip: true })));
}

// The conversation, Codex and account files of one export, each with its size, its time and a way to read its text.
// A file inside a zip is read through the tar of Windows, and has the size and time of its zip.
export function exportFiles({ at, zip }) {
  const stat = f => { const s = fs.statSync(f); return { size: s.size, mtime: s.mtimeMs }; };
  if (!zip) return ls(at).filter(e => e.isFile() && WANTED.test(e.name)).map(e => {
    const file = path.join(at, e.name); return { file, name: e.name, ...stat(file), text: () => fs.readFileSync(file, 'utf8') }; });
  const run = (...args) => { const r = spawnSync(TAR, args, { maxBuffer: 1024 * 1024 * 1024 }); if (r.status !== 0) throw new Error(String(r.stderr || r.error).trim().slice(0, 200)); return r.stdout.toString('utf8'); };
  return run('-tf', at).split(/\r?\n/).filter(n => n && WANTED.test(path.posix.basename(n))).map(inside => (
    { file: `${at}\\${inside.replace(/\//g, '\\')}`, name: path.posix.basename(inside), ...stat(at), text: () => run('-xOf', at, inside) }));
}

// The part of the account's address before its @, from user.json, or null.
export function accountName(files) {
  const u = files.find(f => f.name === 'user.json'); if (!u) return null;
  try { return String(JSON.parse(u.text()).email || '').split('@')[0] || null; } catch { return null; }
}

// Whether every file is as it was at the last reading, by size and time, with the same way of reading.
export const unchanged = (files, seen, reading) => !!files.length && seen?.reading === reading && files.every(f => {
  const was = seen.files?.[f.file]; return was && was.size === f.size && was.mtime === f.mtime; });
export const asSeen = (files, reading) => ({ reading, files: Object.fromEntries(files.map(f => [f.file, { size: f.size, mtime: f.mtime }])) });

// A turn an older run kept in part is its first 4,000 characters and then …[+N chars].
const KEPT = 4000, MARK = /^\u2026\[\+(\d+) chars\]$/;
export const wholeLength = text => { const m = typeof text === 'string' && text.length > KEPT ? MARK.exec(text.slice(KEPT)) : null; return m ? KEPT + Number(m[1]) : null; };
// The store's copy when it has more prompts and replies than the export's, with each of its turns kept in part written
// whole from the export's turn of the same role, length and beginning. The export's own turns otherwise. A tool call was
// kept to its first 300 characters until 2026-12-22, and is written whole from the call of its time and beginning.
export const spoken = turns => turns.filter(t => (t.role === 'user' || t.role === 'assistant') && t.name !== 'edited' && String(t.text ?? '').trim()).length;
export function keepTheFuller(stored, turns, storedIsNewer = false) {
  if (!stored || (!storedIsNewer && spoken(stored) <= spoken(turns))) return { turns, from: 'export', filled: 0 };
  let filled = 0;
  // The store's turns get the thinking the export has beside the same words.
  const thought = new Map(turns.filter(t => t.thinking && t.text).map(t => [`${t.role}|${t.text}`, t.thinking]));
  const out = stored.map(e => {
    const mind = !e.thinking && thought.get(`${e.role}|${e.text}`), t = mind ? { ...e, thinking: mind } : e;
    const whole = wholeLength(t.text), call = !whole && t.role === 'tool'; if (!whole && !call) return t;
    const same = call ? turns.find(x => x.role === 'tool' && x.t === t.t && x.text.length > t.text.length && x.text.startsWith(t.text))
      : turns.find(x => x.role === t.role && x.text.length === whole && x.text.startsWith(t.text.slice(0, KEPT)));
    if (!same) return t; filled++; return { ...t, text: same.text };
  });
  return { turns: out, from: 'store', filled };
}

// Older exports have other names, a folder or zip for each, inside a folder named by the account. A zip with its unpacked
// folder beside it is left, since the folder is read.
export const zipsWithoutFolder = (root, depth = 2) => ls(root).flatMap(e => {
  const p = path.join(root, e.name);
  if (e.isDirectory()) return depth > 0 ? zipsWithoutFolder(p, depth - 1) : [];
  return /\.zip$/i.test(e.name) && !fs.existsSync(p.slice(0, -4)) ? [{ at: p, zip: true }] : [];
});

// OpenAI's later exports leave out some of the tool turns and custom instructions an earlier export of the same
// conversation has. Those are put where they were among the turns both have, and so is an earlier wording of a prompt.
// The person's and the model's other turns are those of the copy that was chosen, since an earlier copy can have a
// branch that was edited afterwards.
const quiet = t => t.role === 'tool' || t.role === 'tool_error' || t.role === 'system' || t.name === 'edited';
// The turns of a stored copy without those an earlier way of reading made of nothing, custom instructions with no words
// and an error of a tool that ran well.
export const storedTurnsThatAreSo = (turns, ran) => turns.filter(t => !(t.role === 'system' && t.text.trim() === '[custom instructions]')
  && !(t.role === 'tool_error' && ran.has(`${t.t}|${t.text.slice(0, 200)}`)));
export function withQuietTurns(turns, earlier) {
  const key = t => `${t.role}|${t.t}|${String(t.text).slice(0, 200)}`, spot = t => `${t.role}|${t.t}`;
  const have = new Set(turns.map(key)), out = [...turns]; let at = 0, added = 0;
  for (const e of earlier) {
    const same = quiet(e) ? key : spot, i = out.findIndex((x, k) => k >= at && same(x) === same(e));
    if (i >= 0) { at = i + 1; continue; }
    if (!quiet(e) || have.has(key(e))) continue;
    out.splice(at++, 0, e); have.add(key(e)); added++;
  }
  return { turns: out, added };
}
