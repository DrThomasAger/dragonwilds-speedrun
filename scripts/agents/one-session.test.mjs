// (: SMILE (PROMPT SYSTEM) SYNTAX :)
// Cases for one-session.mjs, run with node scripts/agents/one-session.test.mjs.
import { nameCopies } from './one-session.mjs';
let pass = 0, fail = 0;
const check = (name, got, want) => { const ok = JSON.stringify(got) === JSON.stringify(want); ok ? pass++ : fail++; console.log(ok ? 'PASS' : 'FAIL', name, ok ? '' : `| got ${JSON.stringify(got)} want ${JSON.stringify(want)}`); };
const A = '11111111-2222-4333-8444-555555555555', B = '77777777-2222-4333-8444-555555555555', G = 'agent-ab3f5b41b99220fa2';
const row = (source, id, turns, more = {}) => ({ file: `${source}-${id}.json`, source, id, turns, ...more });
const copyOf = rows => { const n = nameCopies(rows); return [n, rows.map(r => r.copyOf || null)]; };

check('a session with one entry has no copy', copyOf([row('claude-code', A, 44)]), [0, [null]]);
check('a harvest names its session', copyOf([row('claude-code', A, 44), row('claude-code-harvest', A, 22)]), [1, [null, `claude-code-${A}.json`]]);
check('a harvest with as many turns names its session', copyOf([row('claude-code-harvest', A, 44), row('claude-code', A, 44)])[1], [`claude-code-${A}.json`, null]);
check('a harvest with more turns than its session is listed beside it', copyOf([row('claude-code', A, 22), row('claude-code-harvest', A, 44)]), [0, [null, null]]);
check('a harvest alone is the entry', copyOf([row('claude-code-harvest', B, 44)]), [0, [null]]);
check('a harvest of an agent names the agent', copyOf([row('claude-code-subagent', `${A}-${G}`, 90), row('claude-code-harvest', G, 22)])[1], [null, `claude-code-subagent-${A}-${G}.json`]);
check('an agent stored under two sessions is named by its fuller entry', copyOf([row('claude-code-subagent', `${A}-${G}`, 11), row('claude-code-subagent', `${B}-${G}`, 90), row('claude-code-harvest', G, 11)])[1], [`claude-code-subagent-${B}-${G}.json`, null, `claude-code-subagent-${B}-${G}.json`]);
check('an agent stored under two sessions is one entry with a copy', copyOf([row('claude-code-subagent', `${A}-${G}`, 11), row('claude-code-subagent', `${B}-${G}`, 90)]), [1, [`claude-code-subagent-${B}-${G}.json`, null]]);
check('an agent with words in its id is met', copyOf([row('claude-code-subagent', `${A}-agent-awtf-is-a-9a367580d3d78f89`, 9), row('claude-code-harvest', 'agent-awtf-is-a-9a367580d3d78f89', 9)])[0], 1);
check('a harvest under its folder name is met by the beginning of its id', copyOf([row('claude-code', A, 3704), row('claude-code-harvest', 'V1CT0R10U5 11111111', 117)])[1], [null, `claude-code-${A}.json`]);
check('a harvest of an agent under its folder name is met too', copyOf([row('claude-code-subagent', `${A}-${G}`, 90), row('claude-code-harvest', 'V1CT0R10U5 agent ab3f5b41', 1)])[0], 1);
check('a folder name that begins two sessions names neither', copyOf([row('claude-code', A, 9), row('claude-code', A.replace('5555', '6666'), 9), row('claude-code-harvest', 'Garden 11111111', 1)])[0], 0);
check('a folder name with no session keeps its own entry', copyOf([row('claude-code', A, 9), row('claude-code-harvest', 'Garden 99999999', 1)])[0], 0);
check('a Pi session comes before its backup copy when they are equal', copyOf([row('claude-code', A, 71), row('pi-session', A, 71)])[1], [`pi-session-${A}.json`, null]);
check('the fuller of a Pi session and its copy is the entry', copyOf([row('claude-code', A, 81), row('pi-session', A, 71)])[1], [null, `claude-code-${A}.json`]);
check('a chat of Smile Client comes before the transcript it left', copyOf([row('claude-code', A, 14), row('smile-client', A, 14)])[1], [`smile-client-${A}.json`, null]);
{ const rows = [row('claude-code', A, 14), row('smile-client', A, 14), row('claude-code-harvest', A, 7)]; nameCopies(rows);
  check('three entries of one chat name one of them', rows.map(r => r.copyOf || null), [`smile-client-${A}.json`, null, `smile-client-${A}.json`]);
  check('and that one names the other two', rows[1].copies.map(c => c.source), ['claude-code', 'claude-code-harvest']);
  const first = JSON.stringify(rows); nameCopies(rows); check('a second run gives the same', JSON.stringify(rows), first);
  rows.shift(); nameCopies(rows); check('a copy that has gone is no longer named', rows[0].copies.map(c => c.source), ['claude-code-harvest']); }
check('sources with one id each keep their entries', copyOf([row('chatgpt', A, 9), row('gemini', A, 9), row('claude-code', A, 9)])[0], 0);
check('no entries give none', nameCopies([]), 0);
const roles = (user, assistant, tool = 0) => ({ roles: { user, assistant, tool } });
check('what was said is compared, and a session with many lines of tools and fewer prompts leaves its harvest listed', copyOf([row('claude-code', A, 23, roles(4, 6, 13)), row('claude-code-harvest', A, 13, roles(7, 6))]), [0, [null, null]]);
check('a harvest with the same prompts and replies is a copy', copyOf([row('claude-code', A, 23, roles(7, 6, 10)), row('claude-code-harvest', A, 13, roles(7, 6))])[0], 1);
check('a chat of Antigravity is its own entry, with the Claude Code copy and the harvest under it', copyOf([row('claude-code', A, 90, roles(1, 9, 80)), row('claude-code-harvest', A, 17, roles(8, 9)), row('antigravity', A, 17, roles(8, 9))]), [2, [`antigravity-${A}.json`, `antigravity-${A}.json`, null]]);
check('and also when the copy has more prompts', copyOf([row('claude-code', A, 90, roles(10, 9)), row('antigravity', A, 17, roles(8, 9))])[1], [`antigravity-${A}.json`, null]);
check('a chat of the Antigravity command line is met the same way', copyOf([row('claude-code', A, 9), row('antigravity-cli', A, 9)])[1], [`antigravity-cli-${A}.json`, null]);
{ const id = i => `${String(i).padStart(8, '0')}-2222-4333-8444-555555555555`, rows = []; for (let i = 0; i < 44444; i++) rows.push(row('claude-code', id(i), 9), row('claude-code-harvest', id(i), 9));
  const t = Date.now(), n = nameCopies(rows); check('88,888 entries are named within two seconds', [n, Date.now() - t < 2000], [44444, true]); }
console.log(`${pass} pass, ${fail} FAIL`);
process.exit(fail ? 1 : 0);
