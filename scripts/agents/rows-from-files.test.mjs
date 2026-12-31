// (: SMILE (PROMPT SYSTEM) SYNTAX :)
// The rows made from conversation files, checked alone and then through the whole reader on a planted store whose index is
// gone. The real store stays as it is. Run with node scripts/agents/rows-from-files.test.mjs
import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import { spawnSync } from 'node:child_process';
import { fileURLToPath } from 'node:url';
import { rowOfFile, missingRows, mendRows } from './rows-from-files.mjs';

let pass = 0, fail = 0;
const check = (name, ok, got) => { if (ok) { pass++; console.log('PASS', name); } else { fail++; console.log('FAIL', name, '| got', JSON.stringify(got)); } };
const same = (a, b) => JSON.stringify(a) === JSON.stringify(b);
const ROOT = fs.mkdtempSync(path.join(fs.existsSync('D:\\Temp') ? 'D:\\Temp' : os.tmpdir(), 'rows-from-files-'));
const STORE = path.join(ROOT, 'store'), CONV = path.join(STORE, 'conversations'), USER = path.join(ROOT, 'user');
fs.mkdirSync(CONV, { recursive: true }); fs.mkdirSync(USER, { recursive: true });
const plant = (f, c) => fs.writeFileSync(path.join(CONV, f), JSON.stringify(c));
const lotus = { source: 'kimi', model: 'kimi', id: 'lotus', title: 'A lotus pond', started: null, ended: null, project: 'kimi', downloaded: '2026-11-22T08:00:00.000Z', turns: [{ role: 'user', t: null, text: 'How deep is a lotus pond' }, { role: 'assistant', t: null, text: 'About a metre.' }] };
const agent = id => ({ source: 'claude-code-subagent', model: null, id, title: 'Count the lilies', started: '2026-12-01T00:00:00.000Z', ended: '2026-12-01T00:00:04.000Z', project: 'pond', parent: 'claude-code-s1', turns: [{ role: 'agent', t: null, text: 'Count the lilies' }] });

check('a file gives the row it would have had', same(rowOfFile('kimi-lotus.json', lotus), { file: 'kimi-lotus.json', source: 'kimi', model: 'kimi', id: 'lotus', title: 'A lotus pond', started: null, ended: null, project: 'kimi', turns: 2, roles: { user: 1, assistant: 1 }, downloaded: '2026-11-22T08:00:00.000Z' }), rowOfFile('kimi-lotus.json', lotus));
check('an agent keeps the name of its session', rowOfFile('a.json', agent('x')).parent === 'claude-code-s1', null);
check('a file with no list of turns gives no row', rowOfFile('b.json', { source: 'kimi', id: 'b' }) === null, null);

plant('kimi-lotus.json', lotus);
plant('claude-code-subagent-s1-agent-a11.json', agent('s1-agent-a11'));
plant('claude-code-subagent-s2-agent-a11.json', agent('s2-agent-a11'));
plant('claude-code-subagent-agent-a11.json', agent('agent-a11'));
fs.writeFileSync(path.join(CONV, 'half.json'), '{"source":');
let m = missingRows(CONV, []);
check('every file without a row is given one, an agent under each of its sessions and not under its name alone', same(m.rows.map(r => r.file).sort(), ['claude-code-subagent-s1-agent-a11.json', 'claude-code-subagent-s2-agent-a11.json', 'kimi-lotus.json']), m.rows.map(r => r.file));
check('a file that is no conversation is named and left', same(m.unread, ['half.json']), m.unread);
check('with every row there none is made', missingRows(CONV, [{ file: 'kimi-lotus.json' }, { file: 'claude-code-subagent-s1-agent-a11.json' }, { file: 'claude-code-subagent-s2-agent-a11.json' }, { file: 'half.json' }]).rows.length === 0, null);

// a row the last check found unlike its file
const old = { ...rowOfFile('kimi-lotus.json', lotus), turns: 1, roles: { user: 1 }, ended: 'before', copies: [{ file: 'a-copy.json' }] }, found = f => ({ wrong: { 'the row counts the turns of its file': [`${f} 1 2`], 'the row has the source and id and title and times of its file': [`${f} ended`] } });
let list = [{ file: 'first.json' }, { ...old }], did = mendRows(CONV, list, found('kimi-lotus.json'));
check('a row unlike its file has the counts and times of the file, in its place, with what the index alone knows', same(did, ['kimi-lotus.json']) && list[1].turns === 2 && list[1].ended === null && same(list[1].copies, old.copies) && list[0].file === 'first.json', list);
check('mended once it is left as it is', mendRows(CONV, list, found('kimi-lotus.json')).length === 0, list);
list = [{ ...old }]; check('a row the check did not name stays', mendRows(CONV, list, found('kimi-iris.json')).length === 0 && list[0].turns === 1, list);
list = [{ ...old, id: 'iris' }]; check('a row whose file has another id stays for a person to read', mendRows(CONV, list, found('kimi-lotus.json')).length === 0 && list[0].id === 'iris', list);
list = [{ ...old, file: 'gone.json' }]; check('a row whose file is not there stays', mendRows(CONV, list, found('gone.json')).length === 0 && list.length === 1, list);
check('with no result, or one of another form, nothing changes', [null, {}, { wrong: null }, { wrong: { 'the row counts the turns of its file': null } }].every(x => mendRows(CONV, [{ ...old }], x).length === 0), null);

