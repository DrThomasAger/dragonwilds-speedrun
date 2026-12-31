// (: SMILE (PROMPT SYSTEM) SYNTAX :)
// Reads every conversation of the Sangha History store once, and sets each beside its row in index.json and, for a
// further copy of a session, beside the session it is a copy of. It reads only.
//     node store-checks.mjs             about 5 GB read, one line for each check with pass or FAIL and its counts
//     node store-checks.mjs when-due    the same when today has no result yet, or the last one has a check that differs
// What it found is written to store-checks.json of the store, with its time, each check, and the counts by source, for the
// Instances view of Smile Client and for a later run to be set beside this one. The hourly task runs it with when-due.
// Exit code 0 when all are equal or nothing is due, 1 when a check differs, 2 when the store was being written meanwhile.
import fs from 'node:fs'; import path from 'node:path';
import { putInPlace, CLAUDE_READING, HOME } from './lib.mjs';
const STORE = process.env.SANGHA_STORE || process.env.SANGHA_KB_OUT || 'D:/Work/Sangha History/vault/agents', CONV = path.join(STORE, 'conversations'), INDEX = path.join(STORE, 'index.json');
const OUT = process.env.SANGHA_CHECKS_OUT || path.join(STORE, 'store-checks.json');
// The folder Claude Code keeps its transcripts in, one folder of it for each project.
const TRANSCRIPTS = process.env.SANGHA_TRANSCRIPTS || path.join(HOME, '.claude', 'projects');
const MARK = /…\[\+(\d+) chars\]$/, SPOKEN = new Set(['user', 'agent', 'assistant']), one = s => String(s).replace(/^\[CMD\] /, '').replace(MARK, '').replace(/\s+/g, '');
// No name has a comma, since the Instances view writes the names of the checks that differ one after another with commas.
const NAMES = ['every row has its file', 'every file has a row or its words are under one', 'one id once in a source', 'one file under one row', 'the index counts its rows',
  'the row has the source and id and title and times of its file', 'the row counts the turns of its file', 'the row counts each role of its file', 'a turn in part is shorter than its whole',
  'a turn has words or thinking or a file', 'a copy names a session that is there', 'a copy names the session itself', 'a copy is of the session it names', 'a session and its copies name each other', 'every transcript was read the newest way',
  'every session on this PC was read within two hours', 'every session the store has read has its conversation'];
const json = p => JSON.parse(fs.readFileSync(p, 'utf8'));
// A conversation of the store, or an error that says what the file is instead.
const read = f => { const c = json(path.join(CONV, f)); if (!c || !Array.isArray(c.turns)) throw new Error('no list of turns'); if (c.turns.some(t => !t || typeof t !== 'object')) throw new Error('a turn that is no turn'); return c; };
const stamp = () => { const s = fs.statSync(INDEX); return s.mtimeMs + ' ' + s.size; };
// The reader writes the conversations first and the index last. Its lock says that it is at work, unless its run has ended.
const beingWritten = () => { try { const l = json(path.join(STORE, 'ingest.lock')); if (Date.now() - Date.parse(l.started) > 2 * 3600000) return false; try { process.kill(l.pid, 0); return true; } catch (e) { return e.code === 'EPERM'; } } catch { return false; } };

// Whether a run is due, and why, from the last result.
const day = t => new Date(t).toLocaleDateString('en-GB'), whyDue = (now = Date.now()) => {
  let last; try { last = json(OUT); } catch { return 'there is no result yet'; }
  const at = Date.parse(last.at), checks = Array.isArray(last.checks) ? last.checks : [], off = checks.filter(c => !c.equal);
  if (isNaN(at)) return 'the last result has no time'; if (at > now + 60000) return 'the last result has a time that is still to come'; if (day(at) !== day(now)) return 'today has no result yet';
  if (checks.map(c => c.name).join() !== NAMES.join()) return 'the checks are others than those of the last result'; if (off.length) return `${off.length} of the last result differ`;
  return '';
};

