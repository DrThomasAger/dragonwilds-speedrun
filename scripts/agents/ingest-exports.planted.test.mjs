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
const thoughtful = conversation('thoughtful', 'A thoughtful reply', ['Which tree is oldest', 'x', 'And here', 'x']);
Object.assign(thoughtful.mapping.m1.message, { content: { content_type: 'text', parts: ['A bristlecone pine'] } }); Object.assign(thoughtful.mapping.m3.message, { content: { content_type: 'thoughts', thoughts: [{ summary: 'Stopped', content: 'the yew' }] } });
thoughtful.mapping.think = { id: 'think', parent: 'm0', children: ['recap'], message: { author: { role: 'assistant' }, create_time: T, metadata: {}, content: { content_type: 'thoughts', thoughts: [{ summary: 'Old trees', content: 'pines and yews', chunks: [], finished: true }, { summary: 'Choosing', content: '' }] } } };
thoughtful.mapping.recap = { id: 'recap', parent: 'think', children: ['m1'], message: { author: { role: 'assistant' }, create_time: T, metadata: {}, content: { content_type: 'reasoning_recap', content: 'Thought for 4s' } } };
thoughtful.mapping.m0.children = ['think']; thoughtful.mapping.m1.parent = 'recap';
const exportName = c => `${c.repeat(64)}-2026-08-24-18-48-06-1111222233334444`;
const lotus = `Downloads/Private/Archive/${exportName('a')}`;
put(`${lotus}/conversations-000.json`, JSON.stringify([conversation('meadow', 'A blessing for the meadow', [long(5533), 'A gentle reply']), conversation('brook', 'By the brook', [long(6000)]), conversation('heron', 'Heron as it was in this export', [long(7000), 'the reply of that day']), thoughtful]));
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
check('the thinking of a reply is beside it, and a reply stopped while thinking is a turn with no words', JSON.stringify((conv('thoughtful')?.turns || []).map(t => [t.role, t.text, t.thinking ?? null])) === JSON.stringify([['user', 'Which tree is oldest', null], ['assistant', 'A bristlecone pine', 'Old trees\npines and yews\n\nChoosing'], ['user', 'And here', null], ['assistant', '', 'Stopped\nthe yew']]), conv('thoughtful')?.turns);
const b = conv('brook');
check('a conversation with more turns in the store stays, its shortened turn whole', b?.turns.length === 3 && b.turns[0].text === long(6000) && b.turns[2].text === 'and carried on', b?.turns.map(t => t.text.length));
const h = conv('heron');
check('a copy from a later export stays as it is, its shortened turn whole', h?.title === 'Heron as edited later' && h.turns[0].text === long(7000) && h.turns[1].text === 'the reply as edited later' && h.account === 'sunbeam', h && { title: h.title, turns: h.turns.map(t => t.text.length), account: h.account });
check('a conversation inside a zip is in the store, whole, under its own account', conv('orchard')?.turns[1].text.length === 4500 && conv('orchard').project === 'chatgpt:orchard', conv('orchard')?.project);
check('a Codex task of the export is in the store', conv('task-willow', 'codex')?.turns.length === 2 && conv('task-willow', 'codex').project === 'codex:sunbeam', conv('task-willow', 'codex')?.project);
check('a conversation with no export here is byte for byte as it was', fs.readFileSync(file('far'), 'utf8') === farBefore, null);
check('the index has each conversation once', index().map(c => c.id).sort().join() === 'brook,far,heron,meadow,orchard,task-willow,thoughtful', index().map(c => c.id));
check('the run says what it read', lastRun().chatgpt?.conversations === 5 && lastRun().chatgpt.fuller === 2 && lastRun().chatgpt.filled === 2, lastRun().chatgpt);

const before = fs.statSync(file('meadow')).mtimeMs, r2 = run();
check('exports as they were are not read again', r2.status === 0 && lastRun().exportsUnchanged === 3 && fs.statSync(file('meadow')).mtimeMs === before, lastRun());
check('the index stays whole after such a run', index().length === 7, index().length);
put(`${lotus}/conversations-001.json`, JSON.stringify([conversation('sunrise', 'A new part of the export', ['Good morning', 'Good morning to you'])]));
const r3 = run();
check('one new part is read, and the rest again with it', r3.status === 0 && conv('sunrise')?.turns.length === 2 && index().length === 8, { n: index().length, err: String(r3.stderr).slice(0, 300) });
check('the fuller copy stays fuller at a later reading', conv('brook').turns.length === 3 && conv('brook').turns[0].text.length === 6000, conv('brook').turns.length);

