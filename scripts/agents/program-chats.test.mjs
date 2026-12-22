// Planted sessions of the DeepSeek harness, Open WebUI, Gemini CLI and Smile Chat, then the ones on this PC.
//   node program-chats.test.mjs
import fs from 'node:fs';
import os from 'node:os';
import zlib from 'node:zlib';
import * as P from './program-chats.mjs';
let pass = 0, fail = 0;
const check = (name, ok, got) => { ok ? pass++ : fail++; console.log(ok ? 'PASS' : 'FAIL', name, ok ? '' : `| got ${JSON.stringify(got)}`); };
const same = (a, b) => JSON.stringify(a) === JSON.stringify(b);
const zst = s => zlib.zstdCompressSync(Buffer.from(s));

const T = Date.parse('2026-09-03T21:00:00Z');
const rows = [{ type: 'session', id: 'session-lotus', createdAt: T, cwd: 'D:\\Work\\Garden' }, { type: 'request/context', time: T, data: { model: 'a-kind-model' } },
  { type: 'user/message', time: T + 1000, data: { source: { kind: 'user' }, content: [{ type: 'text', text: 'Write a blessing' }] } },
  { type: 'user/message', time: T + 1000, data: { source: { kind: 'plugin', form: 'snapshot' }, content: [{ type: 'text', text: 'Runtime context' }] } },
  { type: 'assistant/message', time: T + 2000, data: { message: { content: [{ type: 'tool-call', name: 'write' }] } } },
  { type: 'tool/call', time: T + 2000, data: { name: 'write', arguments: '{"file":"blessing.txt"}' } },
  { type: 'assistant/message', time: T + 3000, data: { message: { content: [{ type: 'text', text: 'May all be well' }] } } }, { type: 'session/title', data: { title: 'A blessing' } }];
const text = rows.map(r => JSON.stringify(r)).join('\n') + '\n', half = text.indexOf('\n') + 1;
check('every compressed frame of a session is read', P.framesText(Buffer.concat([zst(text.slice(0, half)), zst(text.slice(half))])) === text, null);
check('the bytes that begin a frame may be inside one', P.framesText(Buffer.concat([zst('meadow'), zlib.zstdCompressSync(Buffer.concat([Buffer.from([0x28, 0xb5, 0x2f, 0xfd]), Buffer.from(' brook')]))])).startsWith('meadow'), null);
check('a file with no frame has no text', P.framesText(Buffer.from('')) === '' && P.framesText(Buffer.from('still water')) === '', null);
const c = P.dshConversation(P.rowsOf(text));
check('a session of the DeepSeek harness has the person, the harness, the tool and the reply', same(c.turns.map(t => t.role), ['user', 'system', 'tool', 'assistant']) && c.turns[0].text === 'Write a blessing' && c.turns[2].text === 'write: {"file":"blessing.txt"}', c.turns);
check('its title, model, folder and start are the session\'s own', c.title === 'A blessing' && c.model === 'a-kind-model' && c.project === 'D:\\Work\\Garden' && c.started === '2026-09-03T21:00:00.000Z' && c.id === 'session-lotus', c);
check('a line that does not read is passed over', P.rowsOf('{"type":"session"}\n{half').length === 2 && P.dshConversation(P.rowsOf('{half')).turns.length === 0, null);

const say = (id, parentId, role, content, extra = {}) => ({ id, parentId, role, content, timestamp: T / 1000, ...extra });
const web = P.webuiConversation({ id: 'chat-1', title: 'Rivers', created_at: T / 1000, updated_at: T / 1000 + 60, chat: JSON.stringify({ models: ['m'], history: { currentId: 'c', messages: { a: say('a', null, 'user', 'Name a river'), b: say('b', 'a', 'assistant', 'An earlier answer'), c: say('c', 'a', 'assistant', 'The Brue', { model: 'gentle' }) } } }) });
check('an Open WebUI chat is the messages up to the one shown', same(web.turns.map(t => t.text), ['Name a river', 'The Brue']) && web.model === 'gentle' && web.ended === '2026-09-03T21:01:00.000Z', web);
check('a chat with a list of messages alone is read from it', P.webuiConversation({ id: 'x', created_at: 1, updated_at: 1, chat: { messages: [{ role: 'user', content: 'Good morning' }] } }).turns.length === 1, null);

