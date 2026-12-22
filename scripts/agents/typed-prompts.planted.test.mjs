// (: SMILE (PROMPT SYSTEM) SYNTAX :)
// How the store reads what was typed in Claude Code, on planted transcripts, each a situation found on this PC or by its
// review. Run with node scripts/agents/typed-prompts.planted.test.mjs. The store it writes is a planted one under D:\Temp.
// The first part asks the two modules directly, the second runs the reader whole.
import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import { spawnSync } from 'node:child_process';
import { fileURLToPath } from 'node:url';
import { typedQueue, withoutPasteTags } from './typed-queue.mjs';
import { throughAProgram, isSummary } from './through-a-program.mjs';
import { CLAUDE_READING } from './lib.mjs';

let pass = 0, fail = 0;
const check = (name, got, want) => { const ok = JSON.stringify(got) === JSON.stringify(want); ok ? pass++ : fail++; console.log(ok ? 'PASS' : 'FAIL', name, ok ? '' : `| got ${JSON.stringify(got)} want ${JSON.stringify(want)}`); };

// the queue
const op = (operation, content, reason) => ({ type: 'queue-operation', operation, ...(content === undefined ? {} : { content }), ...(reason ? { reason } : {}) });
const queueOf = (...ops) => { const q = typedQueue(); ops.forEach((o, i) => typeof o === 'string' ? q.given(o) : q.line(o, `t${i}`)); return q; };
const left = (...ops) => queueOf(...ops).left().map(w => w.text);
check('a prompt put in the queue and given to the session is not left in it', left(op('enqueue', 'water the lily'), op('dequeue'), 'water the lily'), []);
check('one taken out again is not left in it', left(op('enqueue', 'water the lily'), op('remove', 'water the lily')), []);
check('one with no row of its own is left in it, with the time it was typed', queueOf(op('enqueue', 'water the lily'), op('dequeue')).left(), [{ text: 'water the lily', words: 'water the lily', t: 't0' }]);
check('words sent again after the session was stopped are one typing', [left(op('enqueue', 'go on'), op('dequeue'), op('enqueue', 'go on'), op('dequeue'), 'go on'), left(op('enqueue', 'go on'), op('enqueue', 'go on'), 'go on')], [[], []]);
check('so are words that were sent again with more after them, where they are more than a few', [left(op('enqueue', 'which of the three lilies'), 'which of the three lilies is white'), left(op('enqueue', 'go'), 'go on')], [[], ['go']]);
check('a message of another session is given with a line over it, and is not left in the queue', [left(op('enqueue', 'Please water the lotus of the north pond'), op('dequeue'), 'Another Claude session sent a message:\nPlease water the lotus of the north pond\n\nIt came from another session.'), left(op('enqueue', 'and the rose by the garden gate'), 'Another Claude session sent a message:\nPlease water the lotus of the north pond')], [[], ['and the rose by the garden gate']]);
check('the same words given before they were typed again are another typing', left(op('enqueue', 'go on'), 'go on', op('enqueue', 'go on'), op('dequeue')), ['go on']);
check('a shell line typed while the session was at work has a row in a tag of its own', left(op('enqueue', 'dir garden'), '<bash-input>dir garden</bash-input>'), []);
check('all are taken out with popAll, with their words or without', [left(op('enqueue', 'a rose'), op('enqueue', 'a lily'), op('popAll')), left(op('enqueue', 'a rose'), op('enqueue', 'a lily'), op('popAll', 'a rose\na lily'))], [[], []]);
check('popAll with the words of one takes out that one', left(op('enqueue', 'a rose'), op('enqueue', 'a lily'), op('popAll', 'a lily')), ['a rose']);
check('a command, a shell line, a note to memory and a notice are not left in it', left(op('enqueue', '/clear'), op('enqueue', '! dir'), op('enqueue', '# a note'), op('enqueue', '<task-notification>\none'), op('enqueue', '[Cross-session delivery notice] one'), op('enqueue', '[Cross-session idle notice] one')), []);
check('spaces, line ends, a pasted tag and the sign of an image do not part a prompt from its row', left(op('enqueue', '[Image #1] which   flower\r\nis this '), 'which flower\nis this', op('enqueue', '\n\n<pasted_content id="c5">\na poem\n</pasted_content id="c5">'), 'a poem'), []);
check('a line without words, or with something else in them, is left as it is', left(op('enqueue'), op('enqueue', ''), op('enqueue', null), op('remove'), { type: 'queue-operation' }), []);
check('three prompts given together are three', queueOf(op('enqueue', 'a rose'), op('enqueue', 'a rose'), op('enqueue', 'a lily\nof the valley')).parts('a rose\na rose\na lily\nof the valley', ['u1', 'u2']), ['a rose', 'a rose', 'a lily\nof the valley']);
check('they are found behind an earlier one that is still waiting', queueOf(op('enqueue', 'a tulip'), op('enqueue', 'a rose'), op('enqueue', 'a lily')).parts('a rose\na lily', ['u1']), ['a rose', 'a lily']);
check('a row of one, and one whose parts are not in the queue, stay whole', [queueOf(op('enqueue', 'a rose')).parts('a rose', []), queueOf(op('enqueue', 'a rose')).parts('a rose'), queueOf(op('enqueue', 'a rose')).parts('a tulip\na lily', ['u1'])], [null, null, null]);
check('the tags around pasted text are taken off, and those around another tag\'s words stay', [withoutPasteTags('Read this\n\n<pasted_content id="a1">\nline one\nline two\n</pasted_content id="a1">\nthank you'), withoutPasteTags('<pasted_content id="a1">\none\n</pasted_content id="b2">'), withoutPasteTags('<pasted_content id="a">x</pasted_content id="a"> and <pasted_content id="b">y</pasted_content id="b">')],
  ['Read this\n\nline one\nline two\nthank you', '<pasted_content id="a1">\none\n</pasted_content id="b2">', 'x and y']);
{ const t0 = Date.now(), q = typedQueue(); for (let i = 0; i < 2222; i++) q.line(op('enqueue', `flower ${i} ` + 'petal '.repeat(44))); for (let i = 0; i < 2222; i++) q.given(`flower ${i} ` + 'petal '.repeat(44)); withoutPasteTags('<pasted_content id="a">'.repeat(2222) + 'lily '.repeat(111111)); check('two thousand queued prompts within two seconds', [q.left().length, Date.now() - t0 < 2000], [0, true]); }