// two exports of 2023 with other names, one of them a zip, and a Claude on the web export
const withTool = conversation('meadow', 'A blessing for the meadow', [long(5533), 'A gentle reply', 'thanks']);
withTool.mapping.tool = { id: 'tool', parent: 'm0', children: ['m1'], message: { author: { role: 'assistant' }, recipient: 'browser', create_time: T + 0.5, content: { content_type: 'code', text: 'search blessings' }, metadata: {} } };
withTool.mapping.m0.children = ['tool']; withTool.mapping.m1.parent = 'tool'; withTool.current_node = 'm1'; withTool.update_time = T;
put('older/sunbeam@gmail.com/2023-07-16_early/conversations.json', JSON.stringify([withTool, conversation('violet', 'A violet only here', ['Name a violet', long(5000)])]));
put('packing2/conversations.json', JSON.stringify([conversation('clover', 'A clover in a zip', ['Four leaves', 'A kind find'])]));
fs.mkdirSync(path.join(ROOT, 'older', 'orchard@gmail.com'), { recursive: true });
spawnSync(path.join(process.env.SystemRoot || 'C:\\Windows', 'System32', 'tar.exe'), ['-a', '-cf', path.join(ROOT, 'older', 'orchard@gmail.com', '2023-09-24_has_1.zip'), '-C', path.join(ROOT, 'packing2'), 'conversations.json']);
put('web/Hanjo/claude/conversations.json', JSON.stringify([{ uuid: 'dawn', name: '', created_at: '2025-10-24T02:20:06Z', updated_at: '2025-10-24T02:30:06Z', chat_messages: [
  { sender: 'human', created_at: '2025-10-24T02:20:06Z', text: '', attachments: [{ file_name: 'garden.txt', extracted_content: 'Roses by the wall' }] },
  { sender: 'human', created_at: '2025-10-24T02:20:07Z', text: 'Read the garden', attachments: [] },
  { sender: 'assistant', created_at: '2025-10-24T02:20:16Z', text: 'It has roses', content: [{ type: 'thinking', thinking: 'quietly' }, { type: 'text', text: 'It has roses' }, { type: 'tool_use', name: 'web_search', input: { query: 'roses' } }] }] }, { uuid: 'empty', chat_messages: [{ sender: 'human', text: '' }] }]));
process.env.SANGHA_OLDER_EXPORTS = path.join(ROOT, 'older'); process.env.SANGHA_CLAUDE_WEB = path.join(ROOT, 'web');
const r4 = run(), m = conv('meadow');
check('a conversation only an older export has is in the store, whole, under its account', r4.status === 0 && conv('violet')?.turns[1].text.length === 5000 && conv('violet').project === 'chatgpt:sunbeam', { p: conv('violet')?.project, err: String(r4.stderr).slice(0, 400) });
check('one inside an older zip is too', conv('clover')?.project === 'chatgpt:orchard', conv('clover')?.project);
check('a tool turn only the older copy has is where it was, a prompt past its visible end is there as an earlier wording, and the later copy\'s turns stay', m?.turns.map(t => t.name || t.role).join() === 'user,browser,assistant,edited' && m.turns[1].text === 'browser: search blessings' && m.turns[3].text === 'thanks' && lastRun().chatgpt.quiet === 2, m?.turns.map(t => [t.role, t.text.slice(0, 40)]));
put(`${lotus}/conversations-001.json`, JSON.stringify([conversation('sunrise', 'A new part of the export', ['Good morning', 'Good morning to you', 'again'])]));
run(); check('at a later reading it is there once', conv('meadow')?.turns.length === 4, conv('meadow')?.turns.length);
const web = spawnSync(process.execPath, [path.join(HERE, 'ingest.mjs'), '--only=claudeweb'], { encoding: 'utf8', env: { ...process.env, SANGHA_KB_OUT: STORE, TEMP: 'D:\\Temp', TMP: 'D:\\Temp' } }), wd = conv('dawn', 'claude-web');
check('the stored reply has its thinking beside it and its own words alone', (wd?.turns || []).filter(t => t.role === 'assistant').map(t => [t.text, t.thinking]), [['It has roses', 'quietly']]);
check('the text of an attached file is a turn with its name, and a search is one line', web.status === 0 && wd?.turns.map(t => `${t.role} ${t.text}`).join('|') === 'attachment Roses by the wall|user Read the garden|assistant It has roses|tool web_search: roses' && wd.turns[0].name === 'garden.txt', wd?.turns || String(web.stderr).slice(0, 400));
check('its title is the first words written, and a conversation with no text is left', wd?.title === 'Read the garden' && conv('empty', 'claude-web') === null, wd?.title);

