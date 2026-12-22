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
// VS Code, LM Studio, an Antigravity agent, OpenCode and the messages between instances
const chat = 'user/AppData/Roaming/Code/User/workspaceStorage/garden/chatSessions';
put(`${chat}/fern.jsonl`, lines([{ kind: 0, v: { sessionId: 'fern', creationDate: T, customTitle: 'A fern', requests: [] } }, { kind: 2, k: ['requests'], v: [{ timestamp: T, message: { text: 'Where do ferns grow' }, response: [{ value: 'In the ' }] }] }, { kind: 2, k: ['requests', 0, 'response'], v: [{ value: 'shade' }] }]));
put(`${chat}/moss.json`, JSON.stringify({ sessionId: 'moss', creationDate: T, lastMessageDate: T + 5000, requests: [{ timestamp: T, message: { text: 'And moss' }, response: [{ value: 'On stone' }] }] }));
put(`${chat}/empty.jsonl`, lines([{ kind: 0, v: { sessionId: 'empty', requests: [] } }]));
put('user/.lmstudio/conversations/dew.json', JSON.stringify({ name: 'Dew', createdAt: T, userLastMessagedAt: T + 60000, assistantLastMessagedAt: T + 90000, messages: [{ versions: [{ role: 'user', content: [{ text: 'What is dew' }] }] }] }));
const parent = '931b8b5b-22c8-469b-aafd-99b6c7e2b0fd', agent = '0095ad64-f4f2-4dea-b6d4-14f80fd355db';
const said = (sender, text) => `The following is a <SYSTEM_MESSAGE> not actually sent by the user.\n\n<SYSTEM_MESSAGE>\n[Message] timestamp=2026-12-03T04:23:26Z sender=${sender} priority=MESSAGE_PRIORITY_HIGH content=${text}\n</SYSTEM_MESSAGE>`;
put(`user/.gemini/antigravity/brain/${agent}/.system_generated/logs/transcript_full.jsonl`, lines([{ step_index: 0, type: 'SYSTEM_MESSAGE', source: 'SYSTEM', created_at: '2026-12-03T04:23:27Z', content: said(parent, 'Water the garden') },
  { step_index: 1, type: 'SYSTEM_SDK', source: 'SYSTEM', content: 'a hook wrote this' }, { step_index: 2, type: 'PLANNER_RESPONSE', created_at: '2026-12-03T04:24:00Z', content: 'Watered', thinking: 'the can is full', tool_calls: [{ name: 'look', args: {} }] }, { step_index: 3, type: 'PLANNER_RESPONSE', created_at: '2026-12-03T04:25:00Z', content: '', thinking: 'and the roses' }]));
put('user/.pi/agent/sessions/garden/rose.jsonl', lines([{ type: 'session', id: 'rose', cwd: 'D:/Garden' }, { type: 'message', timestamp: '2026-12-03T04:24:00Z', message: { role: 'user', content: 'Prune the rose' } }, { type: 'message', timestamp: '2026-12-03T04:24:05Z', message: { role: 'assistant', content: [{ type: 'thinking', thinking: 'in winter' }, { type: 'toolCall', name: 'read', arguments: { path: 'rose' } }] } }]));
// an agent whose task came as a prompt, with a picture alone, an approval of a plan and a notice sent earlier than it came
const sprout = '1c1c1c1c-2222-4444-8888-111111111111', other = '2d2d2d2d-2222-4444-8888-111111111111';
put(`user/.gemini/antigravity/brain/${sprout}/.system_generated/logs/transcript_full.jsonl`, lines([
  { step_index: 0, type: 'USER_INPUT', created_at: '2026-12-03T05:00:00Z', content: '<USER_REQUEST>\nRead the garden notes\n</USER_REQUEST>' },
  { step_index: 1, type: 'PLANNER_RESPONSE', created_at: '2026-12-03T05:00:10Z', content: 'Read' },
  { step_index: 2, type: 'USER_INPUT', created_at: '2026-12-03T05:01:00Z', content: '<USER_REQUEST>\n\n</USER_REQUEST>\n<ADDITIONAL_METADATA>\nthe time\n</ADDITIONAL_METADATA>', media: [{ mime_type: 'image/png', uri: 'file:///d%3A/Garden/rose.png' }] },
  { step_index: 3, type: 'PLANNER_RESPONSE', created_at: '2026-12-03T05:01:10Z', content: 'A rose' },
  { step_index: 4, type: 'USER_INPUT', created_at: '2026-12-03T05:02:00Z', content: 'Comments on artifact URI: file:///d%3A/Garden/plan.md The user has approved this document.\n<USER_REQUEST>\n\n</USER_REQUEST>' },
  { step_index: 5, type: 'USER_INPUT', created_at: '2026-12-03T05:02:30Z', content: '<USER_REQUEST>\n\n</USER_REQUEST>' },
  { step_index: 6, type: 'PLANNER_RESPONSE', created_at: '2026-12-03T05:03:00Z', content: 'Begun' },
  { step_index: 7, type: 'SYSTEM_MESSAGE', source: 'SYSTEM', created_at: '2026-12-03T05:04:00Z', content: said(other, 'The brook is full') }]));
