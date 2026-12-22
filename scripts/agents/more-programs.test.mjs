// (: SMILE (PROMPT SYSTEM) SYNTAX :)
// Cases for more-programs.mjs, run with node scripts/agents/more-programs.test.mjs.
import { antigravityMessage, antigravityTurns, claudeWebTurns, vscodeSession, vscodeTurns, opencodeConversations, readEdn, messageRows, messageConversations } from './more-programs.mjs';
let pass = 0, fail = 0;
const check = (name, got, want) => { const ok = JSON.stringify(got) === JSON.stringify(want); ok ? pass++ : fail++; console.log(ok ? 'PASS' : 'FAIL', name, ok ? '' : `| got ${JSON.stringify(got)} want ${JSON.stringify(want)}`); };
const P = '931b8b5b-22c8-469b-aafd-99b6c7e2b0fd', Q = '11111111-2222-4333-8444-555555555555', OWN = '0095ad64-f4f2-4dea-b6d4-14f80fd355db';
const wrap = (sender, text, p = ' priority=MESSAGE_PRIORITY_HIGH') => `The following is a <SYSTEM_MESSAGE> not actually sent by the user. It is provided by the system as important information to pay attention to.\n\n<SYSTEM_MESSAGE>\n[Message] timestamp=2026-12-03T04:23:26Z sender=${sender}${p} content=${text}\n</SYSTEM_MESSAGE>`;

check('a task from another conversation is read with its sender and time', antigravityMessage(wrap(P, 'Water the garden\nand rest')), { t: '2026-12-03T04:23:26.000Z', sender: P, text: 'Water the garden\nand rest' });
check('one without a priority is read', antigravityMessage(wrap(P, 'Bloom', ''))?.text, 'Bloom');
check('words of the task that look like a mark stay', antigravityMessage(wrap(P, 'write content=joy here'))?.text, 'write content=joy here');
check('another notice is no message', antigravityMessage('<SYSTEM_MESSAGE>\nThe sun is up\n</SYSTEM_MESSAGE>'), null);
check('no text gives none', [antigravityMessage(null), antigravityMessage(wrap(P, ''))], [null, null]);
{ const a = antigravityTurns(), first = a.message(wrap(P, 'Water the garden'), OWN); a.reply();
  check('the one who writes before the first reply gives the task', [first.role, first.name, a.giver()], ['agent', `from ${P}`, P]);
  check('its later messages are prompts too, and another conversation\'s are notices', [a.message(wrap(P, 'Thank you'), OWN).role, a.message(wrap(Q, 'The lotus is open'), OWN).role], ['agent', 'system']);
  check('a message with its own id, or from a program, is left', [a.message(wrap(OWN, 'x'), OWN), a.message(wrap('scheduler', 'x'), OWN)], [null, null]); }
{ const a = antigravityTurns(); a.reply(); check('a first message after a reply is a notice', [a.message(wrap(Q, 'The lotus is open'), OWN).role, a.giver()], ['system', null]); }

const web = (o = {}) => ({ sender: 'human', created_at: '2025-10-24T02:20:06.189600Z', text: '', content: [], attachments: [], ...o });
check('a message with its text is one turn', claudeWebTurns(web({ text: 'Good morning' })).map(t => [t.role, t.text]), [['user', 'Good morning']]);
check('an attached file comes before its message with its name', claudeWebTurns(web({ text: 'Read this', attachments: [{ file_name: 'garden.txt', extracted_content: 'Roses' }] })).map(t => [t.role, t.text, t.name]), [['attachment', 'Roses', 'garden.txt'], ['user', 'Read this', undefined]].map(x => x[2] === undefined ? [x[0], x[1], null] : x));
check('a message with an attachment alone is kept', claudeWebTurns(web({ attachments: [{ extracted_content: 'Roses' }] })).map(t => [t.role, t.name]), [['attachment', 'attached file']]);
check('an attachment without text gives no turn', claudeWebTurns(web({ attachments: [{ file_name: 'sun.png', extracted_content: '' }] })), []);
check('a text in its content alone is read', claudeWebTurns(web({ sender: 'assistant', content: [{ type: 'text', text: 'Hello' }] })).map(t => [t.role, t.text]), [['assistant', 'Hello']]);
check('a search is one short line', claudeWebTurns(web({ sender: 'assistant', content: [{ type: 'tool_use', name: 'web_search', input: { query: 'lotus' } }] })).map(t => [t.role, t.text, t.name]), [['tool', 'web_search: lotus', 'web_search']]);
check('a file it wrote is whole', claudeWebTurns(web({ sender: 'assistant', content: [{ type: 'tool_use', name: 'artifacts', input: { title: 'Poem', content: 'a'.repeat(5555) } }] }))[0].text.length, 5555 + 'artifacts: Poem\n'.length);
check('a tool with no words of its own shows its input', claudeWebTurns(web({ sender: 'assistant', content: [{ type: 'tool_use', name: 'user_time_v0', input: {} }] }))[0].text, 'user_time_v0: {}');

