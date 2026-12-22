// (: SMILE (PROMPT SYSTEM) SYNTAX :)
// The store's reader run whole on a planted user folder and a planted store under D:\Temp, so the real store
// stays as it is. Run with node scripts/agents/ingest-claude.planted.test.mjs.
// The planted user folder has three sessions, one agent of the Agent tool and one agent of a workflow with its
// journal. Four more sessions have an agent's transcript beside them, or a second transcript of another name, as the
// harvest backup keeps them. The planted store's record of what was read says one session is unchanged and not yet whole, one is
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

// transcripts as the harvest backup keeps them, an agent beside its session, and a session carried on in a second file
const turns = (id, n, from, agent) => Array.from({ length: n }, (_, i) => line({ type: i % 2 ? 'assistant' : 'user', sessionId: id, ...(agent ? { isSidechain: true, agentId: agent } : {}),
  timestamp: new Date(Date.parse('2026-12-20T06:00:00.000Z') + i * 60000).toISOString(), message: i % 2 ? { model: 'claude-opus-5-5', content: [{ type: 'text', text: `${from} reply ${i}` }] } : { content: `${from} asks ${i}` } })).join('');
const maple = put('sess-maple.jsonl', turns('sess-maple', 4, 'maple')), robin = put('agent-robin.jsonl', turns('sess-maple', 10, 'robin', 'robin'));
const fern = put('sess-fern.jsonl', turns('sess-fern', 4, 'fern')), wren = put('agent-wren.jsonl', turns('sess-fern', 8, 'wren', 'wren'));
const birch = put('sess-birch.jsonl', turns('sess-birch', 4, 'birch')), later = put('sess-later.jsonl', turns('sess-birch', 4, 'birch') + turns('sess-later', 12, 'later').split('\n').slice(4).join('\n'));
// one session with a transcript in two project folders, the second one shorter
const olive = put('sess-olive.jsonl', turns('sess-olive', 8, 'olive')), oliveCopy = put('../D--Temp-orchard/sess-olive.jsonl', turns('sess-olive', 4, 'olive'));

// what the planted store says was read before: every transcript of the real roots outside the home as whole
fs.mkdirSync(path.join(STORE, 'conversations'), { recursive: true });
const seen = {};
const realSeen = 'D:\\Work\\Sangha History\\vault\\agents\\transcripts-seen.json';
if (fs.existsSync(realSeen)) for (const [f, v] of Object.entries(JSON.parse(fs.readFileSync(realSeen, 'utf8')))) if (!f.toLowerCase().startsWith('c:\\users\\')) seen[f] = { ...v, whole: true, id: path.win32.basename(f, '.jsonl'), ...(path.win32.basename(f).startsWith('agent-') ? { agent: true } : {}) };
const outside = Object.keys(seen).length;
const stat = f => { const s = fs.statSync(f); return { size: s.size, mtime: s.mtimeMs }; };
seen[amber] = { ...stat(amber), id: 'sess-amber' };
seen[cedar] = { ...stat(cedar), id: 'sess-cedar', whole: true };
// maple was read as the reader did until 2026-12-22, the agent's ten turns as the session's conversation, and robin has its own copy
for (const [f, id] of [[maple, 'sess-maple'], [robin, 'sess-maple'], [birch, 'sess-birch'], [later, 'sess-birch'], [olive, 'sess-olive'], [oliveCopy, 'sess-olive']]) seen[f] = { ...stat(f), id, whole: true };
const planted = (file, id, n, from) => { const c = { id, source: 'claude-code', title: from, turns: Array.from({ length: n }, (_, i) => ({ role: i % 2 ? 'assistant' : 'user', text: `${from} turn ${i}` })) };
  fs.writeFileSync(path.join(STORE, 'conversations', file), JSON.stringify(c)); return { file, id, source: 'claude-code', title: from, turns: n }; };
const rows = [planted('claude-code-sess-maple.json', 'sess-maple', 10, 'robin'), planted('claude-code-subagent-sess-maple-agent-robin.json', 'sess-maple-agent-robin', 10, 'robin kept before'),
  planted('claude-code-sess-birch.json', 'sess-birch', 12, 'later'), planted('claude-code-sess-olive.json', 'sess-olive', 8, 'olive')];
fs.writeFileSync(path.join(STORE, 'index.json'), JSON.stringify({ conversations: rows }));
fs.writeFileSync(path.join(STORE, 'transcripts-seen.json'), JSON.stringify(seen));