// how a prompt came
const came = (e, text = 'water the lily') => throughAProgram(e, text);
check('a program that says so, and an entrypoint of the SDK before versions said so', [came({ turnOrigin: 'sdk' }), came({ promptSource: 'sdk', entrypoint: 'sdk-cli' }), came({ promptSource: 'sdk', entrypoint: 'sdk-ts' })], [true, true, true]);
check('the desktop app writes promptSource sdk too, with the origin of a person', [came({ promptSource: 'sdk', turnOrigin: 'human', origin: { kind: 'human' }, entrypoint: 'claude-desktop' }), came({ promptSource: 'sdk', entrypoint: 'claude-desktop' }), came({ promptSource: 'sdk', origin: { kind: 'human' }, entrypoint: 'sdk-ts' })], [false, false, false]);
check('a prompt typed in the CLI', [came({}), came({ promptSource: 'typed', turnOrigin: 'human' }), came({ version: '2.1.83', entrypoint: 'cli' })], [false, false, false]);
check('each text of the Pi bridge', ['<file name="D:\\garden\\pi_message.txt">\nhello\n</file>\nAnswer the message in the file.', '(-: Restart from this point (-:\n one', '(: A kind reminder, level 2 (:\n one', '(: From Hanjo, along the spoke, message 22 (:\n one'].map(t => came({ version: '2.1.83', entrypoint: 'cli' }, t)), [true, true, true, true]);
check('the same words further in, or typed by a person as the row says', [came({}, 'Read (-: Restart from this point (-: for me'), came({ turnOrigin: 'human', origin: { kind: 'human' } }, '(-: Restart from this point (-: one')], [false, false]);
check('a summary in the words of each program', ['This session is being continued from a previous conversation that ran out of context. One', 'The conversation history before this point was compacted into the following summary:\n\n<summary>', 'This session is being continued tomorrow'].map(isSummary), [true, true, false]);

