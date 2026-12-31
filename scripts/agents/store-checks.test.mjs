// A planted store beside its rows, equal in every check, and then with one difference of each kind, and the situations a
// second reading found on 2026-12-22. node store-checks.test.mjs
import fs from 'node:fs'; import path from 'node:path'; import { spawnSync } from 'node:child_process'; import { fileURLToPath } from 'node:url';
import { CLAUDE_READING } from './lib.mjs';
const here = path.dirname(fileURLToPath(import.meta.url)), dir = fs.mkdtempSync(path.join(fs.existsSync('D:/Temp') ? 'D:/Temp' : (process.env.TEMP || '/tmp'), 'store-checks-'));
const conv = path.join(dir, 'conversations'), out = path.join(dir, 'store-checks.json'), there = path.join(dir, 'a.jsonl');
let good = 0, all = 0; const is = (name, ok, more = '') => { all++; if (ok) good++; console.log(ok ? 'pass' : 'FAIL', name, ok ? '' : more); };
const T = '2026-12-22T10:00:00.000Z', say = (role, text, more = {}) => ({ role, t: T, text, ...more });
const planted = () => ({
  rows: [
    { source: 'claude-code', id: 'rose', title: 'A rose', started: T, ended: T, file: 'claude-code-rose.json', turns: 2, roles: { user: 1, assistant: 1 }, copies: [{ source: 'claude-code-harvest', file: 'claude-code-harvest-rose.json' }] },
    { source: 'claude-code-harvest', id: 'rose', title: 'A rose', started: T, ended: T, file: 'claude-code-harvest-rose.json', turns: 1, roles: { user: 1 }, copyOf: 'claude-code-rose.json' },
    { source: 'kimi', id: 'lily', title: 'A lily', started: T, ended: T, file: 'kimi-lily.json', turns: 1, roles: { attachment: 1 } }],
  turns: { 'claude-code-rose.json': [say('user', 'plant a rose'), say('assistant', '', { thinking: 'where the sun is' })], 'claude-code-harvest-rose.json': [say('user', 'plant  a rose')], 'kimi-lily.json': [say('attachment', '', { name: 'lily.png' })] },
  heads: {}, texts: {}, seen: { [there]: { reading: CLAUDE_READING }, 'b.jsonl': { reading: CLAUDE_READING } }, index: {}, last: null, lock: null });
