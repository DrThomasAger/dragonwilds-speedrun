// Run with node scripts/agents/thinking.test.mjs.
import { besideItsTurn } from './thinking.mjs';
import * as P from './program-chats.mjs';
import { replyOf } from './antigravity-databases.mjs';
import { keepTheFuller, spoken } from './chatgpt-exports.mjs';
let failed = 0; const same = (a, b) => JSON.stringify(a) === JSON.stringify(b);
const check = (what, got, want) => { const ok = same(got, want); if (!ok) failed++; console.log(`${ok ? 'pass' : 'FAIL'}  ${what}${ok ? '' : `  ${JSON.stringify(got)}`}`); };
const run = f => { const turns = []; const b = besideItsTurn(turns); f(b, turns); b.end(); return turns; };
const A = { role: 'assistant', t: 1, text: 'The rose is open' }, T = { role: 'tool', t: 1, text: 'Read: garden', name: 'Read' };
check('no turns, nothing', run(() => {}), []);
check('a turn with no thinking before it is as it was', run(b => b.said(A, 'm1')), [A]);
check('thinking is beside the turn it came before', run(b => { b.thought('A rose', 1, 'm1'); b.said(A, 'm1'); }), [{ ...A, thinking: 'A rose' }]);
check('two thoughts before one turn are both beside it', run(b => { b.thought('A rose', 1, 'm1'); b.thought('and a lily', 2, 'm1'); b.said(A, 'm1'); }), [{ ...A, thinking: 'A rose\nand a lily' }]);
check('each turn has the thinking before it alone', run(b => { b.thought('first', 1, 'm1'); b.said(T, 'm1'); b.thought('second', 1, 'm1'); b.said(A, 'm1'); b.said(T, 'm1'); }), [{ ...T, thinking: 'first' }, { ...A, thinking: 'second' }, T]);
check('thinking with nothing after it is a turn with no words', run(b => b.thought('A rose', 5, 'm1')), [{ role: 'assistant', t: 5, text: '', thinking: 'A rose' }]);
check('it is at its own place when another reply follows', run((b, turns) => { b.thought('stopped', 5, 'm1'); turns.push({ role: 'user', t: 6, text: 'go on' }); b.said(A, 'm2'); }), [{ role: 'assistant', t: 5, text: '', thinking: 'stopped' }, { role: 'user', t: 6, text: 'go on' }, A]);
check('a line between the thinking and its words leaves them together', run((b, turns) => { b.thought('A rose', 5, 'm1'); turns.push({ role: 'system', t: 6, text: 'a notice' }); b.said(A, 'm1'); }), [{ role: 'system', t: 6, text: 'a notice' }, { ...A, thinking: 'A rose' }]);
check('the thinking of another reply is not joined to one that was stopped', run(b => { b.thought('one', 5, 'm1'); b.thought('two', 6, 'm2'); b.said(A, 'm2'); }), [{ role: 'assistant', t: 5, text: '', thinking: 'one' }, { ...A, thinking: 'two' }]);
check('spaces alone, nothing and no text at all are no thinking', run(b => { b.thought('  \n', 1); b.thought('', 1); b.thought(undefined, 1); b.thought(null, 1); b.said(A); }), [A]);
check('the turn that was given is not changed', (() => { const mine = { ...A }; run(b => { b.thought('x', 1); b.said(mine); }); return mine; })(), A);
check('an end said twice gives one turn', run(b => { b.thought('x', 1); b.end(); b.end(); }), [{ role: 'assistant', t: 1, text: '', thinking: 'x' }]);
const t0 = Date.now(), many = run(b => { for (let i = 0; i < 100000; i++) { b.thought('t', i, i); b.said(A, i); } }); check(`100,000 replies in ${Date.now() - t0} ms, under 2,222`, [many.length, Date.now() - t0 < 2222], [100000, true]);
// ---- each program's own form
const at = '2026-12-22T05:00:00.000Z', short = ts => ts.map(t => [t.role, t.text, t.thinking ?? null]);
check('Gemini CLI, the thoughts of a reply are beside its words', short(P.geminiCliTurns([{ type: 'user', timestamp: at, content: 'Name a flower' }, { type: 'gemini', timestamp: at, content: 'A lotus', thoughts: [{ subject: 'Flowers', description: 'which one is open' }, { subject: 'Lotus' }], toolCalls: [{ name: 'look', args: { at: 'pond' } }] }])), [['user', 'Name a flower', null], ['assistant', 'A lotus', 'Flowers\nwhich one is open\nLotus'], ['tool', 'look: {"at":"pond"}', null]]);
check('Gemini CLI, a reply with a tool and no words has its thoughts beside the tool', short(P.geminiCliTurns([{ type: 'gemini', timestamp: at, content: '', thoughts: [{ description: 'look first' }], toolCalls: [{ name: 'look', args: {} }] }])), [['tool', 'look: {}', 'look first']]);
check('LM Studio, the step that is thinking is beside the reply and not in it', short(P.lmStudioTurns([{ versions: [{ role: 'user', content: [{ text: 'What is dew' }] }] }, { currentlySelected: 1, versions: [{ role: 'assistant', steps: [{ content: [{ text: 'an earlier version' }] }] }, { role: 'assistant', steps: [{ style: { type: 'thinking' }, content: [{ text: 'water, at night' }] }, { type: 'debugInfoBlock' }, { content: [{ text: 'Water on ' }, { text: 'the grass' }] }] }] }])), [['user', 'What is dew', null], ['assistant', 'Water on the grass', 'water, at night']]);
check('LM Studio, no messages, no turns', P.lmStudioTurns([]), []);
const pi = P.piConversation([{ type: 'session', id: 'rose', cwd: 'D:/Garden' }, { type: 'model_change', provider: 'lotus', modelId: 'one' }, { type: 'message', timestamp: at, message: { role: 'user', content: 'Water the rose' } },
  { type: 'message', timestamp: at, message: { role: 'assistant', content: [{ type: 'thinking', thinking: 'where is it' }, { type: 'text', text: 'I look' }, { type: 'toolCall', name: 'read', arguments: { path: 'garden' } }, { type: 'thinking', thinking: 'and the can' }, { type: 'toolCall', name: 'fill', arguments: {} }] } },
  { type: 'message', timestamp: at, message: { role: 'toolResult', isError: true, content: [{ type: 'text', text: 'the can is away' }] } }, { type: 'message', timestamp: at, message: { role: 'toolResult', content: [{ type: 'text', text: 'read' }] } },
  { type: 'message', timestamp: at, message: { role: 'assistant', content: [{ type: 'thinking', thinking: 'stopped here' }] } }, { type: 'message', timestamp: at, message: { role: 'user', content: [{ type: 'text', text: 'go on' }] } }], { id: 'file', cwd: 'pi', model: 'pi' });
