// (: SMILE (PROMPT SYSTEM) SYNTAX :)
// The harvest, receipt, Gemini CLI, DeepSeek harness and Open WebUI steps of the store's reader, run whole on planted
// folders and a planted store under D:\Temp, so the real store stays as it is.
//   node scripts/agents/ingest-programs.planted.test.mjs
import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import zlib from 'node:zlib';
import { DatabaseSync } from 'node:sqlite';
import { spawnSync } from 'node:child_process';
import { fileURLToPath, pathToFileURL } from 'node:url';

let pass = 0, fail = 0;
const check = (name, ok, got) => { if (ok) { pass++; console.log('PASS', name); } else { fail++; console.log('FAIL', name, '| got', JSON.stringify(got)); } };
const HERE = path.dirname(fileURLToPath(import.meta.url));
const ROOT = fs.mkdtempSync(path.join(fs.existsSync('D:\\Temp') ? 'D:\\Temp' : os.tmpdir(), 'programs-planted-'));
const STORE = path.join(ROOT, 'store'), PLACE = path.join(ROOT, 'user');
const put = (rel, text) => { const f = path.join(ROOT, rel); fs.mkdirSync(path.dirname(f), { recursive: true }); fs.writeFileSync(f, text); return f; };
const lines = rows => rows.map(r => JSON.stringify(r)).join('\n') + '\n';

// a session harvested twice, the folder read first with more turns, and one with the folder read last having more
const say = n => Array.from({ length: n }, (_, i) => ({ number: i + 1, timestamp: `2026-11-11T11:1${i}:00Z`, words: `blessing ${i + 1}` }));
for (const [folder, id, n] of [['a lotus', 'lotus', 3], ['b lotus again', 'lotus', 2], ['c river', 'river', 1], ['d river again', 'river', 4], ['e alone', 'alone', 2]]) {
  put(`harvests/${folder}/source.json`, JSON.stringify({ session_id: id, project: 'Garden', label: folder }));
  put(`harvests/${folder}/statements.jsonl`, lines(say(n)));
}
const receipt = put('receipts/2026-07-24 09-23-54 full receipt.txt', '<|turn>user\nName a flower<turn|>\n<|turn>model\n<|channel>thought\n<channel|>A lotus');
fs.utimesSync(receipt, new Date('2026-07-24T08:23:55Z'), new Date('2026-07-24T08:23:55Z'));
const winterFile = put('receipts/2026-12-01 09-23-54 full receipt.txt', '<|im_start|>user\nGood morning<|im_end|>\n<|im_start|>assistant\nGood morning to you<|im_end|>');
fs.utimesSync(winterFile, new Date('2026-12-01T09:23:55Z'), new Date('2026-12-01T09:23:55Z'));
const g = 'user/.gemini/tmp/garden/chats';
put(`${g}/session-2026-08-17T09-36-meadow.jsonl`, lines([{ sessionId: 'meadow', kind: 'main' }, { $set: { messages: [{ id: '0', timestamp: '2026-08-17T09:36:57Z', type: 'user', content: '<session_context> here' }] } },
  { id: '1', timestamp: '2026-08-17T09:37:00Z', type: 'user', content: [{ text: 'Name a meadow' }] }, { id: '2', timestamp: '2026-08-17T09:38:00Z', type: 'gemini', content: 'The one by the brook', model: 'gemini-kind' }]));
put(`${g}/meadow/brook.jsonl`, lines([{ sessionId: 'brook', kind: 'subagent' }, { id: '1', timestamp: '2026-08-17T09:38:00Z', type: 'user', content: 'Look for the brook' }]));
put(`${g}/session-older.json`, JSON.stringify({ sessionId: 'older', messages: [{ id: '1', timestamp: '2026-03-03T03:03:03Z', type: 'user', content: 'An older session' }, { id: '2', timestamp: '2026-03-03T03:04:03Z', type: 'gemini', content: 'Read as before' }] }));
const zst = rows => zlib.zstdCompressSync(Buffer.from(lines(rows))), T = Date.parse('2026-09-03T21:00:00Z');
put('dsh/folder/session-willow/session.jsonl.zstd', Buffer.concat([zst([{ type: 'session', id: 'session-willow', createdAt: T, cwd: 'D:\\Garden' }]),
  zst([{ type: 'user/message', time: T, data: { source: { kind: 'user' }, content: [{ type: 'text', text: 'Plant a willow' }] } }, { type: 'assistant/message', time: T + 5000, data: { message: { content: [{ type: 'text', text: 'Planted' }] } } }])]));
const db = path.join(ROOT, 'webui.db'), d = new DatabaseSync(db);
d.exec('pragma journal_mode=wal; create table chat (id text, title text, created_at integer, updated_at integer, chat text)');
d.prepare('insert into chat values (?,?,?,?,?)').run('orchard', 'An orchard', T / 1000, T / 1000 + 60, JSON.stringify({ history: { currentId: 'b', messages: { a: { id: 'a', role: 'user', content: 'Which apples are sweet' }, b: { id: 'b', parentId: 'a', role: 'assistant', content: 'The red ones', model: 'local-kind' } } } }));