// the reader whole
const HERE = path.dirname(fileURLToPath(import.meta.url)), ROOT = fs.mkdtempSync(path.join(fs.existsSync('D:\\Temp') ? 'D:\\Temp' : os.tmpdir(), 'reader-typed-'));
const HOME = path.join(ROOT, 'home'), STORE = path.join(ROOT, 'store'), P = path.join(HOME, '.claude', 'projects', 'D--Temp-meadow');
fs.mkdirSync(P, { recursive: true }); fs.mkdirSync(path.join(STORE, 'conversations'), { recursive: true });
const at = s => `2026-12-21T${s}:00.000Z`;
const user = (id, s, content, more = {}) => ({ type: 'user', sessionId: id, uuid: `${id}-${s}`, timestamp: at(s), cwd: 'D:\\Temp\\meadow', message: { role: 'user', content }, ...more });
const said = (id, s, text) => ({ type: 'assistant', sessionId: id, uuid: `${id}-a${s}`, timestamp: at(s), message: { id: `m${s}`, model: 'claude-opus-5-5', content: [{ type: 'text', text }] } });
const queue = (id, s, operation, content) => ({ ...op(operation, content), sessionId: id, timestamp: at(s) });
const queued = (id, s, prompt, more = {}, attachment = {}) => ({ type: 'attachment', sessionId: id, uuid: `${id}-q${s}`, timestamp: at(s), attachment: { type: 'queued_command', prompt, ...attachment }, ...more });
const put = (id, rows, folder = P) => { fs.mkdirSync(folder, { recursive: true }); fs.writeFileSync(path.join(folder, `${id}.jsonl`), rows.map(r => JSON.stringify(r) + '\n').join('')); };
const human = { turnOrigin: 'human', origin: { kind: 'human' }, promptSource: 'sdk', entrypoint: 'claude-desktop' };
const tag = (name, args) => `<command-message>${name}</command-message>\n<command-name>/${name}</command-name>` + (args ? `\n<command-args>${args}</command-args>` : '');

put('sess-script', [user('sess-script', '05:00', 'Name one flower', { turnOrigin: 'sdk', promptSource: 'sdk', entrypoint: 'sdk-cli' }), said('sess-script', '05:01', 'A rose')]);
put('sess-window', [user('sess-window', '05:00', 'Name one flower', human), said('sess-window', '05:01', 'A rose')]);
put('sess-bridge', [user('sess-bridge', '05:00', '<file name="D:\\garden\\pi_message.txt">\nhello\n</file>\nAnswer the message in the file.'), said('sess-bridge', '05:01', 'Hello'), user('sess-bridge', '05:02', 'The conversation history before this point was compacted into the following summary:\n\n<summary>one</summary>'), user('sess-bridge', '05:03', 'And the lily'), said('sess-bridge', '05:04', 'White')]);
put('sess-pasted', [user('sess-pasted', '05:00', 'Read this\n\n<pasted_content id="c5">\nline one\n</pasted_content id="c5">', human), said('sess-pasted', '05:01', 'I read it')]);
put('sess-quoting', [user('sess-quoting', '05:00', 'Read this\n\n<pasted_content id="c5">\nline one\n</pasted_content id="c5">', { turnOrigin: 'sdk', promptSource: 'sdk', entrypoint: 'sdk-cli' }), said('sess-quoting', '05:01', 'I read it')]);
put('sess-merged', [user('sess-merged', '05:00', 'Begin', human), queue('sess-merged', '05:01', 'enqueue', 'a rose'), queue('sess-merged', '05:02', 'enqueue', 'a lily\nof the valley'), said('sess-merged', '05:03', 'Done'), queue('sess-merged', '05:03', 'dequeue'), queue('sess-merged', '05:03', 'dequeue'),
  user('sess-merged', '05:04', 'a rose\na lily\nof the valley', { ...human, mergedSendUuids: ['sess-merged-first'] }), said('sess-merged', '05:05', 'Both')]);