check('Pi, the session has its id, folder and model', [pi.id, pi.cwd, pi.model], ['rose', 'D:/Garden', 'lotus/one']);
check('Pi, words, tools and an error in their order, each with the thinking before it', short(pi.turns), [['user', 'Water the rose', null], ['assistant', 'I look', 'where is it'], ['tool', 'read: {"path":"garden"}', null], ['tool', 'fill: {}', 'and the can'], ['tool_error', 'the can is away', null], ['assistant', '', 'stopped here'], ['user', 'go on', null]]);
check('Pi, a file with no session line has the name of the file', (() => { const x = P.piConversation([], { id: 'file', cwd: 'pi', model: 'm' }); return [x.id, x.cwd, x.model, x.turns.length]; })(), ['file', 'pi', 'm', 0]);
check('DeepSeek, thinking is beside the reply, a search is a notice', short(P.deepseekConversation({ mapping: { b: { id: 'b', message: { model: 'lotus', inserted_at: '2026-01-02', fragments: [{ type: 'THINK', content: 'which rose' }, { type: 'SEARCH', content: 'roses' }, { type: 'RESPONSE', content: 'The red one' }] } }, root: { id: 'root' }, a: { id: 'a', message: { inserted_at: '2026-01-01', fragments: [{ type: 'REQUEST', content: 'Which rose' }] } } } }).turns), [['user', 'Which rose', null], ['system', '[SEARCH] roses', null], ['assistant', 'The red one', 'which rose']]);
check('a receipt, thinking between the marks of one template', short(P.receiptTurns('<|im_start|>user\nName a tree<|im_end|>\n<|im_start|>assistant\n<think>\noak or elm\n</think>\n\nAn oak<|im_end|>')), [['user', 'Name a tree', null], ['assistant', 'An oak', 'oak or elm']]);
check('a receipt, empty marks are no thinking', short(P.receiptTurns('<|im_start|>assistant\n<think>\n\n</think>\n\nAn oak<|im_end|>')), [['assistant', 'An oak', null]]);
check('a receipt, the marks of the other template', short(P.receiptTurns('<|turn>user\nName a flower<turn|>\n<|turn>model\n<|channel>thought\npond\n<channel|>A lotus<turn|>\n<|turn>model\n<|channel>thought\n<channel|>A rose')), [['user', 'Name a flower', null], ['assistant', 'A lotus', 'pond'], ['assistant', 'A rose', null]]);
check('a receipt, marks a person typed stay in the words', short(P.receiptTurns('<|im_start|>user\nwhat is <think>x</think> for<|im_end|>')), [['user', 'what is <think>x</think> for', null]]);
const field = (n, b) => Buffer.concat([Buffer.from([n << 3 | 2, b.length]), b]), str = s => Buffer.from(s);
check('Antigravity, the database\'s field 3 of a reply is its thinking', replyOf((() => { const r = Buffer.concat([field(1, str('Watered')), field(3, str('the can is full'))]); return Buffer.concat([Buffer.from([20 << 3 & 127 | 128 | 2, 1, r.length]), r]); })()), { content: 'Watered', tool_calls: [], thinking: 'the can is full' });
const e = (role, text, more = {}) => ({ role, t: at, text, ...more });
check('ChatGPT, a reply with no words is not counted as spoken', spoken([e('user', 'a'), e('assistant', 'b'), e('assistant', '', { thinking: 'x' })]), 2);
check('ChatGPT, the fuller copy of the store gets the thinking the export has', keepTheFuller([e('user', 'a'), e('assistant', 'b'), e('user', 'c')], [e('user', 'a'), e('assistant', 'b', { thinking: 'x' })]).turns, [e('user', 'a'), e('assistant', 'b', { thinking: 'x' }), e('user', 'c')]);
console.log(failed ? `${failed} FAIL` : 'all pass'); process.exitCode = failed ? 1 : 0;