const run = (only = 'claude') => spawnSync(process.execPath, [path.join(HERE, 'ingest.mjs'), `--only=${only}`],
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

// each session's conversation is its own, and each agent beside it is an agent's
const said = c => c && c.turns.map(t => t.text).join(' ');
const cm = conv('claude-code-sess-maple.json'), cf = conv('claude-code-sess-fern.json'), cb = conv('claude-code-sess-birch.json');
check('a session that had an agent\'s ten turns has its own four again', cm && cm.turns.length === 4 && /maple reply/.test(said(cm)) && !/robin/.test(said(cm)), cm && said(cm).slice(0, 90));
check('the agent already in the store under its own name is left as it is', /robin kept before/.test(said(conv('claude-code-subagent-sess-maple-agent-robin.json'))), null);
const w = conv('claude-code-subagent-sess-fern-agent-wren.json');
check('a new agent beside its session is kept under the session\'s name and its own, with its parent', w && w.turns.length === 8 && w.parent === 'claude-code-sess-fern', w && { n: w.turns.length, parent: w.parent });
check('the session beside a longer agent has its own four turns', cf && cf.turns.length === 4 && /fern reply/.test(said(cf)), cf && said(cf).slice(0, 90));
check('a session that another was carried on from has its own four turns', cb && cb.turns.length === 4 && !/later/.test(said(cb)), cb && said(cb).slice(0, 90));
const cl2 = conv('claude-code-sess-later.json');
check('the session carried on from it has its twelve turns under its own id, the first four among them', cl2 && cl2.turns.length === 12 && /birch asks 0/.test(said(cl2)) && /later reply 11/.test(said(cl2)), cl2 && said(cl2).slice(0, 90));
check('the record says which transcripts are an agent\'s', after[robin]?.agent === true && after[wren]?.agent === true && !after[maple]?.agent, [after[robin], after[wren], after[maple]]);

// the shorter of a session's two transcripts grows by one turn, and the store has the longer one still
fs.appendFileSync(oliveCopy, turns('sess-olive', 5, 'olive').split('\n').slice(4).join('\n'));
const r2 = run();
check('a shorter transcript that grew leaves the longer conversation in the store', conv('claude-code-sess-olive.json').turns.length === 8, conv('claude-code-sess-olive.json').turns.length);
check('a second run ends with 0 and reads nothing again', r2.status === 0 && /claude-code 0 unchanged transcripts read again/.test(r2.stdout) && /0 agent transcripts read/.test(r2.stdout), (r2.stdout.match(/.*(read again|agent transcripts).*/g) || []).join(' | '));
check('the index still lists the four after it', JSON.parse(fs.readFileSync(path.join(STORE, 'index.json'), 'utf8')).conversations.filter(c => /sess-(lotus|amber)/.test(c.file)).length === 4, null);

// a session that began in one file and went on in another, the later one longer
const evening = s => s.replaceAll('2026-12-20T06', '2026-12-20T18');
const dawn = put('../D--Temp-orchard/sess-willow.jsonl', turns('sess-willow', 4, 'dawn')), dusk = put('sess-willow.jsonl', evening(turns('sess-willow', 10, 'dusk')));
run();
const w0 = conv('claude-code-sess-willow.json');
// both are in the record of what was read from here on, and the first one grows by a turn
fs.appendFileSync(dawn, turns('sess-willow', 5, 'dawn').split('\n').slice(4).join('\n'));
const r4 = run(), w1 = conv('claude-code-sess-willow.json');
check('the turns of the first transcript are joined to the longer second one, in the order of their times', r4.status === 0 && w1.turns.length === 15 && /^dawn asks 0/.test(w1.turns[0].text) && /dusk reply 9/.test(w1.turns[14].text), { was: w0 && w0.turns.length, now: w1.turns.length, err: String(r4.stderr).slice(-300) });
check('its start is the first transcript\'s start and its other fields stay', w1.started === '2026-12-20T06:00:00.000Z' && w1.ended === '2026-12-20T18:09:00.000Z' && Object.keys(w0).every(k => k in w1), [w1.started, w1.ended]);
fs.appendFileSync(dusk, evening(turns('sess-willow', 11, 'dusk')).split('\n').slice(10).join('\n'));
run();
check('when the longer one grows, the turns of the first are joined again', conv('claude-code-sess-willow.json').turns.length === 16, conv('claude-code-sess-willow.json').turns.length);
check('the index has one row for it, of sixteen turns', JSON.stringify(JSON.parse(fs.readFileSync(path.join(STORE, 'index.json'), 'utf8')).conversations.filter(c => c.id === 'sess-willow').map(c => c.turns)) === '[16]', null);

// four harvests, one the store has in part beside its session, one it has only the session of, one with neither, and
// one whose dialogue file has fewer turns than the store
const harvest = (label, id, said) => { const d = path.join(HOME, 'Claude', 'Projects', 'Smile', 'Instance Harvest', 'harvests', label); fs.mkdirSync(d, { recursive: true });
  fs.writeFileSync(path.join(d, 'source.json'), JSON.stringify({ session_id: id, label, project: 'meadow', started: '2026-12-20T06:00:00.000Z' }));
  fs.writeFileSync(path.join(d, 'dialogue.md'), '# The dialogue\n' + said.map(([ask, answer], i) => `\n## Statement ${i + 1} (prompt, 2026-12-20T06:0${i}:00.000Z)\n${ask}\n\n### The instance's spoken reply after statement ${i + 1}\n${answer}\n`).join('')); };
harvest('meadow-maple', 'sess-maple', [['maple asks for a blessing', long(9000)]]);
harvest('meadow-fern', 'sess-fern', [['fern asks for a blessing', long(5000)]]);
harvest('meadow-iris', 'sess-iris', [['iris asks for a blessing', long(6000)]]);
harvest('meadow-birch', 'sess-birch', [['birch asks for a blessing', 'a short one']]);
const before = JSON.parse(fs.readFileSync(path.join(STORE, 'index.json'), 'utf8'));
before.conversations.push(...['maple', 'birch'].map(n => ({ ...planted(`claude-code-harvest-sess-${n}.json`, `sess-${n}`, n === 'maple' ? 2 : 6, `${n} in part`), source: 'claude-code-harvest' })));
fs.writeFileSync(path.join(STORE, 'index.json'), JSON.stringify(before));
const r3 = run('claude,harvests'), hm = conv('claude-code-harvest-sess-maple.json'), hi = conv('claude-code-harvest-sess-iris.json');
check('a harvest the store had in part is whole again, 9,000 characters', r3.status === 0 && hm && hm.turns.length === 2 && reply(hm).length === 9000, { status: r3.status, err: String(r3.stderr).slice(-400), n: hm && reply(hm).length });
check('its session keeps its own four turns beside it', conv('claude-code-sess-maple.json').turns.length === 4, conv('claude-code-sess-maple.json').turns.length);
check('a harvest whose session alone is in the store gets no second conversation', conv('claude-code-harvest-sess-fern.json') === null, null);
check('a harvest with no session in the store is kept whole', hi && reply(hi).length === 6000, hi && reply(hi).length);
check('a harvest with fewer turns than the store has leaves the store as it is', conv('claude-code-harvest-sess-birch.json').turns.length === 6, conv('claude-code-harvest-sess-birch.json').turns.length);
const rows3 = JSON.parse(fs.readFileSync(path.join(STORE, 'index.json'), 'utf8')).conversations.filter(c => c.source === 'claude-code-harvest').map(c => c.id).sort();
check('the index has the three harvests, one row each', JSON.stringify(rows3) === JSON.stringify(['sess-birch', 'sess-iris', 'sess-maple']), rows3);

const listed = () => JSON.parse(fs.readFileSync(path.join(STORE, 'index.json'), 'utf8'));
const entry = f => listed().conversations.find(c => c.file === f);
check('a harvest beside its session names the session, and the session names it', entry('claude-code-harvest-sess-maple.json')?.copyOf === 'claude-code-sess-maple.json' && entry('claude-code-sess-maple.json')?.copies?.[0]?.source === 'claude-code-harvest', [entry('claude-code-harvest-sess-maple.json'), entry('claude-code-sess-maple.json')]);
check('a harvest with more turns than its session, and one with no session, are listed as themselves', !entry('claude-code-harvest-sess-birch.json')?.copyOf && !entry('claude-code-harvest-sess-iris.json')?.copyOf && listed().copies === listed().conversations.filter(c => c.copyOf).length, listed().copies);

// words typed again in one session, words queued and then delivered, and the same record met twice
const typed = (time, text, o = {}) => ({ type: 'user', sessionId: 'sess-poppy', uuid: `u${time}`, timestamp: `2026-12-21T${time}:00.000Z`, message: { content: text }, ...o });
const queued = (time, text) => ({ type: 'attachment', sessionId: 'sess-poppy', uuid: `q${time}`, timestamp: `2026-12-21T${time}:00.000Z`, attachment: { type: 'queued_command', prompt: text } });
const poppy = [typed('05:00', 'continue'), typed('05:01', 'continue'), typed('05:01', 'continue'), typed('06:30', 'continue'), queued('07:00', 'Name a flower'), typed('07:02', 'Name a flower'), typed('08:00', 'Name a flower'),
  typed('08:01', '<command-name>/C-auto</command-name>'), typed('08:30', '<command-name>/C-auto</command-name>'), typed('08:31', [{ type: 'text', text: 'continue' }])];
put('sess-poppy.jsonl', poppy.map(line).join(''));
run();
const cp = conv('claude-code-sess-poppy.json');
check('each time the same words were typed is a turn', cp?.turns.filter(t => t.text === 'continue').map(t => t.t.slice(11, 16)).join() === '05:00,05:01,06:30,08:31', cp?.turns);
check('words queued and then delivered are one turn, and typed again later another', cp?.turns.filter(t => t.text === 'Name a flower').map(t => t.t.slice(11, 16)).join() === '07:00,08:00', cp?.turns);
check('a command given twice is two turns', cp?.turns.filter(t => t.text === '[CMD] /C-auto').length === 2, cp?.turns);

fs.rmSync(ROOT, { recursive: true, force: true });
console.log(`${pass} of ${pass + fail} pass`);
process.exitCode = fail ? 1 : 0;