// the numbers of the index, as the reader writes them
const numbers = p => ({ generated: '2026-12-22T10:30:00.000Z', total: p.rows.length, copies: p.rows.filter(r => r.copyOf).length, bySource: p.rows.reduce((m, r) => ({ ...m, [r.source]: (m[r.source] || 0) + 1 }), {}), ...p.index });
function plant(change = () => {}) {
  const p = planted(); change(p); fs.rmSync(dir, { recursive: true, force: true }); fs.mkdirSync(conv, { recursive: true }); fs.writeFileSync(there, '');
  for (const [f, turns] of Object.entries(p.turns)) { const r = p.rows.find(r => r.file === f) || {}; fs.writeFileSync(path.join(conv, f), f in p.texts ? p.texts[f] : JSON.stringify({ source: r.source, id: r.id, title: r.title, started: r.started, ended: r.ended, ...p.heads[f], turns })); }
  fs.writeFileSync(path.join(dir, 'index.json'), JSON.stringify({ ...numbers(p), conversations: p.rows })); if (p.seen) fs.writeFileSync(path.join(dir, 'transcripts-seen.json'), JSON.stringify(p.seen));
  if (p.last) fs.writeFileSync(out, typeof p.last === 'string' ? p.last : JSON.stringify(p.last)); if (p.lock) fs.writeFileSync(path.join(dir, 'ingest.lock'), JSON.stringify(p.lock));
}
function go({ args = [], before = '' } = {}) {
  const pre = path.join(dir, 'before.mjs'); if (before) fs.writeFileSync(pre, before);
  const r = spawnSync(process.execPath, [...(before ? ['--import', 'file:///' + pre.replace(/\\/g, '/')] : []), path.join(here, 'store-checks.mjs'), ...args], { encoding: 'utf8', env: { ...process.env, SANGHA_STORE: dir, SANGHA_CHECKS_OUT: '', SANGHA_TRANSCRIPTS: path.join(dir, 'projects'), PLANTED: dir } });
  let found = null; try { found = JSON.parse(fs.readFileSync(out, 'utf8')); } catch {} return { code: r.status, out: r.stdout + r.stderr, found };
}
const run = change => { plant(change); return go(); }, N = 17;
const e = run(); is('a store equal to its files passes each check', e.code === 0 && e.found?.checks.length === N && e.found.checks.every(c => c.equal && c.differ === 0), e.out);
is('what it found has its time, the store it read and the rows', Date.parse(e.found?.at) > 0 && e.found.store === '2026-12-22T10:30:00.000Z' && e.found.rows === 3, JSON.stringify(e.found).slice(0, 300));
is('no half written file stays', !fs.readdirSync(dir).some(f => /writing/.test(f)));
is('no name of a check has a comma, since the names are shown one after another with commas', e.found.checks.every(c => !c.name.includes(',')));
const off = r => (r.found?.checks || []).filter(c => !c.equal).map(c => `${c.name} ${c.differ}`), names = (what, change, ...want) => { const r = run(change); is(what, r.code === 1 && off(r).join('|') === want.join('|'), off(r).join('|') + ' ' + r.out.slice(0, 700)); };
const one = (name, change, what = '') => names('one difference is found, ' + name + what, change, name + ' 1');
one('every row has its file', p => { delete p.turns['kimi-lily.json']; });
for (const [what, text] of [['an empty file', ''], ['half a file', '{"turns":[{"role":"us'], ['a file that is null', 'null'], ['no list of turns', '{"source":"kimi","id":"lily"}'], ['turns that are null', '{"turns":null}'], ['turns that are an object', '{"turns":{}}'], ['a turn that is null', '{"turns":[null]}'], ['a list', '[]']])
  one('every row has its file', p => { p.texts['kimi-lily.json'] = text; }, ', ' + what);
one('every row has its file', p => { delete p.turns['claude-code-rose.json']; }, ', a session that has a copy');
one('every row has its file', p => { p.texts['claude-code-harvest-rose.json'] = ''; }, ', a copy');
one('every file has a row or its words are under one', p => { p.turns['kimi-iris.json'] = [say('user', 'water the iris')]; });
one('every file has a row or its words are under one', p => { p.turns['claude-code-subagent-agent-a1.json'] = [say('user', 'water the iris')]; p.rows.push({ source: 'claude-code-subagent', id: 'rose-agent-a1', title: null, started: T, ended: T, file: 'claude-code-subagent-rose-agent-a1.json', turns: 1, roles: { user: 1 } }); p.turns['claude-code-subagent-rose-agent-a1.json'] = [say('user', 'water the lotus')]; }, ', an agent with other words');
{ const r = run(p => { p.turns['claude-code-subagent-agent-a1.json'] = [say('user', 'water the iris')]; p.rows.push({ source: 'claude-code-subagent', id: 'rose-agent-a1', title: null, started: T, ended: T, file: 'claude-code-subagent-rose-agent-a1.json', turns: 1, roles: { user: 1 } }); p.turns['claude-code-subagent-rose-agent-a1.json'] = [say('user', 'water the  iris')]; });
  is('an earlier file of an agent, whose words are under its row, is counted and is no difference', r.code === 0 && r.found['files without a row'] === 1 && r.found['earlier files of an agent'] === 1, r.out.slice(0, 700)); }
