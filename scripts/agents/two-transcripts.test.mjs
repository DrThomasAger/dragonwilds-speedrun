// (: SMILE (PROMPT SYSTEM) SYNTAX :)
// Cases for two-transcripts.mjs, run with node scripts/agents/two-transcripts.test.mjs.
import { withTurnsOf } from './two-transcripts.mjs';
let pass = 0, fail = 0;
const check = (name, got, want) => { const ok = JSON.stringify(got) === JSON.stringify(want); ok ? pass++ : fail++; console.log(ok ? 'PASS' : 'FAIL', name, ok ? '' : `| got ${JSON.stringify(got)} want ${JSON.stringify(want)}`); };
const at = n => `2026-08-20T10:0${n}:00.000Z`, u = (n, text) => ({ role: 'user', t: at(n), text }), a = (n, text, thinking) => ({ role: 'assistant', t: at(n), text, ...(thinking ? { thinking } : {}) });
const said = (one, two) => withTurnsOf({ turns: one }, { turns: two }).turns.map(t => t.text || `(${t.thinking})`);
check('turns only the other has come in at their time', said([u(0, 'Which lily'), a(3, 'The white one')], [a(1, 'Let me look'), u(2, 'Thank you')]), ['Which lily', 'Let me look', 'Thank you', 'The white one']);
check('a turn both have is there once, as the first has it', said([u(0, 'Which lily is white')], [u(0, 'Which lily')]), ['Which lily is white']);
check('a reply with thinking and no words comes along', said([u(0, 'Which lily')], [a(1, '', 'Madonna lilies are luminous'), u(2, 'And the rose')]), ['Which lily', '(Madonna lilies are luminous)', 'And the rose']);
check('a turn with no words and no thinking is left', said([u(0, 'Which lily')], [a(1, ''), a(2, '   ')]), ['Which lily']);
check('a turn with no time is left, since its place is not known', said([u(0, 'Which lily')], [{ role: 'user', text: 'A rose' }]), ['Which lily']);
check('a conversation with no times stays as it is', said([{ role: 'user', text: 'Hello' }], [u(1, 'A rose')]), ['Hello']);
check('two prompts of one moment with words of their own are two', said([u(0, 'Which lily')], [u(0, 'And the rose'), u(0, 'Which lily is white')]), ['Which lily', 'And the rose']);
check('nothing more gives the same conversation', (c => withTurnsOf(c, { turns: [u(0, 'Which lily')] }) === c)({ turns: [u(0, 'Which lily')] }), true);
console.log(`${pass} of ${pass + fail} pass`);
process.exitCode = fail ? 1 : 0;