// The sessions of Claude Code on this PC beside the conversations of the store, by the names of their files. No transcript is
// opened here. The reader marks a session it found nothing to keep in, and the others with no conversation are counted. Those
// that were so when this check began are written down as such. More of them than before are told of on the day they are first
// missing, and the count of each such day stays in the result, so a gap is seen when it comes and stays written down.
const idOf = f => (/([0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12})\.jsonl?$/.exec(f) || [])[1];
function sessionsBeside(files, seen, generated, before) {
  const has = new Set(files.map(idOf)), read = new Map(), here = new Map(), late = []; let nothing = 0, gone = 0;
  for (const [f, v] of Object.entries(seen || {})) { const id = v?.agent ? null : idOf(f); if (id) read.set(id, (read.get(id) ?? true) && v.nothing === true); }
  let folders = []; try { folders = fs.readdirSync(TRANSCRIPTS, { withFileTypes: true }).filter(d => d.isDirectory()); } catch {}
  for (const d of folders) for (const f of fs.readdirSync(path.join(TRANSCRIPTS, d.name))) { const id = /^[0-9a-f-]{36}\.jsonl$/.test(f) && idOf(f); if (id) here.set(id, [...(here.get(id) || []), path.join(TRANSCRIPTS, d.name, f)]); }
  for (const [id, at] of here) {
    if (has.has(id)) continue;
    if (read.has(id)) { if (read.get(id)) nothing++; else gone++; continue; }
    if (at.every(f => { try { return fs.statSync(f).mtimeMs < Date.parse(generated) - 2 * 3600000; } catch { return false; } })) late.push(id);
  }
  const today = new Date().toISOString().slice(0, 10), days = before?.['first missing on'] ? { ...before['first missing on'] } : { 'when this check began': gone };
  let more = gone - Object.values(days).reduce((a, b) => a + b, 0);
  if (more > 0) days[today] = (days[today] || 0) + more;
  for (const d of Object.keys(days).reverse()) { if (more >= 0) break; const less = Math.min(days[d], -more); days[d] -= less; more += less; if (!days[d] && d !== 'when this check began') delete days[d]; }
  return { late, today: days[today] || 0, sessions: { 'on this PC': here.size, 'with nothing to keep': nothing, 'read and without a conversation': gone, 'first missing on': days } };
}