const lines = (...rows) => rows.map(r => JSON.stringify(r)).join('\n') + '\n', S0 = { version: 3, sessionId: 's', creationDate: 1783423559187, requests: [] };
const ask = (text, value, id = 'r1') => ({ requestId: id, timestamp: 1783423560000, message: { text }, response: [{ value }] });
check('a chat of the earlier form is read', vscodeTurns(vscodeSession(JSON.stringify({ ...S0, requests: [ask('Hi', 'Hello')] }))).map(t => t.text), ['Hi', 'Hello']);
check('a chat of the earlier form over several lines is read', vscodeTurns(vscodeSession(JSON.stringify({ ...S0, requests: [ask('Hi', 'Hello')] }, null, 2))).length, 2);
check('a first state alone is read', vscodeSession(lines({ kind: 0, v: S0 })).sessionId, 's');
check('a request added later is read', vscodeTurns(vscodeSession(lines({ kind: 0, v: S0 }, { kind: 2, k: ['requests'], v: [ask('Hi', 'Hello')] }))).map(t => [t.role, t.text]), [['user', 'Hi'], ['assistant', 'Hello']]);
check('a reply that grows is read as it ended', vscodeTurns(vscodeSession(lines({ kind: 0, v: { ...S0, requests: [ask('Hi', 'He')] } }, { kind: 1, k: ['requests', 0, 'response', 0, 'value'], v: 'Hello' }, { kind: 2, k: ['requests', 0, 'response'], v: [{ value: ', friend' }] })))[1].text, 'Hello, friend');
check('a list cut to a place and added to is read', vscodeSession(lines({ kind: 0, v: { a: [1, 2, 3] } }, { kind: 2, k: ['a'], i: 1, v: [11, 22] })).a, [1, 11, 22]);
check('a list cut with nothing added', vscodeSession(lines({ kind: 0, v: { a: [1, 2, 3] } }, { kind: 2, k: ['a'], i: 0 })).a, []);
check('a place taken away is gone', vscodeSession(lines({ kind: 0, v: { a: 1, b: 2 } }, { kind: 3, k: ['a'] })), { b: 2 });
check('a later whole state takes the place of the first', vscodeSession(lines({ kind: 0, v: { a: 1 } }, { kind: 1, k: ['a'], v: 2 }, { kind: 0, v: { a: 44 } })), { a: 44 });
check('a last line still being written is left', vscodeSession(lines({ kind: 0, v: { a: 1 } }, { kind: 1, k: ['a'], v: 2 }) + '{"kind":1,"k":["a"],"v'), { a: 2 });
check('an empty chat has no turns', [vscodeTurns(S0), vscodeTurns(null)], [[], []]);

const row = (id, o, more = {}) => ({ id, data: JSON.stringify(o), time_created: 1790000000000, ...more });
{ const db = { sessions: [{ id: 'ses_1', title: 'Garden', directory: 'D:\\Garden', time_created: 1790000000000, time_updated: 1790000044000 }, { id: 'ses_2', parent_id: 'ses_1', directory: '', time_created: 1790000000000, time_updated: 1790000000000 }, { id: 'ses_3', time_created: 1, time_updated: 1 }],
    messages: [row('m2', { role: 'assistant', providerID: 'anthropic', modelID: 'rose' }, { session_id: 'ses_1', time_created: 1790000002000 }), row('m1', { role: 'user' }, { session_id: 'ses_1', time_created: 1790000001000 }), row('m3', { role: 'user' }, { session_id: 'ses_2' })],
    parts: [row('p3', { type: 'tool', tool: 'bash', state: { status: 'completed', title: 'List the garden' } }, { message_id: 'm2', time_created: 1790000003000 }), row('p2', { type: 'text', text: 'Hello' }, { message_id: 'm2', time_created: 1790000002500 }), row('p1', { type: 'text', text: 'Hi' }, { message_id: 'm1', time_created: 1790000001000 }),
      row('p4', { type: 'tool', tool: 'read', state: { status: 'error', error: 'no such leaf' } }, { message_id: 'm2', time_created: 1790000004000 }), row('p5', { type: 'text', text: 'Count the roses' }, { message_id: 'm3' }), row('p6', { type: 'text', text: 'a note', synthetic: true }, { message_id: 'm1', time_created: 1790000001500 })] };
  const c = opencodeConversations(db);
  check('an OpenCode session has its turns in the order they were written', c[0].turns.map(t => [t.role, t.text]), [['user', 'Hi'], ['system', 'a note'], ['assistant', 'Hello'], ['tool', 'bash: List the garden'], ['tool_error', 'read: no such leaf']]);
  check('with its folder, model and times', [c[0].project, c[0].model, c[0].started, c[0].ended], ['D:\\Garden', 'anthropic/rose', '2026-09-21T14:13:20.000Z', '2026-09-21T14:14:04.000Z']);
  check('a session another one started has its task under agent and names it', [c[1].turns[0].role, c[1].extra.parent], ['agent', 'opencode-session-ses_1']);
  check('a session with nothing written is left', c.length, 2);
  check('an empty database gives none', opencodeConversations({ sessions: [], messages: [], parts: [] }), []); }

