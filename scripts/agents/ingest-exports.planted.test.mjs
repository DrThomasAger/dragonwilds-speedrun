// (: SMILE (PROMPT SYSTEM) SYNTAX :)
// The ChatGPT part of the store's reader run whole on planted exports and a planted store under D:\Temp, so the real
// store stays as it is. Run with node scripts/agents/ingest-exports.planted.test.mjs.
import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import { spawnSync } from 'node:child_process';
import { fileURLToPath } from 'node:url';

let pass = 0, fail = 0;
const check = (name, ok, got) => { if (ok) { pass++; console.log('PASS', name); } else { fail++; console.log('FAIL', name, '| got', JSON.stringify(got)); } };
const HERE = path.dirname(fileURLToPath(import.meta.url));
const ROOT = fs.mkdtempSync(path.join(fs.existsSync('D:\\Temp') ? 'D:\\Temp' : os.tmpdir(), 'exports-planted-'));
const STORE = path.join(ROOT, 'store'), PLACES = path.join(ROOT, 'Downloads');
const put = (rel, text) => { const f = path.join(ROOT, rel); fs.mkdirSync(path.dirname(f), { recursive: true }); fs.writeFileSync(f, text); return f; };
const long = n => 'May every being be at ease. '.repeat(Math.ceil(n / 28)).slice(0, n);
const cut = s => s.slice(0, 4000) + `\u2026[+${s.length - 4000} chars]`;
const T = Date.parse('2026-08-20T10:00:00Z') / 1000;
// one conversation as OpenAI exports it, its messages one after another
const conversation = (id, title, texts) => {
  const mapping = { root: { id: 'root', message: null, parent: null, children: ['m0'] } };
  texts.forEach((x, i) => { mapping[`m${i}`] = { id: `m${i}`, parent: i ? `m${i - 1}` : 'root', children: i < texts.length - 1 ? [`m${i + 1}`] : [],
    message: { author: { role: i % 2 ? 'assistant' : 'user' }, create_time: T + i, content: { content_type: 'text', parts: [x] }, metadata: i % 2 ? { model_slug: 'gpt-5' } : {} } }; });
  return { id, title, create_time: T, update_time: T + texts.length, current_node: `m${texts.length - 1}`, mapping };
};
const exportName = c => `${c.repeat(64)}-2026-08-24-18-48-06-1111222233334444`;
const lotus = `Downloads/Private/Archive/${exportName('a')}`;
put(`${lotus}/conversations-000.json`, JSON.stringify([conversation('meadow', 'A blessing for the meadow', [long(5533), 'A gentle reply']), conversation('brook', 'By the brook', [long(6000)]), conversation('heron', 'Heron as it was in this export', [long(7000), 'the reply of that day'])]));
put(`${lotus}/codex.json`, JSON.stringify([{ id: 'task-willow', title: 'Plant a willow', turns: [{ input_items: [{ text: 'Plant it' }], output_items: [{ text: 'Planted' }] }] }]));
put(`${lotus}/user.json`, '{"email":"sunbeam@example.org"}');
put('packing/conversations.json', JSON.stringify([conversation('orchard', 'An orchard in a zip', ['Which apples are sweet', long(4500)])]));
put('packing/user.json', '{"email":"orchard@example.org"}');
const tar = spawnSync(path.join(process.env.SystemRoot || 'C:\\Windows', 'System32', 'tar.exe'), ['-a', '-cf', path.join(PLACES, `${exportName('b')}.zip`), '-C', path.join(ROOT, 'packing'), 'conversations.json', 'user.json'], { encoding: 'utf8' });

fs.mkdirSync(path.join(STORE, 'conversations'), { recursive: true });
const file = (id, source = 'chatgpt') => path.join(STORE, 'conversations', `${source}-${id}.json`);
const planted = (id, title, turns, project = 'chatgpt:sunbeam', ended = null) => { fs.writeFileSync(file(id), JSON.stringify({ source: 'chatgpt', id, title, ended, project, account: 'sunbeam', turns })); return { file: `chatgpt-${id}.json`, source: 'chatgpt', id, title, project, turns: turns.length, started: '2026-08-20T10:00:00.000Z' }; };
const turn = (role, text, i) => ({ role, t: new Date((T + i) * 1000).toISOString(), text });
const rows = [
  planted('meadow', 'A blessing for the meadow', [turn('user', cut(long(5533)), 0), turn('assistant', 'A gentle reply', 1)]),
  planted('brook', 'By the brook', [turn('user', cut(long(6000)), 0), turn('assistant', 'read from an earlier export', 1), turn('user', 'and carried on', 2)]),
  planted('heron', 'Heron as edited later', [turn('user', cut(long(7000)), 0), turn('assistant', 'the reply as edited later', 1)], 'chatgpt:sunbeam', new Date((T + 9999) * 1000).toISOString()),
  planted('far', 'An account with no export here', [turn('user', cut(long(9000)), 0)], 'chatgpt:faraway')];