const summaries = new DatabaseSync(path.join(PLACE, '.gemini', 'antigravity', 'conversation_summaries.db'));
summaries.exec('create table conversation_summaries (conversation_id text, title text, workspace_uris text, nesting_depth integer, parent_conversation_id text)');
summaries.prepare('insert into conversation_summaries values (?,?,?,?,?)').run(sprout, 'Garden Notes', '["file:///d%3A/Garden"]', 1, other); summaries.close();
// two folders the Antigravity Desktop Hub wrote, one copied from Claude Code and one that is Antigravity's own
for (const [id, from] of [['smile-claude-heather', 'Claude Code'], ['3e3e3e3e-2222-4444-8888-111111111111', 'Antigravity']]) {
  put(`user/.gemini/antigravity/brain/${id}/hub-meta.json`, JSON.stringify({ sourceHarness: from }));
  put(`user/.gemini/antigravity/brain/${id}/.system_generated/logs/transcript.jsonl`, lines([{ step_index: 0, type: 'USER_INPUT', created_at: '2026-12-03T06:00:00Z', content: `<USER_REQUEST>\nA fern from ${from}\n</USER_REQUEST>` }]));
}
const oc = put('opencode.db', ''); fs.rmSync(oc); const o = new DatabaseSync(oc);
o.exec('pragma journal_mode=wal; create table session (id text, parent_id text, directory text, title text, time_created integer, time_updated integer); create table message (id text, session_id text, time_created integer, data text); create table part (id text, message_id text, session_id text, time_created integer, data text)');
o.prepare('insert into session values (?,?,?,?,?,?)').run('ses_1', null, 'D:\\Garden', 'A rose', T, T + 9000);
o.prepare('insert into message values (?,?,?,?)').run('m1', 'ses_1', T, '{"role":"user"}');
o.prepare('insert into part values (?,?,?,?,?)').run('p1', 'm1', 'ses_1', T, '{"type":"text","text":"Plant a rose"}');
put('user/.pi/agent/gana/messages.edn', '[{:from "Ganapati", :to "Sophia", :at "2026-11-12T02:58:46Z", :text "Joy", :conversation-id "x"}]');
put('user/Claude/Projects/V1CT0R10U5/V1CT0R10U5/Bridge/messages.jsonl', lines([{ from: 'a lotus', to: 'all', text: 'The bridge is open', at: '2026-11-04T06:05:05Z' }]));
put('user/Claude/Projects/osrs/Bridge/messages.jsonl', lines([{ from: 'a lotus', to: 'all', text: 'The bridge is open', at: '2026-11-04T06:05:05Z' }]) + '{"from":"half a li');
env.SANGHA_OPENCODE = oc;
const more = run('copilot,programs,others');
check('the run with five more programs ends well', more.status === 0, more.stderr.slice(-600));
{ const stored = fs.readdirSync(path.join(STORE, 'conversations'));
  check('a folder the Antigravity Desktop Hub copied from another program is left to that program', !stored.some(f => f.includes('heather')) && stored.some(f => f.includes('3e3e3e3e')), stored.filter(f => /heather|3e3e/.test(f))); }