const g = P.geminiCliSession([{ sessionId: 's1', kind: 'main' }, { $set: { messages: [{ id: '0', timestamp: '2026-08-17T09:36:57Z', type: 'user', content: [{ text: '<session_context>\nhere' }] }] } },
  { id: '1', timestamp: '2026-08-17T09:37:00Z', type: 'user', content: [{ text: 'Transcribe the memo' }] }, { id: '2', timestamp: '2026-08-17T09:38:00Z', type: 'gemini', content: '' },
  { id: '2', timestamp: '2026-08-17T09:38:00Z', type: 'gemini', content: 'Here it is', toolCalls: [{ name: 'read_file', args: { path: 'memo.m4a' }, timestamp: '2026-08-17T09:38:01Z' }] },
  { id: '3', timestamp: '2026-08-17T09:39:00Z', type: 'user', content: [{ functionResponse: {} }] }, { id: '4', timestamp: '2026-08-17T09:40:00Z', type: 'info', content: 'A note' }, { $set: { lastUpdated: 'later' } }]);
const gt = P.geminiCliTurns(g.messages);
check('a Gemini CLI session has the messages of the header and of the lines after it', g.sessionId === 's1' && same(gt.map(t => t.role), ['system', 'user', 'assistant', 'tool', 'system']) && gt[2].text === 'Here it is' && gt[3].text === 'read_file: {"path":"memo.m4a"}', gt);
check('a later $set with every message takes the place of the earlier ones', P.geminiCliSession([{ $set: { messages: [{ id: '1', type: 'user', content: 'a' }] } }, { $set: { messages: [{ id: '1', type: 'user', content: 'a' }, { id: '2', type: 'gemini', content: 'b' }] } }]).messages.length === 2, null);

const im = P.receiptTurns('<|im_start|>system\nBe kind<|im_end|>\n<|im_start|>user\nHello<|im_end|>\n<|im_start|>assistant\n<think>\n</think>\nHello to you');
check('a receipt of the first template has its three turns', same(im.map(t => t.role + ' ' + t.text), ['system Be kind', 'user Hello', 'assistant Hello to you']), im);
const tu = P.receiptTurns('<|turn>user\nReply with a flower<turn|>\n<|turn>model\n<|channel>thought\n<channel|>A lotus');
check('a receipt of the second template has its two turns, the reply without its channel marks', same(tu, [{ role: 'user', text: 'Reply with a flower' }, { role: 'assistant', text: 'A lotus' }]), tu);
check('a receipt with no turn markers has none', P.receiptTurns('only words').length === 0, null);
check('a name written at 09.23 in British summer time is 08.23 of UTC', P.clockTime('2026-07-24T09:23:54', Date.parse('2026-07-24T08:23:55Z')) === '2026-07-24T08:23:54.000Z', P.clockTime('2026-07-24T09:23:54', Date.parse('2026-07-24T08:23:55Z')));
check('a name in winter is the same in UTC', P.clockTime('2026-12-01T09:23:54', Date.parse('2026-12-01T09:23:54Z')) === '2026-12-01T09:23:54.000Z', null);
check('a file copied later is read by this PC\'s own time zone', P.clockTime('2026-07-24T09:23:54', Date.parse('2026-11-11T11:11:11Z')) === new Date('2026-07-24T09:23:54').toISOString(), null);

const files = P.dshFiles(os.homedir() + '/.dsh/sessions'), real = files.map(f => P.dshConversation(P.rowsOf(P.framesText(fs.readFileSync(f)))));
check('each DeepSeek harness session of this PC has one turn of the person', real.every(x => x.id && x.turns.filter(t => t.role === 'user').length >= 1), real.map(x => x.turns.length));
console.log('on this PC', real.length, 'sessions,', real.filter(x => x.turns.some(t => t.role === 'assistant')).length, 'with a reply in words');
console.log(`${pass} of ${pass + fail} pass`);
process.exitCode = fail ? 1 : 0;