names('one id once in a source', p => { p.rows.push({ ...p.rows[2], file: 'kimi-lily2.json' }); p.turns['kimi-lily2.json'] = p.turns['kimi-lily.json']; }, 'one id once in a source 1');
names('two rows of one file, each of its own id, are found', p => { p.rows.push({ ...p.rows[2], id: 'iris' }); }, 'one file under one row 1', 'the row has the source and id and title and times of its file 1');
for (const [k, v] of [['source', 'glm'], ['id', 'iris'], ['title', 'An iris'], ['started', '2026-12-21T10:00:00.000Z'], ['ended', '2026-12-21T10:00:00.000Z']]) one('the row has the source and id and title and times of its file', p => { p.heads['kimi-lily.json'] = { [k]: v }; }, ', ' + k);
one('the index counts its rows', p => { p.index.total = 4; }, ', the total'); one('the index counts its rows', p => { p.index.copies = 0; }, ', the copies'); one('the index counts its rows', p => { p.index.bySource = { 'claude-code': 1, 'claude-code-harvest': 1, kimi: 2 }; }, ', a source');
one('the row counts the turns of its file', p => { p.rows[0].turns = 3; });
one('the row counts each role of its file', p => { p.rows[0].roles = { user: 2, assistant: 1 }; });
one('the row counts each role of its file', p => { delete p.rows[0].roles; }, ', a row without roles');
one('a turn in part is shorter than its whole', p => { p.turns['claude-code-rose.json'][0] = say('user', 'plant a rose', { whole: 5, kept: 5 }); });
one('a turn in part is shorter than its whole', p => { p.turns['claude-code-rose.json'][0] = say('user', 'plant a rose…[+0 chars]'); }, ', by its mark');
{ const r = run(p => { p.turns['claude-code-rose.json'][0] = say('user', 'plant a rose…[+22 chars]'); }); is('a turn in part, by its mark, is counted with what was left out', r.code === 0 && r.found.by['claude-code']['in part'] === 1 && r.found.by['claude-code']['characters left out'] === 22, r.out.slice(0, 700)); }
one('a turn has words or thinking or a file', p => { p.turns['claude-code-rose.json'][1] = say('assistant', '  '); });
names('a copy names a session that is there', p => { p.rows[1].copyOf = 'claude-code-iris.json'; }, 'a copy names a session that is there 1', 'a session and its copies name each other 1');
names('a copy names the session itself', p => { p.rows[0].copyOf = 'kimi-lily.json'; p.rows[2].copies = [{ file: 'claude-code-rose.json' }]; p.turns['kimi-lily.json'].push(say('user', 'plant a rose')); p.rows[2].turns = 2; p.rows[2].roles = { attachment: 1, user: 1 }; }, 'a copy names the session itself 1');
one('a copy is of the session it names', p => { delete p.rows[0].copies; p.rows[1].copyOf = 'kimi-lily.json'; p.rows[2].copies = [{ file: 'claude-code-harvest-rose.json' }]; });
one('a session and its copies name each other', p => { p.rows[0].copies.push({ file: 'claude-code-iris.json' }); }, ', a copy that is not there'); one('a session and its copies name each other', p => { delete p.rows[0].copies; }, ', a session that does not name its copy');
{ const r = run(p => { p.turns['claude-code-harvest-rose.json'].push(say('user', 'water the lotus'), say('assistant', 'It is watered')); p.rows[1].turns = 3; p.rows[1].roles = { user: 2, assistant: 1 }; });
  is('the spoken turns of a copy in other words are counted in the result, the prompts among them', r.code === 0 && JSON.stringify(r.found.copies) === JSON.stringify({ all: 1, 'word for word': 0, 'spoken turns': 3, 'in other words': 2, 'prompts in other words': 1 }), JSON.stringify(r.found?.copies)); }
one('every transcript was read the newest way', p => { p.seen[there].reading = CLAUDE_READING - 1; });
one('every transcript was read the newest way', p => { p.seen = null; }, ', without the list of transcripts');
{ const r = run(p => { p.seen['b.jsonl'].reading = CLAUDE_READING - 1; }); is('a transcript that is no longer on this PC stays as it was read, and is no difference', r.code === 0, off(r).join('|')); }