// one chat in two exports. The copy with more messages is read, and of two with as many, the one changed later.
const half = (uuid, minute, name, ...messages) => ({ uuid, name, created_at: '2026-08-20T10:00:00Z', updated_at: `2026-08-20T10:0${minute}:00Z`, chat_messages: messages.map(([sender, text, more], i) => ({ sender, created_at: `2026-08-20T10:00:0${i}Z`, text, ...more })) });
const thoughtOf = (thinking, ...texts) => ({ content: [{ type: 'thinking', thinking }, ...texts.map(text => ({ type: 'text', text }))] });
put('web2/1 earlier/conversations.json', JSON.stringify([half('garden', 1, 'Snowdrops', ['human', 'Which flower opens first'], ['assistant', '', thoughtOf('Crocus or snowdrop', 'The snow')]),
  half('orchard', 8, 'Whole at first', ['human', 'Name a tree'], ['assistant', 'An apple tree']), half('brook', 1, 'A brook', ['human', ''])]));
put('web2/2 later/conversations.json', JSON.stringify([half('garden', 2, 'Snowdrops', ['human', 'Which flower opens first'], ['assistant', '', thoughtOf('Crocus or snowdrop', 'The snowdrop opens first')]),
  half('orchard', 7, 'Whole at first', ['human', 'Name a tree'], ['assistant', 'An app']), half('brook', 2, 'A brook', ['human', ''], ['human', 'Where does the brook begin'], ['assistant', 'By the old oak']),
  half('blessing', 3, '', ['human', '', { files: [{ file_name: 'pond.jpeg' }] }], ['assistant', '', thoughtOf('A pond at dawn')], ['human', 'Say a blessing for this pond'], ['assistant', 'May every being here be at ease']),
  half('thought', 3, '', ['assistant', '', thoughtOf('A lily')])]));
{ const STORE2 = path.join(ROOT, 'store2'), read = name => JSON.parse(fs.readFileSync(path.join(STORE2, name), 'utf8'));
  const webRun = () => spawnSync(process.execPath, [path.join(HERE, 'ingest.mjs'), '--only=claudeweb'], { encoding: 'utf8', env: { ...process.env, SANGHA_CLAUDE_WEB: path.join(ROOT, 'web2'), SANGHA_KB_OUT: STORE2, TEMP: 'D:\\Temp', TMP: 'D:\\Temp' } });
  const w2 = webRun(), web2Last = () => JSON.parse(fs.readFileSync(path.join(STORE2, 'runs.jsonl'), 'utf8').trim().split('\n').pop());
  const chat = id => read(`conversations/claude-web-${id}.json`), last = id => chat(id).turns.at(-1).text;
  check('a reply that was half written in the first export is whole', w2.status === 0 && last('garden') === 'The snowdrop opens first', w2.status === 0 ? last('garden') : String(w2.stderr).slice(0, 400));
  check('a chat changed later in the first export stays as it was there', last('orchard') === 'An apple tree', last('orchard'));
  const rows = read('index.json').conversations.filter(c => c.source === 'claude-web'), counted = [read('sources.json')].flat(2).flatMap(s => s.sources || s).find(s => s.source === 'claude-web');
  check('each chat is listed once and counted once, with one whose words came in the second export', rows.length === 5 && counted?.conversations === 5 && chat('brook').turns.length === 2, [rows.map(r => r.id), counted?.conversations]);
  check('an unnamed chat is titled by its first words, and one with no words has none', chat('blessing').title === 'Say a blessing for this pond' && !chat('thought').title, [chat('blessing').title, chat('thought').title]);
  // the next run leaves exports as they were alone, and one that changed, or is new, has every export read
  const at = () => fs.statSync(path.join(STORE2, 'conversations/claude-web-garden.json')).mtimeMs, listed = () => read('index.json').conversations.filter(c => c.source === 'claude-web').length;
  const source = () => [read('sources.json')].flat(2).flatMap(s => s.sources || s).find(s => s.source === 'claude-web')?.conversations, before = at();
  webRun(); check('exports of Claude on the web as they were are not read again, and their chats stay listed', web2Last().claudeWebUnchanged === 2 && at() === before && listed() === 5 && source() === 5, [web2Last(), listed(), source()]);
  put('web2/3 newest/conversations.json', JSON.stringify([half('lantern', 5, 'A lantern', ['human', 'Light the lantern'], ['assistant', 'It shines'])]));
  webRun(); check('a new export is read', web2Last().claudeWeb?.files === 3 && listed() === 6 && last('lantern') === 'It shines', [web2Last(), listed()]);
  put('web2/3 newest/conversations.json', JSON.stringify([half('lantern', 6, 'A lantern', ['human', 'Light the lantern'], ['assistant', 'It shines'], ['human', 'Set it by the pond'], ['assistant', 'The pond is gold'])]));
  webRun(); check('an export that changed is read', last('lantern') === 'The pond is gold' && listed() === 6, last('lantern'));
  put('web2/4 arriving/conversations.json', '[{"uuid":"half of a fi');
  webRun(); const first = web2Last().claudeWeb?.unread; webRun();
  check('a set with a file that could not be read is read again at the next run', first === 1 && web2Last().claudeWeb?.unread === 1 && listed() === 6, [first, web2Last(), listed()]);
  check('and the ChatGPT exports keep their own record of what was read', !('chatgpt' in read('exports-seen.json')) && 'chatgpt' in JSON.parse(fs.readFileSync(path.join(STORE, 'exports-seen.json'), 'utf8')) && 'claudeweb' in JSON.parse(fs.readFileSync(path.join(STORE, 'exports-seen.json'), 'utf8')), null); }