fs.mkdirSync(path.join(STORE, 'conversations'), { recursive: true });
fs.writeFileSync(path.join(STORE, 'index.json'), JSON.stringify({ conversations: [] }));
const env = { ...process.env, USERPROFILE: PLACE, SANGHA_KB_OUT: STORE, SANGHA_HARVESTS: path.join(ROOT, 'harvests'), SANGHA_RECEIPTS: path.join(ROOT, 'receipts'), SANGHA_DSH: path.join(ROOT, 'dsh'), SANGHA_WEBUI: db, TEMP: 'D:\\Temp', TMP: 'D:\\Temp' };
const run = only => spawnSync(process.execPath, [path.join(HERE, 'ingest.mjs'), `--only=${only}`], { encoding: 'utf8', env, maxBuffer: 1e8 });
const index = () => JSON.parse(fs.readFileSync(path.join(STORE, 'index.json'), 'utf8')).conversations;
const conv = f => { try { return JSON.parse(fs.readFileSync(path.join(STORE, 'conversations', `${f}.json`), 'utf8')); } catch { return null; } };
const out = run('harvests,smile,programs,others');
check('the run ends well', out.status === 0, out.stderr.slice(-600));
const rows = index(), of = s => rows.filter(r => r.source === s);
check('a session harvested twice has one index entry', of('claude-code-harvest').length === 3 && new Set(rows.map(r => r.file)).size === rows.length, of('claude-code-harvest').map(r => r.id));
check('it is the folder with more turns, read first or last', conv('claude-code-harvest-lotus')?.turns.length === 3 && conv('claude-code-harvest-river')?.turns.length === 4, [conv('claude-code-harvest-lotus')?.turns.length, conv('claude-code-harvest-river')?.turns.length]);
check('the index has the turns of the one that was written', of('claude-code-harvest').map(r => r.turns).sort().join() === '2,3,4', of('claude-code-harvest').map(r => r.turns));
const summer = of('smile-chat').find(r => r.id.startsWith('2026-07')), winter = of('smile-chat').find(r => r.id.startsWith('2026-12'));
check('a summer receipt is at 08.23 of UTC and a winter one at 09.23', summer?.started === '2026-07-24T08:23:54.000Z' && winter?.started === '2026-12-01T09:23:54.000Z', [summer?.started, winter?.started]);
check('the receipt of the second template is in the store', conv(`smile-chat-${summer?.id}`)?.turns.map(t => t.text).join('|') === 'Name a flower|A lotus' || rows.some(r => r.id === summer?.id && r.turns === 2), summer);
check('a Gemini CLI session has every message', conv('gemini-cli-meadow')?.turns.length === 3 && conv('gemini-cli-meadow')?.turns[2].text === 'The one by the brook' && conv('gemini-cli-meadow')?.project === 'garden', conv('gemini-cli-meadow'));
check('its agent is in the store and says which session started it', conv('gemini-cli-brook')?.turns.length === 1 && conv('gemini-cli-brook')?.agentOf === 'meadow', conv('gemini-cli-brook'));
check('an older Gemini CLI session reads as before', conv('gemini-cli-older')?.turns.map(t => t.role).join() === 'user,assistant', conv('gemini-cli-older'));
check('the DeepSeek harness session is in the store', conv('deepseek-harness-session-willow')?.turns.map(t => t.text).join('|') === 'Plant a willow|Planted' && of('deepseek-harness').length === 1, of('deepseek-harness'));
check('the Open WebUI chat is in the store, read while the database is open', conv('open-webui-orchard')?.turns.length === 2 && of('open-webui')[0]?.title === 'An orchard', of('open-webui'));
d.close();
const again = run('harvests,smile,programs,others');
check('a second run has the same entries', again.status === 0 && index().length === rows.length, [rows.length, index().length]);

process.env.SANGHA_KB_OUT = STORE; process.env.SANGHA_AGENTS_DIR = STORE;
fs.writeFileSync(path.join(STORE, 'index.json'), JSON.stringify({ conversations: [...rows, { ...rows[0], source: 'claude-code', id: 'main', file: 'claude-code-main.json' }] }));
fs.writeFileSync(path.join(STORE, 'conversations', 'claude-code-main.json'), JSON.stringify({ source: 'claude-code', id: 'main', turns: [{ role: 'user', text: 'blessing' }] }));
const lib = await import(pathToFileURL(path.join(HERE, 'search-lib.mjs')));
const found = source => lib.searchConversations({ source, limit: 100 }).results.map(r => r.source);
check('the search reads the planted store', lib.resolveKbDir() === STORE, lib.resolveKbDir());
{
  check('a source chosen by its name is that source alone', found('claude-code').join() === 'claude-code', found('claude-code'));
  check('part of a name finds each source that has it', new Set(found('harness')).size === 1 && found('claude').length === 4, [found('harness'), found('claude')]);
}
fs.rmSync(ROOT, { recursive: true, force: true });
console.log(`${pass} of ${pass + fail} pass`);
process.exitCode = fail ? 1 : 0;