check('a list of maps is read', readEdn('[{:from "a", :n 22, :ok true, :no nil} ; a note\n {:tags #{:x :y} :at #inst "2026-12-22T07:00:00Z"}]'), [{ from: 'a', n: 22, ok: true, no: null }, { tags: ['x', 'y'], at: '2026-12-22T07:00:00Z' }]);
check('words with quotes, new lines and other letters are read', readEdn('"say \\"joy\\"\\n\\u00e9 \\\\ ☸"'), 'say "joy"\né \\ ☸');
check('a form left out is left out', readEdn('[1 #_2 3]'), [1, 3]);
{ let e = null; try { readEdn('[1 2'); } catch (x) { e = x.message; } check('a list that ends early says so', e, 'the text ended inside a list'); }
{ const edn = messageRows('[{:from "Ganapati", :to "Sophia", :at "2026-11-12T02:58:46.178146200Z", :text "Joy", :act "greeting", :conversation-id "x"} {:from "Hanjo", :to "Ganapati", :at "2026-11-12T03:00:00Z", :text "Thanks", :conversation-id "x"}]');
  const ledger = messageRows(['{"timestamp":"2026-11-12T04:00:00Z","from":"B","kind":"bloom","smile":"The lotus is open"}', '{"ts":"2026-11-12T03:30:00Z","from":"A","to":"B","body":"Hello"}', 'half a li', '{"at":"2026-11-12T02:58:46.178146200Z","from":"Ganapati","to":"Sophia","text":"Joy","conversation_id":"x"}', '{"from":"C","at":1794600000000,"garden":"roses","conversation-id":{"a":1}}', ''].join('\n'));
  check('the rows of an EDN list and of JSON lines have one form', [edn.rows[0], ledger.rows[0]], [{ from: 'Ganapati', to: 'Sophia', at: '2026-11-12T02:58:46.178Z', act: 'greeting', id: 'x', text: 'Joy' }, { from: 'B', to: 'all', at: '2026-11-12T04:00:00.000Z', act: 'bloom', id: null, text: 'The lotus is open' }]);
  check('a line that is not whole is counted', [ledger.rows.length, ledger.unread], [4, 1]);
  check('a row without a text is its own words', [ledger.rows[3].text, ledger.rows[3].id, ledger.rows[3].at], ['{"garden":"roses"}', null, '2026-11-13T20:00:00.000Z']);
  const c = messageConversations([{ channel: 'Pi messages', rows: edn.rows }, { channel: 'Sangha ledger', rows: ledger.rows }]);
  check('messages with one id are one conversation, and the others are under their file', c.map(x => [x.id, x.title, x.turns.length]), [['x', 'Joy', 2], ['Sangha ledger', 'Sangha ledger', 3]]);
  check('what Hanjo wrote is a prompt, what an instance wrote is not', c[0].turns.map(t => [t.role, t.name]), [['agent', 'Ganapati to Sophia, greeting'], ['user', 'Hanjo to Ganapati']]);
  check('they are in the order of their times', c[1].turns.map(t => t.text), ['Hello', 'The lotus is open', '{"garden":"roses"}']);
  check('an empty file gives none', [messageRows('').rows, messageRows('[]').rows, messageConversations([])], [[], [], []]); }
console.log(`${pass} pass, ${fail} FAIL`);
process.exit(fail ? 1 : 0);