// a conversation whose replies have times before their prompts, with instructions, a file alone, edited prompts and tools
const node = (id, parent, role, text, at, more = {}) => ({ id, parent, children: [], message: { author: { role }, create_time: T + at, content: { content_type: 'text', parts: [text] }, metadata: {}, ...more } });
const garden = list => { const mapping = {}; for (const n of list) { mapping[n.id] = n; if (n.parent) mapping[n.parent].children.push(n.id); } return mapping; };
const picture = 'a lotus pond at dawn, '.repeat(40), listing = 'a listing of a file with the word error in it';
const river = { id: 'river', title: 'A river', create_time: T, update_time: T + 90, current_node: 'r3', mapping: garden([{ id: 'root', message: null, parent: null, children: [] },
  node('sys', 'root', 'system', '', 0, { metadata: { is_user_system_message: true, user_context_message_data: { about_user_message: 'I keep a garden', about_model_message: 'Write in full' } } }),
  node('p1', 'sys', 'user', 'Name a flower', 5), node('r1', 'p1', 'assistant', 'A lotus', 4),
  node('w1', 'r1', 'user', 'Nane anothr', 6), node('w1r', 'w1', 'assistant', 'An aster', 7), node('w2', 'w1r', 'user', 'And one more on that branch', 8), node('again', 'r1', 'user', 'Name another', 9), node('unseen', 'r1', 'user', 'hidden from view', 9, { metadata: { is_visually_hidden_from_conversation: true } }),
  node('p2', 'r1', 'user', 'Name another', 30), node('r2', 'p2', 'assistant', 'A lily', 20),
  node('file', 'r2', 'user', '', 40, { metadata: { attachments: [{ name: 'garden.txt' }, { name: 'pond.png' }] } }),
  node('call', 'file', 'assistant', picture, 41, { recipient: 'dalle.text2im' }),
  node('ran', 'call', 'tool', '', 42, { content: { content_type: 'execution_output', text: listing }, metadata: { aggregate_result: { status: 'success' } } }),
  node('fell', 'ran', 'tool', '', 43, { content: { content_type: 'execution_output', text: 'nothing was returned' }, metadata: { aggregate_result: { status: 'failed_with_in_kernel_exception' } } }),
  node('quiet', 'fell', 'tool', '', 44, { content: { content_type: 'system_error', name: 'ToolTimeout', text: 'The tool took too long' } }),
  node('older', 'quiet', 'tool', '', 45, { content: { content_type: 'execution_output', text: 'Traceback (most recent call last)' } }),
  node('r3', 'older', 'assistant', 'Here is the pond', 46), node('late', 'r3', 'user', 'typed after the visible end', 47)]) };