function check() {
  const t0 = Date.now(), before = stamp(), idx = json(INDEX), rows = idx.conversations, by = {}, wrong = {};
  const add = (s, k, n = 1) => { (by[s] ??= {})[k] = ((by[s])[k] || 0) + n; }, note = (k, x) => { if (!NAMES.includes(k)) throw new Error('no check named ' + k); (wrong[k] ??= []).push(x); };
  const ids = new Map(), rowOf = new Map(), unread = new Set();
  for (const r of rows) {
    const s = r.source; add(s, 'conversations'); if (r.copyOf) add(s, 'copies');
    const key = s + ' ' + r.id; if (ids.has(key)) note('one id once in a source', key); else ids.set(key, r.file);
    if (rowOf.has(r.file)) note('one file under one row', r.file); else rowOf.set(r.file, r);
    let c; try { c = read(r.file); } catch (e) { unread.add(r.file); note('every row has its file', `${r.file} ${e.message.slice(0, 60)}`); continue; }
    add(s, 'turns', c.turns.length);
    const unlike = ['source', 'id', 'title', 'started', 'ended'].filter(k => String(c[k] ?? '') !== String(r[k] ?? '')); if (unlike.length) note('the row has the source and id and title and times of its file', `${r.file} ${unlike.join(' ')}`);
    if (c.turns.length !== r.turns) note('the row counts the turns of its file', `${r.file} ${r.turns} ${c.turns.length}`);
    const roles = {};
    for (const t of c.turns) {
      roles[t.role] = (roles[t.role] || 0) + 1; const text = String(t.text ?? ''), m = MARK.exec(text), left = m ? +m[1] : t.whole ? t.whole - (t.kept || 0) : null;
      if (left !== null) { add(s, 'in part'); add(s, 'characters left out', left); if (!(left > 0)) note('a turn in part is shorter than its whole', r.file); }
      else if (text.length > 4000) add(s, 'whole and over 4,000');
      if (t.thinking) { add(s, 'with thinking'); add(s, 'characters of thinking', t.thinking.length); if (!text.trim()) add(s, 'with thinking and no words'); }
      else if (!text.trim() && t.role !== 'attachment') note('a turn has words or thinking or a file', `${r.file} ${t.role}`);
      if (t.role === 'attachment') { add(s, 'attachments'); if (!t.name) add(s, 'attachments without a file name'); }
      if ((t.role === 'user' || t.role === 'agent') && /^(\[CMD\] |\/[A-Za-z][\w:-]*(\s|$))/.test(text)) add(s, /^(\[CMD\] )?\S+$/.test(text.trim()) ? 'commands alone' : 'commands with words');
    }
    const said = r.roles || {}; for (const k of new Set([...Object.keys(roles), ...Object.keys(said)])) if ((roles[k] || 0) !== (said[k] || 0)) { note('the row counts each role of its file', `${r.file} ${k} ${said[k] || 0} ${roles[k] || 0}`); break; }
    if (s === 'antigravity' && r.parent) { const first = c.turns.find(t => SPOKEN.has(t.role)); add(s, first && first.role !== 'assistant' ? 'agents that begin with their task' : 'agents that begin with a reply'); }
  }
  // The numbers the index gives of itself, which the list of sources in the Instances view shows.
  const copies = rows.filter(r => r.copyOf), told = [['total', idx.total, rows.length], ['copies', idx.copies ?? 0, copies.length], ...[...new Set([...Object.keys(idx.bySource || {}), ...Object.keys(by)])].map(s => [s, idx.bySource?.[s] ?? 0, by[s]?.conversations ?? 0])];
  for (const [k, a, b] of told) if (a !== b) note('the index counts its rows', `${k} ${a} ${b}`);
  // The spoken words of a file in one line, the last 40 kept, since the copies of a session are beside each other.
  const kept = new Map(), words = f => { let w = kept.get(f); if (w === undefined) { w = read(f).turns.filter(t => SPOKEN.has(t.role)).map(t => one(t.text)).join(''); kept.set(f, w); if (kept.size > 40) kept.delete(kept.keys().next().value); } return w; };
  // A file no row names. An agent was once stored under its own name alone, and is under its session and its name now.
  let earlier = 0; const files = fs.readdirSync(CONV).filter(f => f.endsWith('.json') && !rowOf.has(f)), lastName = f => (/(agent-[A-Za-z0-9]+)\.json$/.exec(f) || [])[1];
  if (files.length) {
    const named = new Map(); for (const r of rows) { const n = lastName(r.file); if (n) (named.get(n) || named.set(n, []).get(n)).push(r.file); }
    for (const f of files) {
      let c; try { c = read(f); } catch (e) { note('every file has a row or its words are under one', `${f} ${e.message.slice(0, 60)}`); continue; }
      const there = (named.get(lastName(f)) || []).filter(x => !unread.has(x)); if (there.length && c.turns.every(t => !SPOKEN.has(t.role) || there.some(x => words(x).includes(one(t.text))))) earlier++; else note('every file has a row or its words are under one', f);
    }
  }
  const readMs = Date.now() - t0;
  // A further copy, and the session it is named under.
  let whole = 0, spoken = 0, elsewhere = 0, prompts = 0;
  for (const r of copies) {
    const o = rowOf.get(r.copyOf) || rows.find(x => x.id === r.copyOf && !x.copyOf); if (!o) { note('a copy names a session that is there', r.file); continue; }
    if (o.copyOf) note('a copy names the session itself', r.file); else if (!(o.copies || []).some(x => x.file === r.file)) note('a session and its copies name each other', r.file);
    if (unread.has(o.file) || unread.has(r.file)) continue;
    const all = words(o.file), lost = []; let had = 0;
    for (const t of read(r.file).turns) { if (!SPOKEN.has(t.role)) continue; spoken++; const w = one(t.text); if (w && !all.includes(w)) { lost.push(String(t.text).slice(0, 160)); elsewhere++; if (t.role !== 'assistant') prompts++; } else if (w) had++; }
    if (!lost.length) whole++; else if ((by[r.source].apart ??= []).length < 11) by[r.source].apart.push([r.file, lost.length, lost[0]]);
    const a = String(r.id), b = String(o.id); if (!(a === b || a.includes(b) || b.includes(a) || had)) note('a copy is of the session it names', `${r.file} ${o.file}`);
  }
  for (const r of rows) for (const x of r.copies || []) if (rowOf.get(x.file)?.copyOf !== r.file && rowOf.get(x.file)?.copyOf !== r.id) note('a session and its copies name each other', `${r.file} ${x.file}`);
  // Each transcript of Claude Code has the number of the way it was read. One that is no longer on this PC stays as it was read.
  let seen = null; try { seen = json(path.join(STORE, 'transcripts-seen.json')); } catch {}
  const behind = Object.entries(seen || {}).filter(([f, v]) => (v?.reading || 0) < CLAUDE_READING), old = behind.filter(([f]) => fs.existsSync(f));
  for (const [f] of old) note('every transcript was read the newest way', f); if (!seen && by['claude-code']) note('every transcript was read the newest way', 'there is no transcripts-seen.json');
  let before1 = null; try { before1 = json(OUT).sessions; } catch {}
  const beside = sessionsBeside([...files, ...rowOf.keys()], seen, idx.generated, before1);
  for (const id of beside.late) note('every session on this PC was read within two hours', id);
  for (let i = 0; i < beside.today; i++) note('every session the store has read has its conversation', 'first missing today');
  const checks = NAMES.map(name => ({ name, equal: !wrong[name], differ: (wrong[name] || []).length }));
  return { moved: stamp() !== before, readMs, seen: seen ? Object.keys(seen).length : 0, wrong, result: { at: new Date().toISOString(), store: idx.generated, rows: rows.length, seconds: Math.round((Date.now() - t0) / 1000), checks,
    copies: { all: copies.length, 'word for word': whole, 'spoken turns': spoken, 'in other words': elsewhere, 'prompts in other words': prompts }, sessions: beside.sessions, 'files without a row': files.length, 'earlier files of an agent': earlier, by, wrong: Object.fromEntries(Object.entries(wrong).map(([k, v]) => [k, v.slice(0, 33)])) } };
}

