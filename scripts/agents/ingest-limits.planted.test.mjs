// (: SMILE (PROMPT SYSTEM) SYNTAX :)
// The store's reader run on a planted user folder and a planted store under D:\Temp, for its own limits, one run
// at a time by its lock, the 20 minutes of reading that carries later transcripts to the next run, the index written through a second
// file, normal priority, and the line each run appends to runs.jsonl. The real store is not touched.
// Run with node scripts/agents/ingest-limits.planted.test.mjs
import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import { spawnSync } from 'node:child_process';
import { fileURLToPath } from 'node:url';

let pass = 0, fail = 0;
const check = (name, ok, got) => { if (ok) { pass++; console.log('PASS', name); } else { fail++; console.log('FAIL', name, '| got', JSON.stringify(got)); } };
const HERE = path.dirname(fileURLToPath(import.meta.url));
const ROOT = fs.mkdtempSync(path.join(fs.existsSync('D:\\Temp') ? 'D:\\Temp' : os.tmpdir(), 'reader-limits-'));
const USER = path.join(ROOT, 'user'), STORE = path.join(ROOT, 'store'), P = path.join(USER, '.claude', 'projects', 'D--Temp-orchard');
const line = o => JSON.stringify(o) + '\n';
const session = id => line({ type: 'user', sessionId: id, cwd: 'D:\\Temp\\orchard', timestamp: '2026-12-22T00:00:00.000Z', message: { content: 'A blessing for the orchard' } })
  + line({ type: 'assistant', sessionId: id, timestamp: '2026-12-22T00:00:04.000Z', message: { model: 'claude-opus-5-5', content: [{ type: 'text', text: 'May every tree be well.' }] } });
fs.mkdirSync(P, { recursive: true });
fs.writeFileSync(path.join(P, 'sess-plum.jsonl'), session('sess-plum'));
fs.mkdirSync(path.join(STORE, 'conversations'), { recursive: true });
// every transcript of the roots outside the planted folder is given as read and whole, so none of those is read
const seen = {}, realSeen = 'D:\\Work\\Sangha History\\vault\\agents\\transcripts-seen.json';
if (fs.existsSync(realSeen)) for (const [f, v] of Object.entries(JSON.parse(fs.readFileSync(realSeen, 'utf8')))) if (!f.toLowerCase().startsWith('c:\\users\\')) seen[f] = { ...v, whole: true };
const seenFile = path.join(STORE, 'transcripts-seen.json');
fs.writeFileSync(seenFile, JSON.stringify(seen));
const LOCK = path.join(STORE, 'ingest.lock'), RUNS = path.join(STORE, 'runs.jsonl');
const run = extra => spawnSync(process.execPath, [path.join(HERE, 'ingest.mjs'), '--only=claude'],
  { encoding: 'utf8', env: { ...process.env, USERPROFILE: USER, HOME: USER, SANGHA_KB_OUT: STORE, TEMP: 'D:\\Temp', TMP: 'D:\\Temp', ...extra }, maxBuffer: 64 * 1024 * 1024 });
const lastRun = () => { const ls = fs.existsSync(RUNS) ? fs.readFileSync(RUNS, 'utf8').trim().split('\n') : []; return ls.length ? JSON.parse(ls[ls.length - 1]) : null; };
const conv = name => fs.existsSync(path.join(STORE, 'conversations', name));

// a lock written by a live run younger than two hours
fs.writeFileSync(LOCK, JSON.stringify({ pid: process.pid, started: new Date().toISOString() }));
let r = run();
check('a run that meets the lock of a live run ends with 0 and says it was skipped', r.status === 0 && /skipped, a run started at/.test(r.stdout), { status: r.status, out: r.stdout.slice(0, 200) });
check('the skipped run writes its line to runs.jsonl and no index', lastRun() && lastRun().skipped === true && !fs.existsSync(path.join(STORE, 'index.json')), lastRun());
check('the skipped run leaves the other run\'s lock in place', fs.existsSync(LOCK) && JSON.parse(fs.readFileSync(LOCK, 'utf8')).pid === process.pid, null);

// the same live pid, with a lock written three hours ago
fs.writeFileSync(LOCK, JSON.stringify({ pid: process.pid, started: new Date(Date.now() - 3 * 3600000).toISOString() }));
r = run({ SANGHA_READING_MIN: '0' });
check('a lock older than two hours is taken over', r.status === 0 && /took over the lock/.test(r.stdout), r.stdout.slice(0, 200));
// The other roots on D are given as read from the real store's record, and a transcript there that changed since
// is carried too, so the count is at least 1 and the planted one is among them.
check('past a reading time of 0 minutes the new transcript is carried and no conversation is written for it', /\d+ new or changed transcripts carried/.test(r.stdout) && !conv('claude-code-sess-plum.json') && lastRun().claude.carried >= 1, { carried: lastRun() && lastRun().claude });
check('a carried transcript is not marked as read', !Object.keys(JSON.parse(fs.readFileSync(seenFile, 'utf8'))).some(f => f.endsWith('sess-plum.jsonl')), null);
check('the run removes its own lock at its end', !fs.existsSync(LOCK), null);

// a lock of a run that has ended
fs.writeFileSync(LOCK, JSON.stringify({ pid: 4194300, started: new Date().toISOString() }));
const t0 = Date.now(); r = run(); const ms = Date.now() - t0;
check(`a lock whose run has ended is taken over, and the run ends with 0 in ${ms} ms`, r.status === 0 && /took over the lock/.test(r.stdout), r.stdout.slice(0, 200));
check('the carried transcript is read by the next run', conv('claude-code-sess-plum.json'), fs.readdirSync(path.join(STORE, 'conversations')));
const last = lastRun();
check('the run line carries its seconds, processor seconds, free memory, priority and total', last && last.seconds >= 0 && last.cpuSeconds >= 0 && last.freeMB > 0 && last.priority === 'normal' && last.total >= 1 && last.skipped === undefined, last);
check('the index is whole and no second file is left beside it', JSON.parse(fs.readFileSync(path.join(STORE, 'index.json'), 'utf8')).total >= 1 && !fs.existsSync(path.join(STORE, 'index.json.writing')) && !fs.existsSync(path.join(STORE, 'sources.json.writing')), fs.readdirSync(STORE));
check('runs.jsonl has one line for each of the three runs', fs.readFileSync(RUNS, 'utf8').trim().split('\n').length === 3, fs.readFileSync(RUNS, 'utf8').trim().split('\n').length);

fs.rmSync(ROOT, { recursive: true, force: true });
console.log(`${pass} of ${pass + fail} pass`);
process.exitCode = fail ? 1 : 0;