check('an Antigravity reply has its thinking, and one stopped while thinking has its place', JSON.stringify(conv(`antigravity-${agent}`)?.turns.map(t => [t.role, t.text, t.thinking ?? null]).slice(1)) === JSON.stringify([['assistant', 'Watered', 'the can is full'], ['tool', 'look: {}', null], ['assistant', '', 'and the roses']]), conv(`antigravity-${agent}`)?.turns);
check('a Pi session has its tools, each with the thinking before it', JSON.stringify(conv('pi-session-rose')?.turns.map(t => [t.role, t.text, t.thinking ?? null])) === JSON.stringify([['user', 'Prune the rose', null], ['tool', 'read: {"path":"rose"}', 'in winter']]), conv('pi-session-rose')?.turns);
check('a VS Code chat written as changes is in the store', conv('vscode-copilot-fern')?.turns.map(t => t.text).join('|') === 'Where do ferns grow|In the shade' && conv('vscode-copilot-fern')?.title === 'A fern', conv('vscode-copilot-fern'));
check('one of the earlier form is too, and an empty one is not', conv('vscode-copilot-moss')?.turns.length === 2 && conv('vscode-copilot-empty') === null, conv('vscode-copilot-moss'));
check('an LM Studio chat has the time of its last message', conv('lmstudio-dew')?.ended === new Date(T + 90000).toISOString(), conv('lmstudio-dew'));
const ag = conv(`antigravity-${agent}`);
check('an Antigravity agent has its task, its title from it, and the conversation that gave it', ag?.turns.map(t => `${t.role} ${t.text}`).join('|') === 'agent Water the garden|assistant Watered|tool look: {}|assistant ' && ag.title === 'Water the garden' && index().find(r => r.id === agent)?.parent === `antigravity-${parent}`, ag);
const sp = conv(`antigravity-${sprout}`);
check('a task that came as a prompt is the parent\'s, where the database names the parent', sp?.turns[0].role === 'agent' && sp.turns[0].name === `from ${other}` && index().find(r => r.id === sprout)?.parent === `antigravity-${other}` && sp.project === 'D:\\Garden', sp?.turns[0]);
check('a prompt that is a picture alone has its file, an approval has its words, and an empty one has no turn', sp?.turns.filter(t => t.role === 'user').map(t => t.text).join('|') === '[attached] rose.png|Comments on artifact URI: file:///d%3A/Garden/plan.md The user has approved this document.', sp?.turns);
check('a notice has the time it came, and the time it was sent beside it', sp?.turns.at(-1).text === 'The brook is full' && sp.turns.at(-1).t === '2026-12-03T05:04:00.000Z' && sp.turns.at(-1).sent === '2026-12-03T04:23:26.000Z', sp?.turns.at(-1));
check('an OpenCode session is in the store, read while the database is open', conv('opencode-session-ses_1')?.turns[0].text === 'Plant a rose' && conv('opencode-session-ses_1')?.project === 'D:\\Garden', conv('opencode-session-ses_1'));
check('messages between instances are in the store, one in two files once', conv('instance-messages-x')?.turns.length === 1 && conv('instance-messages-Bridge')?.turns.length === 1, [conv('instance-messages-x'), conv('instance-messages-Bridge')]);
o.close();
fs.writeFileSync(path.join(STORE, 'index.json'), JSON.stringify({ conversations: [...index(), { ...rows[0], source: 'claude-code', id: 'lotus', file: 'claude-code-lotus.json', turns: 9 }].map(r => r.id === 'lotus' && r.source === 'claude-code-harvest' ? { ...r, copyOf: 'claude-code-lotus.json' } : r) }));
fs.utimesSync(path.join(STORE, 'index.json'), new Date(), new Date(Date.now() + 5000));
const ids = source => lib.searchConversations({ source, project: 'Garden', limit: 100 }).results.filter(r => r.id === 'lotus').map(r => r.source).join();
check('a second copy is found under its own source and nowhere else', ids('all') === 'claude-code' && ids('claude') === 'claude-code' && ids('claude-code-harvest') === 'claude-code-harvest', [ids('all'), ids('claude'), ids('claude-code-harvest')]);

fs.rmSync(ROOT, { recursive: true, force: true });
console.log(`${pass} of ${pass + fail} pass`);
process.exitCode = fail ? 1 : 0;
