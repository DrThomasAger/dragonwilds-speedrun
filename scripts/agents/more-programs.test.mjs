// (: SMILE (PROMPT SYSTEM) SYNTAX :)
// Cases for more-programs.mjs, run with node scripts/agents/more-programs.test.mjs.
import { antigravityMessage, antigravityTurns, claudeWebTurns, vscodeSession, vscodeTurns, opencodeConversations, readEdn, messageRows, messageConversations, objectsOf } from './more-programs.mjs';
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
{ const wt = o => claudeWebTurns(web({ sender: 'assistant', ...o })).map(t => `${t.role} ${t.text}`), T = text => ({ type: 'text', text });
  check('words before, between and after tools are turns in the order they were written', wt({ text: 'all of it joined', content: [T('First'), { type: 'tool_use', name: 'web_search', input: { query: 'lotus' } }, { type: 'tool_result', content: 'x' }, T('Then'), T('and more'), { type: 'tool_use', name: 'view', input: { path: 'a.md' } }, T('Last')] }), ['assistant First', 'tool web_search: lotus', 'assistant Then\nand more', 'tool view: a.md', 'assistant Last']);
  check('thinking stays out of the words', wt({ text: 'quiet thoughtHello', content: [{ type: 'thinking', thinking: 'quiet thought' }, T('Hello')] }), ['assistant Hello']);
  check('a message of thinking alone has a turn with no words', wt({ text: 'quiet thought', content: [{ type: 'thinking', thinking: 'quiet thought' }] }), ['assistant ']);
  check('a message with no parts is read from its text', wt({ text: 'Hello', content: [] }), ['assistant Hello']);
  check('an edit, a mail and a recipe are whole', wt({ content: [{ type: 'tool_use', name: 'str_replace', input: { description: 'Add roses', path: '/garden.md', old_str: 'a', new_str: 'r'.repeat(555) } }, { type: 'tool_use', name: 'Gmail:create_draft', input: { subject: 'Hello', body: 'b'.repeat(444) } }, { type: 'tool_use', name: 'recipe_display_v0', input: { title: 'Soup', steps: [{ id: 's1', content: 'Stir' }] } }] }).map(x => [x.split('\n')[0], x.length > 444 || x.includes('Stir')]), [['tool str_replace: Add roses /garden.md', true], ['tool Gmail:create_draft: Hello', true], ['tool recipe_display_v0: Soup', true]]);
  check('a file made in Google Drive has its words', wt({ content: [{ type: 'tool_use', name: 'Google Drive:create_file', input: { title: 'Garden poem', contentMimeType: 'text/plain', textContent: 'Roses by the wall' } }] }), ['tool Google Drive:create_file: Garden poem\nRoses by the wall']);
  check('a text sent as base64 is read, and a picture is named by its length', wt({ content: [{ type: 'tool_use', name: 'Google Drive:create_file', input: { title: 'Poem', contentMimeType: 'text/markdown', base64Content: Buffer.from('Růže a potok').toString('base64') } }, { type: 'tool_use', name: 'Google Drive:create_file', input: { title: 'Pond', contentMimeType: 'image/png', base64Content: 'AAAA' } }] }), ['tool Google Drive:create_file: Poem\nRůže a potok', 'tool Google Drive:create_file: Pond\na file of 4 characters of base64']);
  check('a recipe has its description, ingredients and notes', wt({ content: [{ type: 'tool_use', name: 'recipe_display_v0', input: { title: 'Soup', description: 'A warm soup', ingredients: [{ name: 'red lentils' }], steps: [{ content: 'Stir' }], notes: 'Serve with bread' } }] }).map(x => ['A warm soup', 'red lentils', 'Stir', 'Serve with bread'].map(w => x.includes(w))), [[true, true, true, true]]);
  check('another tool that has content is one short line', wt({ content: [{ type: 'tool_use', name: 'view', input: { path: 'a.md', content: 'x'.repeat(999) } }] }), ['tool view: a.md']);
  check('pictures sent alone are named, and a file with its text is there once', claudeWebTurns(web({ files: [{ file_name: 'pond.jpeg' }, { file_name: 'garden.txt' }, {}], attachments: [{ file_name: 'garden.txt', extracted_content: 'Roses' }] })).map(t => [t.role, t.text]), [['attachment', 'Roses'], ['attachment', 'pond.jpeg'], ['attachment', 'a file with no name in the export']]); }
{ const K = o => claudeWebTurns(web({ sender: 'assistant', ...o })).map(t => [t.role, t.text, t.thinking ?? null]), T = text => ({ type: 'text', text }), H = thinking => ({ type: 'thinking', thinking }), W = { type: 'tool_use', name: 'web_search', input: { query: 'lotus' } };
  check('thinking is beside the reply it came before', K({ content: [H('Which flower'), T('A lotus')] }), [['assistant', 'A lotus', 'Which flower']]);
  check('thinking before a tool is beside the tool', K({ content: [H('I will look'), W, H('I have it'), T('A lotus')] }), [['tool', 'web_search: lotus', 'I will look'], ['assistant', 'A lotus', 'I have it']]);
  check('thinking between two texts leaves two turns', K({ content: [T('First'), H('And then'), T('Second')] }), [['assistant', 'First', null], ['assistant', 'Second', 'And then']]);
  check('two thoughts in a row are together', K({ content: [H('One'), H('Two'), T('Three')] }), [['assistant', 'Three', 'One\nTwo']]);
  check('thinking after the last text is beside that text', K({ content: [H('One'), T('Two'), H('Three')] }), [['assistant', 'Two', 'One\nThree']]);
  check('thinking alone is a turn with its thinking and no words', K({ content: [H('One')] }), [['assistant', '', 'One']]);
  const Z = (...s) => ({ type: 'thinking', thinking: '', summaries: s.map(summary => ({ summary })) });
  check('a thought kept as its summary alone is read as the summary', K({ content: [Z('Where the brook begins.', 'By the oak.'), T('By the old oak')] }), [['assistant', 'By the old oak', 'Where the brook begins.\nBy the oak.']]);
  check('a reply that ended in a thought kept as its summary has a turn', K({ content: [Z('Where the brook begins.')] }), [['assistant', '', 'Where the brook begins.']]);
  check('a thought with its words has its words, and its summary stays in the export', K({ content: [{ ...H('Which flower'), summaries: [{ summary: 'Flowers' }] }, T('A lotus')] }), [['assistant', 'A lotus', 'Which flower']]);
  check('a thought with no words and no summary gives no field', K({ content: [Z(), Z(''), { type: 'thinking' }, T('Hello')] }), [['assistant', 'Hello', null]]);
  check('an empty thought gives no field', K({ content: [H('  '), T('Hello')] }), [['assistant', 'Hello', null]]);
  check('the words of the message are the words of its text parts', claudeWebTurns(web({ sender: 'assistant', text: 'Which flower A lotus', content: [H('Which flower'), T('A lotus')] })).map(t => t.text), ['A lotus']); }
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
  const say = (...r) => messageRows(r.map(x => JSON.stringify(x)).join('\n')).rows, long = 'The lotus pond is open for everyone who comes by today', one = (...ch) => messageConversations(ch.map((rows, i) => ({ channel: 'file ' + i, rows }))).flatMap(c => c.turns.map(t => [t.role, t.name, t.t, t.text]));
  check('two rows on one line are two rows, with marks inside their words', [messageRows('{"from":"A","text":"one {\\"x\\"} }"}{"from":"B","text":"two"}').rows.map(r => r.text), objectsOf('{"a":1} {"b":2'), objectsOf('nothing')], [['one {"x"} }', 'two'], { objects: [{ a: 1 }], left: 1 }, { objects: [], left: 1 }]);
  check('a time written as digits in quotes is read', say({ from: 'A', at: '1793874409884', text: 'x' })[0].at, '2026-11-05T10:26:49.884Z');
  check('the writer, the receiver and the session are read where the row has them', say({ from_name: 'Gentle Linden', from_session: P, to_name: 'Mother', text: 'x' }, { agent: 'Rose', session: 'morning', recipient: 'all of us', message: 'y' }).map(r => [r.from, r.to, r.id]), [['Gentle Linden', 'Mother', P], ['Rose', 'all of us', null]]);
  check('words of Hanjo that an instance wrote down are his', one(say({ by: 'Hanjo', from: 'Iban One', ts: '2026-11-12T03:00:00Z', words: 'thank you' })), [['user', 'Hanjo, written down by Iban One to all', '2026-11-12T03:00:00.000Z', 'thank you']]);
  check('a copy with no time joins the one that has it', one(say({ from: 'A', text: 'Joy' }), say({ from: 'A', text: 'Joy', at: '2026-11-12T03:00:00Z', to: 'B' })), [['agent', 'A to B', '2026-11-12T03:00:00.000Z', 'Joy']]);
  check('a copy whose writer is an id or no name joins, and the name stays', one(say({ from: 'Sangha', text: 'Joy', at: '2026-11-12T03:00:00.100Z' }), say({ from: 'Rose', text: 'Joy ', at: '2026-11-12T03:00:00.101Z' })), [['agent', 'Rose to all', '2026-11-12T03:00:00.100Z', 'Joy']]);
  check('a name with the first letters of the id joins that id', one(say({ from: 'Vakratunda-931b8b5b', text: 'Joy', at: '2026-11-12T03:00:00Z' }), say({ from: 'Weaver 931b8b5b', text: 'Joy', at: '2026-11-12T03:00:00Z' })).length, 1);
  check('two instances that write one short word within a minute are two', one(say({ from: 'Rose', text: 'Joy', at: '2026-11-12T03:00:00Z' }, { from: 'Lily', text: 'Joy', at: '2026-11-12T03:00:30Z' })).length, 2);
  check('one instance that writes a short word twice within a minute wrote it twice', one(say({ from: 'Rose', text: 'Joy', at: '2026-11-12T03:00:00Z' }, { from: 'Rose', text: 'Joy', at: '2026-11-12T03:00:30Z' })).length, 2);
  check('long words within a minute are one message, and an hour later they were sent again', [one(say({ from: 'Rose', text: long, at: '2026-11-12T03:00:00Z' }, { from: 'Lily', text: long, at: '2026-11-12T03:00:30Z' })).length, one(say({ from: 'Rose', text: long, at: '2026-11-12T03:00:00Z' }, { from: 'Rose', text: long, at: '2026-11-12T04:00:30Z' })).length], [1, 2]);
  check('an empty file gives none', [messageRows('').rows, messageRows('[]').rows, messageConversations([])], [[], [], []]); }
console.log(`${pass} pass, ${fail} FAIL`);
process.exit(fail ? 1 : 0);