put('sess-stacked', [user('sess-stacked', '05:00', tag('C-bodhisattva'), { origin: { kind: 'human' }, stackedOriginalInput: '/C-bodhisattva /C-auto\n/C-todo' }), user('sess-stacked', '05:00', tag('C-auto'), { uuid: 's2', origin: { kind: 'human' }, stackedExpansion: true }), user('sess-stacked', '05:00', tag('C-todo'), { uuid: 's3', origin: { kind: 'human' }, stackedExpansion: true, turnOrigin: 'human' }), said('sess-stacked', '05:01', 'All three')]);
put('sess-waiting', [user('sess-waiting', '05:00', 'Begin', human), queue('sess-waiting', '05:01', 'enqueue', 'and water the lily'), queue('sess-waiting', '05:02', 'enqueue', 'taken back'), queue('sess-waiting', '05:02', 'remove', 'taken back'), said('sess-waiting', '05:03', 'I began')]);
put('sess-program-waiting', [user('sess-program-waiting', '05:00', 'Name one flower', { turnOrigin: 'sdk', promptSource: 'sdk', entrypoint: 'sdk-cli' }), said('sess-program-waiting', '05:01', 'A rose'), queue('sess-program-waiting', '05:02', 'enqueue', 'and one more flower')]);
put('sess-given', [user('sess-given', '05:00', 'Begin', human), queue('sess-given', '05:01', 'enqueue', 'and the fern'), queued('sess-given', '05:02', 'and the fern', {}, { source_uuid: 'x1', origin: { kind: 'human' } }), queue('sess-given', '05:02', 'remove', 'and the fern'), said('sess-given', '05:03', 'The fern too')]);
const wake = `<wake reason="mention" current-time="t">\n <message from="human" id="m0">an earlier one</message>\n <message trigger="true" from="human" id="m1">say &#34;hello&#34; to A&amp;B &lt;soon&gt; &amp;lt;</message>\n</wake>`;
put('sess-mention', [user('sess-mention', '05:00', `<system-reminder>\nThe garden is open.\n</system-reminder>\n${wake}`, human), said('sess-mention', '05:01', 'Hello')]);
put('sess-notice', [user('sess-notice', '05:00', 'Begin', human), queued('sess-notice', '05:01', 'go on', {}, { hostSaysNotTyped: true }), user('sess-notice', '05:02', 'go on', human), queued('sess-notice', '05:03', 'a word of the program', {}, { turnOrigin: 'host_synthetic' }), said('sess-notice', '05:04', 'On')]);
put('sess-twofiles', [user('sess-twofiles', '05:00', 'Begin', human), said('sess-twofiles', '05:01', 'I began')]);
put('sess-twofiles', [user('sess-twofiles', '05:00', 'Begin', human), user('sess-twofiles', '05:00', 'and the fern', { ...human, uuid: 'other' }), said('sess-twofiles', '05:01', 'I began')], path.join(HOME, '.claude', 'projects', 'D--Temp-orchard'));