// the whole reader, on a store with conversations and no index
fs.rmSync(path.join(CONV, 'half.json'));
const HERE = path.dirname(fileURLToPath(import.meta.url));
const run = () => spawnSync(process.execPath, [path.join(HERE, 'ingest.mjs'), '--only=smile'], { encoding: 'utf8', env: { ...process.env, USERPROFILE: USER, HOME: USER, SANGHA_KB_OUT: STORE, SANGHA_RECEIPTS: path.join(ROOT, 'none'), TEMP: 'D:\\Temp', TMP: 'D:\\Temp' }, maxBuffer: 64 * 1024 * 1024 });
let r = run(); const index = () => JSON.parse(fs.readFileSync(path.join(STORE, 'index.json'), 'utf8'));
check('a run that finds no index gives every conversation its row', r.status === 0 && index().total === 3 && index().bySource.kimi === 1, { status: r.status, err: r.stderr.slice(0, 300), out: r.stdout.slice(-300) });
r = run();
check('the next run makes no row again', r.status === 0 && index().total === 3 && !/rows made from their files/.test(r.stdout), r.stdout.slice(-300));

// a row left behind is made anew by the next run, from the result of the last check
{ const x = index(), i = x.conversations.findIndex(c => c.file === 'kimi-lotus.json'); x.conversations[i].turns = 1; fs.writeFileSync(path.join(STORE, 'index.json'), JSON.stringify(x)); fs.writeFileSync(path.join(STORE, 'store-checks.json'), JSON.stringify(found('kimi-lotus.json'))); }
r = run(); check('the next run makes a row anew that the last check found unlike its file', r.status === 0 && index().conversations.find(c => c.file === 'kimi-lotus.json').turns === 2 && /1 rows made anew/.test(r.stdout + r.stderr), (r.stdout + r.stderr).slice(-400));
fs.rmSync(path.join(STORE, 'store-checks.json'));

// a run that ends before its index leaves no list of read transcripts, so the next run reads them again
const POND = path.join(USER, '.claude', 'projects', 'pond'), ID = '11111111-2222-4333-8444-555555555555', EMPTY = '22222222-2222-4333-8444-555555555555', seenList = path.join(STORE, 'transcripts-seen.json');
const say = (role, at, text) => JSON.stringify({ type: role, sessionId: ID, cwd: 'D:\\Temp\\pond', timestamp: `2026-12-29T01:00:${at}.000Z`, message: role === 'user' ? { content: text } : { model: 'claude-opus-5-6', content: [{ type: 'text', text }] } }) + '\n';
fs.mkdirSync(POND, { recursive: true }); fs.writeFileSync(path.join(POND, ID + '.jsonl'), say('user', '01', 'How many lilies are open') + say('assistant', '02', 'Eleven'));
fs.writeFileSync(path.join(POND, EMPTY + '.jsonl'), JSON.stringify({ type: 'summary', summary: 'A quiet pond', leafUuid: 'x' }) + '\n');
const claude = (before = '') => { const pre = path.join(ROOT, 'before.mjs'); fs.writeFileSync(pre, before); return spawnSync(process.execPath, ['--import', 'file:///' + pre.replace(/\\/g, '/'), path.join(HERE, 'ingest.mjs'), '--only=claude'], { encoding: 'utf8', env: { ...process.env, USERPROFILE: USER, HOME: USER, SANGHA_KB_OUT: STORE, SANGHA_CLAUDE_ROOTS: path.join(USER, '.claude'), SANGHA_HARVESTS: path.join(ROOT, 'none'), TEMP: 'D:\\Temp', TMP: 'D:\\Temp' }, maxBuffer: 64 * 1024 * 1024 }); };
const pond = () => index().conversations.find(c => c.id === ID), endsEarly = `import fs from 'node:fs'; const was = fs.renameSync; fs.renameSync = (a, b) => { if (/index\\.json$/.test(String(b))) process.exit(11); return was(a, b); };`;
r = claude(); check('a session on this PC is in the store with its row, and one with nothing to keep is marked', r.status === 0 && pond()?.turns === 2 && JSON.parse(fs.readFileSync(seenList, 'utf8'))[path.join(POND, EMPTY + '.jsonl')]?.nothing === true, [pond()?.turns, (r.stdout + r.stderr).slice(-500)]);
const listBefore = fs.readFileSync(seenList, 'utf8'); fs.appendFileSync(path.join(POND, ID + '.jsonl'), say('user', '05', 'And the lotus') + say('assistant', '06', 'Four'));
r = claude(endsEarly); check('a run that ends before its index leaves the list of read transcripts as it was', r.status === 11 && pond().turns === 2 && fs.readFileSync(seenList, 'utf8') === listBefore, { status: r.status, turns: pond()?.turns });
r = claude(); check('and the next run gives the session its row whole', r.status === 0 && pond().turns === 4, { status: r.status, turns: pond()?.turns });

fs.rmSync(ROOT, { recursive: true, force: true });
console.log(`${pass} of ${pass + fail} pass`);
process.exitCode = fail ? 1 : 0;
