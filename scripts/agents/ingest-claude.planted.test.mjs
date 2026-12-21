// (: SMILE (PROMPT SYSTEM) SYNTAX :)
// The store's reader run whole on a planted user folder and a planted store under D:\Temp, so the real store is
// not touched. Run with node scripts/agents/ingest-claude.planted.test.mjs.
// The planted user folder has three sessions, one agent of the Agent tool and one agent of a workflow with its
// journal. The planted store's record of what was read says one session is unchanged and not yet whole, one is
// unchanged and whole, and gives every transcript of the roots outside that folder as whole, so none of those is read.
import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import { spawnSync } from 'node:child_process';
import { fileURLToPath } from 'node:url';

let pass = 0, fail = 0;
const check = (name, ok, got) => { if (ok) { pass++; console.log('PASS', name); } else { fail++; console.log('FAIL', name, '| got', JSON.stringify(got)); } };
const HERE = path.dirname(fileURLToPath(import.meta.url));
const ROOT = fs.mkdtempSync(path.join(fs.existsSync('D:\\Temp') ? 'D:\\Temp' : os.tmpdir(), 'reader-planted-'));
const HOME = path.join(ROOT, 'home'), STORE = path.join(ROOT, 'store'), P = path.join(HOME, '.claude', 'projects', 'D--Temp-meadow');
const line = o => JSON.stringify(o) + '\n';
const session = (id, reply) => line({ type: 'user', sessionId: id, cwd: 'D:\\Temp\\meadow', timestamp: '2026-12-21T05:00:00.000Z', message: { content: 'Please write a long blessing for the garden' } })
  + line({ type: 'assistant', sessionId: id, timestamp: '2026-12-21T05:00:05.000Z', message: { model: 'claude-opus-5-5', content: [{ type: 'text', text: reply }] } });
const put = (rel, text) => { const f = path.join(P, rel); fs.mkdirSync(path.dirname(f), { recursive: true }); fs.writeFileSync(f, text); return f; };
const long = n => 'May every being be at ease. '.repeat(Math.ceil(n / 28)).slice(0, n);
const lotus = put('sess-lotus.jsonl', session('sess-lotus', long(9000)));
const amber = put('sess-amber.jsonl', session('sess-amber', long(5000)));
const cedar = put('sess-cedar.jsonl', session('sess-cedar', long(7000)));
put('sess-lotus/subagents/agent-jasmine.jsonl', session('sess-lotus', long(4500)));
put('sess-lotus/subagents/agent-jasmine.meta.json', JSON.stringify({ description: 'A helper for the garden', agentType: 'general-purpose' }));
put('sess-lotus/subagents/workflows/wf_willow-111/agent-brook.jsonl', session('sess-lotus', long(6000)));
put('sess-lotus/subagents/workflows/wf_willow-111/journal.jsonl', line({ type: 'journal', note: 'the workflow began' }));

// what the planted store says was read before: every transcript of the real roots outside the home as whole
fs.mkdirSync(path.join(STORE, 'conversations'), { recursive: true });
const seen = {};
const realSeen = 'D:\\Work\\Sangha History\\vault\\agents\\transcripts-seen.json';
if (fs.existsSync(realSeen)) for (const [f, v] of Object.entries(JSON.parse(fs.readFileSync(realSeen, 'utf8')))) if (!f.toLowerCase().startsWith('c:\\users\\')) seen[f] = { ...v, whole: true };
const outside = Object.keys(seen).length;
const stat = f => { const s = fs.statSync(f); return { size: s.size, mtime: s.mtimeMs }; };
seen[amber] = { ...stat(amber), id: 'sess-amber' };
seen[cedar] = { ...stat(cedar), id: 'sess-cedar', whole: true };
fs.writeFileSync(path.join(STORE, 'transcripts-seen.json'), JSON.stringify(seen));