const realSeen = 'D:\\Work\\Sangha History\\vault\\agents\\transcripts-seen.json', seen = {};
if (fs.existsSync(realSeen)) for (const [f, v] of Object.entries(JSON.parse(fs.readFileSync(realSeen, 'utf8')))) if (!f.toLowerCase().startsWith('c:\\users\\')) seen[f] = { ...v, reading: 99, id: path.win32.basename(f, '.jsonl'), ...(path.win32.basename(f).startsWith('agent-') ? { agent: true } : {}) };
fs.writeFileSync(path.join(STORE, 'index.json'), JSON.stringify({ conversations: [] })); fs.writeFileSync(path.join(STORE, 'transcripts-seen.json'), JSON.stringify(seen));
const r = spawnSync(process.execPath, [path.join(HERE, 'ingest.mjs'), '--only=claude'], { encoding: 'utf8', env: { ...process.env, USERPROFILE: HOME, HOME, SANGHA_KB_OUT: STORE, SANGHA_WHOLE_MB: '1', TEMP: 'D:\\Temp', TMP: 'D:\\Temp' }, maxBuffer: 64 * 1024 * 1024 });
check('the reader ends with 0', [r.status, String(r.stderr).slice(-300)], [0, '']);
const turns = id => { const f = path.join(STORE, 'conversations', `claude-code-${id}.json`); return fs.existsSync(f) ? JSON.parse(fs.readFileSync(f, 'utf8')).turns.map(t => [t.role, t.text, ...(t.name ? [t.name] : [])]) : null; };
check('a prompt of claude -p says it came through a program', turns('sess-script'), [['user', 'Name one flower', 'through a program'], ['assistant', 'A rose']]);
check('a prompt typed in the desktop app has no such name', turns('sess-window'), [['user', 'Name one flower'], ['assistant', 'A rose']]);
check('a text of the Pi bridge came through a program, a summary of it is a notice, and a prompt typed after them is a prompt', turns('sess-bridge').map(t => [t[0], t[1].slice(0, 12), t[2] ?? null]), [['user', '<file name="', 'through a program'], ['assistant', 'Hello', null], ['system', 'The conversa', null], ['user', 'And the lily', null], ['assistant', 'White', null]]);
check('pasted text is stored without the app\'s tag around it', turns('sess-pasted')[0], ['user', 'Read this\n\nline one']);
check('a program\'s prompt keeps the tag it quotes', turns('sess-quoting')[0], ['user', 'Read this\n\n<pasted_content id="c5">\nline one\n</pasted_content id="c5">', 'through a program']);
check('two queued prompts given together are two turns', turns('sess-merged'), [['user', 'Begin'], ['assistant', 'Done'], ['user', 'a rose'], ['user', 'a lily\nof the valley'], ['assistant', 'Both']]);
check('several commands in one prompt are one turn, as it was typed', turns('sess-stacked'), [['user', '[CMD] /C-bodhisattva /C-auto\n/C-todo'], ['assistant', 'All three']]);
check('a queued prompt with no row is in its place, and one taken back is left out', turns('sess-waiting'), [['user', 'Begin'], ['user', 'and water the lily', 'queued'], ['assistant', 'I began']]);
check('one a program sent, and no row gives, has the name of the prompts before it', turns('sess-program-waiting'), [['user', 'Name one flower', 'through a program'], ['assistant', 'A rose'], ['user', 'and one more flower', 'through a program']]);
check('a queued prompt that was given is there once', turns('sess-given'), [['user', 'Begin'], ['user', 'and the fern', 'queued'], ['assistant', 'The fern too']]);
check('a mention behind a reminder has the person\'s words, its signs written as they were typed', turns('sess-mention').filter(t => t[0] === 'user'), [['user', 'say "hello" to A&B <soon> &lt;']]);
check('words a program queued leave the same words typed after them, and each mark of a program inside a queued prompt is read', turns('sess-notice'), [['user', 'Begin'], ['system', 'go on', 'queued'], ['user', 'go on'], ['system', 'a word of the program', 'queued'], ['assistant', 'On']]);
check('two prompts of one moment in two transcripts are two', turns('sess-twofiles').filter(t => t[0] === 'user').map(t => t[1]).sort(), ['Begin', 'and the fern']);
check('each transcript is marked with the present way of reading', [...new Set(Object.entries(JSON.parse(fs.readFileSync(path.join(STORE, 'transcripts-seen.json'), 'utf8'))).filter(([f]) => f.startsWith(HOME)).map(([, v]) => v.reading))], [CLAUDE_READING]);

fs.rmSync(ROOT, { recursive: true, force: true });
console.log(`${pass} of ${pass + fail} pass`);
process.exitCode = fail ? 1 : 0;