// the reader at work while the check reads
const reader = `import fs from 'node:fs'; import path from 'node:path'; const d = process.env.PLANTED, was = fs.readFileSync; let once = false;
fs.readFileSync = (f, ...a) => { const x = was(f, ...a); if (!once && String(f).endsWith('index.json')) { once = true; STEP } return x; };`;
const third = `const c = path.join(d, 'conversations', 'claude-code-rose.json'), j = JSON.parse(was(c, 'utf8')); j.turns.push({ role: 'assistant', t: '${T}', text: 'It is planted' }); fs.writeFileSync(c, JSON.stringify(j));`;
{ plant(p => { p.last = { at: '2026-12-21T07:20:00.000Z', checks: [] }; p.lock = { pid: process.pid, started: new Date().toISOString() }; }); const r = go({ before: reader.replace('STEP', third) }); is('a store that is being written gives no result, and the earlier one stays', r.code === 2 && r.found.at === '2026-12-21T07:20:00.000Z' && /no result/.test(r.out), r.out.slice(0, 700)); }
{ plant(); const r = go({ before: reader.replace('STEP', third + `const i = path.join(d, 'index.json'), x = JSON.parse(was(i, 'utf8')); x.conversations[0].turns = 3; x.conversations[0].roles.assistant = 2; fs.writeFileSync(i, JSON.stringify(x));`) }); is('a store that was written meanwhile is read again, and is equal', r.code === 0 && r.found.checks.every(c => c.equal), r.out.slice(0, 700)); }
{ plant(p => { p.rows[0].turns = 3; p.lock = { pid: 999999999, started: new Date().toISOString() }; }); const r = go(); is('the lock of a run that has ended leaves a difference as it is', r.code === 1 && off(r).join() === 'the row counts the turns of its file 1', r.out.slice(0, 700)); }

// the sessions on this PC beside the store, by the names of their files
const ids = [1, 2, 3].map(n => `${String(n).repeat(8)}-2222-4333-8444-555555555555`), DAY = 86400000, told = r => r.found?.sessions || {}, today = new Date().toISOString().slice(0, 10);
const put = (id, age = DAY, folder = 'pond') => { const f = path.join(dir, 'projects', folder, id + '.jsonl'); fs.mkdirSync(path.dirname(f), { recursive: true }); fs.writeFileSync(f, 'a transcript that is not opened'); const t = new Date(Date.parse('2026-12-22T10:30:00.000Z') - age); fs.utimesSync(f, t, t); return f; };
const stored = p => { p.rows.push({ source: 'claude-code', id: ids[0], title: 'A pond', started: T, ended: T, file: `claude-code-${ids[0]}.json`, turns: 1, roles: { user: 1 } }); p.turns[`claude-code-${ids[0]}.json`] = [say('user', 'look at the pond')]; };
const seenAs = more => { const s = path.join(dir, 'transcripts-seen.json'), j = JSON.parse(fs.readFileSync(s, 'utf8')); fs.writeFileSync(s, JSON.stringify({ ...j, ...more })); }, way = (id, more = {}) => ({ id, reading: CLAUDE_READING, ...more });
{ plant(stored); put(ids[0]); const r = go(); is('a session with its conversation is no difference', r.code === 0 && told(r)['on this PC'] === 1 && told(r)['read and without a conversation'] === 0, r.out.slice(0, 700)); }
{ plant(stored); put(ids[0]); put(ids[1]); const r = go(); is('a session the reader has not met in two hours is found', r.code === 1 && off(r).join() === 'every session on this PC was read within two hours 1' && r.found.wrong['every session on this PC was read within two hours'][0] === ids[1], r.out.slice(0, 700)); }
{ plant(stored); put(ids[0]); put(ids[1], 3600000); const r = go(); is('one that was written in the last two hours is left to the next run', r.code === 0, r.out.slice(0, 700)); }
{ plant(stored); put(ids[0]); seenAs({ [put(ids[1])]: way(ids[1], { nothing: true }) }); const r = go(); is('one the reader found nothing to keep in is counted as such', r.code === 0 && told(r)['with nothing to keep'] === 1 && told(r)['read and without a conversation'] === 0, r.out.slice(0, 700)); }
{ plant(stored); put(ids[0]); const a = put(ids[1]); seenAs({ [a]: way(ids[1]) }); let r = go(); is('one that was missing when the check began is counted and is no difference', r.code === 0 && told(r)['first missing on']['when this check began'] === 1, r.out.slice(0, 700));
  const b = put(ids[2]); seenAs({ [b]: way(ids[2]) }); r = go(); is('one that is missing since is told of on its day', r.code === 1 && off(r).join() === 'every session the store has read has its conversation 1' && told(r)['first missing on'][today] === 1, r.out.slice(0, 700));
  r = go(); is('and again in each run of that day', r.code === 1 && told(r)['first missing on'][today] === 1, r.out.slice(0, 700));
  const f = JSON.parse(fs.readFileSync(out, 'utf8')); f.sessions['first missing on'] = { 'when this check began': 1, '2026-12-01': 1 }; fs.writeFileSync(out, JSON.stringify(f)); r = go(); is('the day after it stays written down and is no difference', r.code === 0 && told(r)['first missing on']['2026-12-01'] === 1 && told(r)['read and without a conversation'] === 2, r.out.slice(0, 700));
  fs.rmSync(b); r = go(); is('one that is no longer missing is taken off its day', r.code === 0 && JSON.stringify(told(r)['first missing on']) === '{"when this check began":1}', r.out.slice(0, 700)); }
{ plant(stored); put(ids[0]); const a = put(ids[1]), b = put(ids[1], DAY, 'meadow'); seenAs({ [a]: way(ids[1], { nothing: true }), [b]: way(ids[1]) }); const r = go(); is('a session of two transcripts has nothing to keep only when both have', told(r)['on this PC'] === 2 && told(r)['with nothing to keep'] === 0 && told(r)['read and without a conversation'] === 1, r.out.slice(0, 700)); }
{ plant(stored); const r = go(); is('a PC with no transcripts is no difference', r.code === 0 && told(r)['on this PC'] === 0, r.out.slice(0, 700)); }