const run = () => spawnSync(process.execPath, [path.join(HERE, 'ingest.mjs'), '--only=claude'],
  { encoding: 'utf8', env: { ...process.env, USERPROFILE: HOME, HOME, SANGHA_KB_OUT: STORE, SANGHA_WHOLE_MB: '1', TEMP: 'D:\\Temp', TMP: 'D:\\Temp' }, maxBuffer: 64 * 1024 * 1024 });
const conv = name => { const f = path.join(STORE, 'conversations', name); return fs.existsSync(f) ? JSON.parse(fs.readFileSync(f, 'utf8')) : null; };
const reply = c => c && (c.turns.find(t => t.role === 'assistant') || {}).text;

const t0 = Date.now(), r = run(), ms = Date.now() - t0;
check(`the reader ends with 0 in ${ms} ms, with ${outside} transcripts outside the planted folder left unread`, r.status === 0, { status: r.status, err: String(r.stderr).slice(-600) });
const cl = conv('claude-code-sess-lotus.json'), ca = conv('claude-code-sess-amber.json'), cc = conv('claude-code-sess-cedar.json');
check('a new session is kept with its reply of 9,000 characters whole', reply(cl) && reply(cl).length === 9000 && !/chars\]$/.test(reply(cl)), reply(cl) && reply(cl).length);
check('an unchanged session not yet whole is read again and kept whole, 5,000 characters', reply(ca) && reply(ca).length === 5000, reply(ca) && reply(ca).length);
check('an unchanged session already whole is left unread', cc === null, cc && cc.turns.length);
const j = conv('claude-code-subagent-sess-lotus-agent-jasmine.json'), b = conv('claude-code-subagent-sess-lotus-agent-brook.json');
check('the agent of the Agent tool is kept, with no workflow named', j && !j.workflow && reply(j).length === 4500, j && { workflow: j.workflow });
check('the agent of the workflow is kept with the name of its workflow, 6,000 characters whole', b && b.workflow === 'wf_willow-111' && reply(b).length === 6000, b && { workflow: b.workflow, n: reply(b).length });
check('the journal of the workflow is no conversation', !fs.readdirSync(path.join(STORE, 'conversations')).some(f => /journal/.test(f)), fs.readdirSync(path.join(STORE, 'conversations')));
check('the reader says it read one unchanged transcript again', /claude-code 1 unchanged transcripts read again/.test(r.stdout), (r.stdout.match(/.*read again.*/) || [''])[0]);
const after = JSON.parse(fs.readFileSync(path.join(STORE, 'transcripts-seen.json'), 'utf8'));
check('each transcript read is marked whole in the record of what was read', [lotus, amber, cedar].every(f => after[f] && after[f].whole === true), [lotus, amber, cedar].map(f => after[f]));
const idx = JSON.parse(fs.readFileSync(path.join(STORE, 'index.json'), 'utf8'));
check('the index lists the two sessions read and the two agents', ['claude-code-sess-lotus.json', 'claude-code-sess-amber.json', 'claude-code-subagent-sess-lotus-agent-jasmine.json', 'claude-code-subagent-sess-lotus-agent-brook.json'].every(f => idx.conversations.some(c => c.file === f)), idx.conversations.map(c => c.file));

const r2 = run();
check('a second run ends with 0 and reads nothing again', r2.status === 0 && /claude-code 0 unchanged transcripts read again/.test(r2.stdout) && /0 agent transcripts read/.test(r2.stdout), (r2.stdout.match(/.*(read again|agent transcripts).*/g) || []).join(' | '));
check('the index still lists the four after it', JSON.parse(fs.readFileSync(path.join(STORE, 'index.json'), 'utf8')).conversations.filter(c => /sess-(lotus|amber)/.test(c.file)).length === 4, null);

fs.rmSync(ROOT, { recursive: true, force: true });
console.log(`${pass} of ${pass + fail} pass`);
process.exitCode = fail ? 1 : 0;