fs.writeFileSync(path.join(STORE, 'index.json'), JSON.stringify({ conversations: rows }));
const farBefore = fs.readFileSync(file('far'), 'utf8');

const run = () => spawnSync(process.execPath, [path.join(HERE, 'ingest.mjs'), '--only=chatgpt'], { encoding: 'utf8', env: { ...process.env, SANGHA_KB_OUT: STORE, SANGHA_EXPORT_PLACES: PLACES, TEMP: 'D:\\Temp', TMP: 'D:\\Temp' }, maxBuffer: 64 * 1024 * 1024 });
const conv = (id, source) => { try { return JSON.parse(fs.readFileSync(file(id, source), 'utf8')); } catch { return null; } };
const index = () => JSON.parse(fs.readFileSync(path.join(STORE, 'index.json'), 'utf8')).conversations;
const lastRun = () => JSON.parse(fs.readFileSync(path.join(STORE, 'runs.jsonl'), 'utf8').trim().split('\n').pop());

const r1 = run();
check('the reader ends well, with the zip planted beside the folder', tar.status === 0 && r1.status === 0, { tar: tar.stderr, err: String(r1.stderr).slice(0, 600) });
check('a turn the store had in part is whole again, 5,533 characters', conv('meadow')?.turns[0].text === long(5533), conv('meadow')?.turns[0].text.length);
check('its reply is as the export has it', conv('meadow')?.turns[1].text === 'A gentle reply', null);
const b = conv('brook');
check('a conversation with more turns in the store stays, its shortened turn whole', b?.turns.length === 3 && b.turns[0].text === long(6000) && b.turns[2].text === 'and carried on', b?.turns.map(t => t.text.length));
const h = conv('heron');
check('a copy from a later export stays as it is, its shortened turn whole', h?.title === 'Heron as edited later' && h.turns[0].text === long(7000) && h.turns[1].text === 'the reply as edited later' && h.account === 'sunbeam', h && { title: h.title, turns: h.turns.map(t => t.text.length), account: h.account });
check('a conversation inside a zip is in the store, whole, under its own account', conv('orchard')?.turns[1].text.length === 4500 && conv('orchard').project === 'chatgpt:orchard', conv('orchard')?.project);
check('a Codex task of the export is in the store', conv('task-willow', 'codex')?.turns.length === 2 && conv('task-willow', 'codex').project === 'codex:sunbeam', conv('task-willow', 'codex')?.project);
check('a conversation with no export here is byte for byte as it was', fs.readFileSync(file('far'), 'utf8') === farBefore, null);
check('the index has each conversation once', index().map(c => c.id).sort().join() === 'brook,far,heron,meadow,orchard,task-willow', index().map(c => c.id));
check('the run says what it read', lastRun().chatgpt?.conversations === 4 && lastRun().chatgpt.fuller === 2 && lastRun().chatgpt.filled === 2, lastRun().chatgpt);

const before = fs.statSync(file('meadow')).mtimeMs, r2 = run();
check('exports as they were are not read again', r2.status === 0 && lastRun().exportsUnchanged === 3 && fs.statSync(file('meadow')).mtimeMs === before, lastRun());
check('the index stays whole after such a run', index().length === 6, index().length);
put(`${lotus}/conversations-001.json`, JSON.stringify([conversation('sunrise', 'A new part of the export', ['Good morning', 'Good morning to you'])]));
const r3 = run();
check('one new part is read, and the rest again with it', r3.status === 0 && conv('sunrise')?.turns.length === 2 && index().length === 7, { n: index().length, err: String(r3.stderr).slice(0, 300) });
check('the fuller copy stays fuller at a later reading', conv('brook').turns.length === 3 && conv('brook').turns[0].text.length === 6000, conv('brook').turns.length);

fs.rmSync(ROOT, { recursive: true, force: true });
console.log(`${pass} of ${pass + fail} pass`);
process.exitCode = fail ? 1 : 0;