// two checks at one time, and a program that has the result open
{ plant(p => { p.last = { at: '2026-12-21T07:20:00.000Z', checks: [] }; }); const h = fs.openSync(out, 'r'); const r = go(); fs.closeSync(h); is('the result is put in place while a program has the earlier one open', r.code === 0 && r.found.checks?.length === N && !fs.readdirSync(dir).some(f => /writing/.test(f)), r.out.slice(0, 700)); }
{ plant(); const r = go({ before: `import fs from 'node:fs'; import path from 'node:path'; import { spawnSync } from 'node:child_process'; const was = fs.renameSync; let once = false; fs.renameSync = (a, b) => { if (!once && !process.env.SECOND) { once = true; const r = spawnSync(process.execPath, [${JSON.stringify(path.join(here, 'store-checks.mjs'))}], { env: { ...process.env, SECOND: '1', NODE_OPTIONS: '' } }); console.log('second ' + r.status); } return was(a, b); };` }); is('two checks at one time both end, and the result is whole', r.code === 0 && /second 0/.test(r.out) && r.found?.checks.length === N, r.out.slice(0, 700)); }

// when a run is due
const NOW = new Date().toISOString(), last = (at, checks = e.found.checks) => ({ at, checks }), due = (what, l, want) => { plant(p => { p.last = l; }); const r = go({ args: ['when-due'] }), ran = / of 17 pass/.test(r.out); is(what, r.code === 0 && ran === want, r.out.slice(0, 400)); };
due('the first run of a day is due', last(new Date(Date.now() - 26 * 3600000).toISOString()), true); due('a second run of a day is not', last(NOW), false); due('it is due with no result', null, true); due('it is due with half a result', '{"at":"2026', true); due('it is due with a result without a time', { checks: e.found.checks }, true);
due('it is due when the last time is still to come', last(new Date(Date.now() + 26 * 3600000).toISOString()), true); due('it is due while a check differs', last(NOW, e.found.checks.map((c, i) => i ? c : { ...c, equal: false, differ: 1 })), true); due('it is due when the checks are others', last(NOW, e.found.checks.slice(1)), true);
fs.rmSync(dir, { recursive: true, force: true }); console.log(`${good} of ${all} pass`); process.exitCode = good === all ? 0 : 1;
