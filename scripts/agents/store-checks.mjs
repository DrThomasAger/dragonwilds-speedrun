// (: SMILE (PROMPT SYSTEM) SYNTAX :)
// Reads every conversation of the Sangha History store once, and sets each beside its row in index.json and, for a
// further copy of a session, beside the session it is a copy of. It reads only.
//     node store-checks.mjs            about 5 GB read, one line for each check with pass or FAIL and its counts
// What it found is written to store-checks.json of the store, with its time, each check, and the counts by source, for the
// Instances view of Smile Client and for a later run to be set beside this one. The hourly task runs it once a day.
import fs from 'node:fs'; import path from 'node:path';
const STORE = process.env.SANGHA_STORE || process.env.SANGHA_KB_OUT || 'D:/Work/Sangha History/vault/agents', CONV = path.join(STORE, 'conversations');
const OUT = process.env.SANGHA_CHECKS_OUT || path.join(STORE, 'store-checks.json');
const t0 = Date.now(), idx = JSON.parse(fs.readFileSync(path.join(STORE, 'index.json'), 'utf8')), rows = idx.conversations;
const MARK = /…\[\+(\d+) chars\]$/, SPOKEN = new Set(['user', 'agent', 'assistant']), one = s => String(s).replace(/^\[CMD\] /, '').replace(MARK, '').replace(/\s+/g, '');
const read = f => JSON.parse(fs.readFileSync(path.join(CONV, f), 'utf8'));
const by = {}, add = (s, k, n = 1) => { (by[s] ??= {})[k] = ((by[s])[k] || 0) + n; }, wrong = {}, note = (k, x) => { (wrong[k] ??= []).push(x); };
const ids = new Map();
for (const r of rows) {
  const s = r.source; add(s, 'conversations'); if (r.copyOf) add(s, 'copies');
  const key = s + ' ' + r.id; if (ids.has(key)) note('one id once in a source', key); else ids.set(key, r.file);
  let c; try { c = read(r.file); } catch (e) { note('every row has its file', `${r.file} ${e.message.slice(0, 60)}`); continue; }
  add(s, 'turns', c.turns.length);
  if (c.turns.length !== r.turns) note('the row counts the turns of its file', `${r.file} ${r.turns} ${c.turns.length}`);
  const roles = {};
  for (const t of c.turns) {
    roles[t.role] = (roles[t.role] || 0) + 1; const text = String(t.text ?? ''), m = MARK.exec(text);
    if (m || t.whole) { add(s, 'in part'); add(s, 'characters left out', m ? +m[1] : t.whole - t.kept); if (t.whole && !(t.whole > t.kept)) note('a turn in part is shorter than its whole', r.file); }
    else if (text.length > 4000) add(s, 'whole and over 4,000');
    if (t.thinking) { add(s, 'with thinking'); add(s, 'characters of thinking', t.thinking.length); if (!text.trim()) add(s, 'with thinking and no words'); }
    else if (!text.trim() && t.role !== 'attachment') note('a turn has words, thinking or a file', `${r.file} ${t.role}`);
    if (t.role === 'attachment') { add(s, 'attachments'); if (!t.name) add(s, 'attachments without a file name'); }
    if ((t.role === 'user' || t.role === 'agent') && /^(\[CMD\] |\/[A-Za-z][\w:-]*(\s|$))/.test(text)) add(s, /^(\[CMD\] )?\S+$/.test(text.trim()) ? 'commands alone' : 'commands with words');
  }
  if (r.roles) for (const k of new Set([...Object.keys(roles), ...Object.keys(r.roles)])) if ((roles[k] || 0) !== (r.roles[k] || 0)) { note('the row counts each role of its file', `${r.file} ${k} ${r.roles[k] || 0} ${roles[k] || 0}`); break; }
  if (s === 'antigravity' && r.parent) { const first = c.turns.find(t => SPOKEN.has(t.role)); add(s, first && first.role !== 'assistant' ? 'agents that begin with their task' : 'agents that begin with a reply'); }
}
const readMs = Date.now() - t0;
// A further copy, and the session it is named under.
const rowOf = new Map(rows.map(r => [r.file, r])), pairs = rows.filter(r => r.copyOf); let whole = 0, spoken = 0, elsewhere = 0; const cache = new Map();
const words = f => { let w = cache.get(f); if (!w) { w = read(f).turns.filter(t => SPOKEN.has(t.role)).map(t => one(t.text)).join(''); cache.set(f, w); if (cache.size > 40) cache.delete(cache.keys().next().value); } return w; };
for (const r of pairs) {
  const o = rowOf.get(r.copyOf) || rows.find(x => x.id === r.copyOf && !x.copyOf); if (!o) { note('a copy names a session that is there', r.file); continue; }
  if (o.copyOf) note('a copy names the session itself', r.file);
  const all = words(o.file), lost = [];
  for (const t of read(r.file).turns) { if (!SPOKEN.has(t.role)) continue; spoken++; const w = one(t.text); if (w && !all.includes(w)) { lost.push(String(t.text).slice(0, 160)); elsewhere++; } }
  if (!lost.length) whole++; else if ((by[r.source].apart ??= []).length < 11) by[r.source].apart.push([r.file, lost.length, lost[0]]);
}
const names = ['every row has its file', 'one id once in a source', 'the row counts the turns of its file', 'the row counts each role of its file', 'a turn in part is shorter than its whole', 'a turn has words, thinking or a file', 'a copy names a session that is there', 'a copy names the session itself'];
let failed = 0; const checks = []; for (const n of names) { const w = wrong[n] || []; checks.push({ name: n, equal: !w.length, differ: w.length }); if (w.length) failed++; console.log(w.length ? 'FAIL' : 'pass', n, w.length ? `${w.length}, the first ${w.slice(0, 3).join(' | ')}` : ''); }
const seenFile = path.join(STORE, 'transcripts-seen.json'), seen = fs.existsSync(seenFile) ? Object.values(JSON.parse(fs.readFileSync(seenFile, 'utf8'))) : [], top = seen.reduce((m, v) => Math.max(m, v.reading || 0), 0), behind = seen.filter(v => (v.reading || 0) < top).length;
if (behind) failed++; checks.push({ name: 'every transcript was read the newest way', equal: !behind, differ: behind }); console.log(behind ? 'FAIL' : 'pass', 'every transcript was read the newest way', `reading ${top}, ${seen.length} transcripts, ${behind} behind`);
console.log(`copies ${pairs.length}, with every spoken turn word for word in the session ${whole}, spoken turns ${spoken}, in other words ${elsewhere}`);
for (const [s, b] of Object.entries(by)) console.log(s.padEnd(22), Object.entries(b).filter(([k]) => k !== 'apart').map(([k, n]) => `${k} ${n.toLocaleString('en-GB')}`).join(', '));
fs.writeFileSync(OUT + '.writing', JSON.stringify({ at: new Date().toISOString(), store: idx.generated, rows: rows.length, seconds: Math.round((Date.now() - t0) / 1000), checks, by, wrong: Object.fromEntries(Object.entries(wrong).map(([k, v]) => [k, v.slice(0, 33)])) }, null, 1)); fs.renameSync(OUT + '.writing', OUT);
console.log(`${names.length + 1 - failed} of ${names.length + 1} pass, ${rows.length} rows, read in ${Math.round(readMs / 1000)} s, ${Math.round((Date.now() - t0) / 1000)} s in all`); process.exitCode = failed ? 1 : 0;