function run() {
  if (process.argv[2] === 'when-due') { const why = whyDue(); if (!why) return console.log('the store was set beside its files today, and every check was equal'), 0; console.log(why); }
  // A difference found while the reader was writing can be of that moment alone, so the store is read again when its index
  // is another by then, and gives no result while the reader is still at work.
  let f; for (let i = 0; i < 3; i++) { f = check(); if (!Object.keys(f.wrong).length) break; if (beingWritten()) { console.log('the store was being written meanwhile, no result, a later run reads it'); return 2; } if (!f.moved) break; }
  const { result: r } = f, off = r.checks.filter(c => !c.equal);
  for (const c of r.checks) console.log(c.equal ? 'pass' : 'FAIL', c.name, c.equal ? '' : `${c.differ}, the first ${f.wrong[c.name].slice(0, 3).join(' | ')}`);
  console.log(`transcripts ${f.seen}, the newest way of reading ${CLAUDE_READING}, files without a row ${r['files without a row']}, of them earlier files of an agent ${r['earlier files of an agent']}`);
  console.log('sessions', Object.entries(r.sessions).map(([k, n]) => `${k} ${typeof n === 'object' ? JSON.stringify(n) : n}`).join(', '));
  console.log('copies', Object.entries(r.copies).map(([k, n]) => `${k} ${n}`).join(', '));
  for (const [s, b] of Object.entries(r.by)) console.log(s.padEnd(22), Object.entries(b).filter(([k]) => k !== 'apart').map(([k, n]) => `${k} ${n.toLocaleString('en-GB')}`).join(', '));
  const tmp = path.join(path.dirname(OUT), `writing.checks.${process.pid}.tmp`);
  try { fs.writeFileSync(tmp, JSON.stringify(r, null, 1)); putInPlace(tmp, OUT); } catch (e) { try { fs.unlinkSync(tmp); } catch {} throw e; }
  console.log(`${r.checks.length - off.length} of ${r.checks.length} pass, ${r.rows} rows, read in ${Math.round(f.readMs / 1000)} s, ${r.seconds} s in all`); return off.length ? 1 : 0;
}
process.exitCode = run();