const greeting = { id: 'greeting', title: 'A greeting with a prompt of one space', create_time: T, update_time: T + 5, current_node: 'g2', mapping: garden([{ id: 'root', message: null, parent: null, children: [] }, node('g1', 'root', 'user', ' ', 1), node('g2', 'g1', 'assistant', 'Hello and welcome', 2)]) };
{ // the store has river as the third way of reading left it
  const was = [turn('system', '[custom instructions] ', 0), turn('assistant', 'A lotus', 4), turn('user', 'Name a flower', 5), turn('assistant', 'A lily', 20), turn('user', 'Name another', 30), { ...turn('tool', `dalle.text2im: ${picture.slice(0, 300)}`, 41), name: 'dalle.text2im' }, turn('tool_error', listing, 42), { ...turn('tool', 'browser: a search only an export of long ago has', 41.5), name: 'browser' }, turn('tool_error', 'Traceback (most recent call last)', 45), turn('assistant', 'Here is the pond', 46)];
  const I = path.join(STORE, 'index.json'), ix = JSON.parse(fs.readFileSync(I, 'utf8')); ix.conversations.push(planted('river', 'A river', was)); fs.writeFileSync(I, JSON.stringify(ix)); }
put(`${lotus}/conversations-002.json`, JSON.stringify([river, greeting]));
const r5 = run(), rv = conv('river'), said = rv?.turns.map(t => t.role + ' ' + t.text.slice(0, 60));
check('prompts and replies are in the order of the conversation, whatever their times', r5.status === 0 && rv?.turns.filter(t => t.name !== 'edited' && ['user', 'assistant'].includes(t.role)).map(t => t.text).join('|') === 'Name a flower|A lotus|Name another|A lily|[attached] garden.txt\n[attached] pond.png|Here is the pond', said);
check('custom instructions have their words, once', rv?.turns.filter(t => t.role === 'system').map(t => t.text).join('|') === '[custom instructions] I keep a garden\nWrite in full' && rv.turns[0].role === 'system', said);
check('each earlier wording is where it was, and one with the words of the visible prompt or hidden from view is left', rv?.turns.map((t, i) => t.name === 'edited' ? `${i} ${t.text}` : null).filter(Boolean).join('|') === '3 Nane anothr|4 And one more on that branch|14 typed after the visible end', rv?.turns.map((t, i) => t.name === 'edited' ? `${i} ${t.text}` : null).filter(Boolean));
check('a tool call is whole, and there once', rv?.turns.filter(t => t.name === 'dalle.text2im').map(t => t.text).join() === `dalle.text2im: ${picture}`, rv?.turns.filter(t => t.role === 'tool').map(t => t.text.length));
check('an error is what the export names one, and by its words where it names nothing', rv?.turns.filter(t => t.role === 'tool_error').map(t => t.text).join('|') === 'nothing was returned|The tool took too long|Traceback (most recent call last)', rv?.turns.filter(t => t.role === 'tool_error').map(t => t.text));
check('a tool turn only the store has stays', rv?.turns.filter(t => t.text.startsWith('browser')).length === 1, said);
check('a conversation with a reply and no words of the person is in the store', conv('greeting')?.turns.map(t => t.text).join() === 'Hello and welcome', conv('greeting')?.turns);
put(`${lotus}/conversations-003.json`, JSON.stringify([conversation('noon', 'One more part', ['Noon', 'A warm noon'])]));
const first = JSON.stringify(rv?.turns); run(); check('a second reading gives the same turns', JSON.stringify(conv('river')?.turns) === first, conv('river')?.turns.length);

fs.rmSync(ROOT, { recursive: true, force: true });
console.log(`${pass} of ${pass + fail} pass`);
process.exitCode = fail ? 1 : 0;
