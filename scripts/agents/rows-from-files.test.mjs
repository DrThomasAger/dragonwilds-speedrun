// (: SMILE (PROMPT SYSTEM) SYNTAX :)
// The rows made from conversation files, checked alone and then through the whole reader on a planted store whose index is
// gone. The real store stays as it is. Run with node scripts/agents/rows-from-files.test.mjs
import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import { spawnSync } from 'node:child_process';
import { fileURLToPath } from 'node:url';
import { rowOfFile, missingRows } from './rows-from-files.mjs';

let pass = 0, fail = 0;
const check = (name, ok, got) => { if (ok) { pass++; console.log('PASS', name); } else { fail++; console.log('FAIL', name, '| got', JSON.stringify(got)); } };
const same = (a, b) => JSON.stringify(a) === JSON.stringify(b);
const ROOT = fs.mkdtempSync(path.join(fs.existsSync('D:\\Temp') ? 'D:\\Temp' : os.tmpdir(), 'rows-from-files-'));
const STORE = path.join(ROOT, 'store'), CONV = path.join(STORE, 'conversations'), USER = path.join(ROOT, 'user');
fs.mkdirSync(CONV, { recursive: true }); fs.mkdirSync(USER, { recursive: true });
const plant = (f, c) => fs.writeFileSync(path.join(CONV, f), JSON.stringify(c));
const lotus = { source: 'kimi', model: 'kimi', id: 'lotus', title: 'A lotus pond', started: null, ended: null, project: 'kimi', downloaded: '2026-11-22T08:00:00.000Z', turns: [{ role: 'user', t: null, text: 'How deep is a lotus pond' }, { role: 'assistant', t: null, text: 'About a metre.' }] };
const agent = id => ({ source: 'claude-code-subagent', model: null, id, title: 'Count the lilies', started: '2026-12-01T00:00:00.000Z', ended: '2026-12-01T00:00:04.000Z', project: 'pond', parent: 'claude-code-s1', turns: [{ role: 'agent', t: null, text: 'Count the lilies' }] });

check('a file gives the row it would have had', same(rowOfFile('kimi-lotus.json', lotus), { file: 'kimi-lotus.json', source: 'kimi', model: 'kimi', id: 'lotus', title: 'A lotus pond', started: null, ended: null, project: 'kimi', turns: 2, roles: { user: 1, assistant: 1 }, downloaded: '2026-11-22T08:00:00.000Z' }), rowOfFile('kimi-lotus.json', lotus));
check('an agent keeps the name of its session', rowOfFile('a.json', agent('x')).parent === 'claude-code-s1', null);
check('a file with no list of turns gives no row', rowOfFile('b.json', { source: 'kimi', id: 'b' }) === null, null);

plant('kimi-lotus.json', lotus);
plant('claude-code-subagent-s1-agent-a11.json', agent('s1-agent-a11'));
plant('claude-code-subagent-s2-agent-a11.json', agent('s2-agent-a11'));
plant('claude-code-subagent-agent-a11.json', agent('agent-a11'));
fs.writeFileSync(path.join(CONV, 'half.json'), '{"source":');
let m = missingRows(CONV, []);
check('every file without a row is given one, an agent under each of its sessions and not under its name alone', same(m.rows.map(r => r.file).sort(), ['claude-code-subagent-s1-agent-a11.json', 'claude-code-subagent-s2-agent-a11.json', 'kimi-lotus.json']), m.rows.map(r => r.file));
check('a file that is no conversation is named and left', same(m.unread, ['half.json']), m.unread);
check('with every row there none is made', missingRows(CONV, [{ file: 'kimi-lotus.json' }, { file: 'claude-code-subagent-s1-agent-a11.json' }, { file: 'claude-code-subagent-s2-agent-a11.json' }, { file: 'half.json' }]).rows.length === 0, null);

// the whole reader, on a store with conversations and no index
fs.rmSync(path.join(CONV, 'half.json'));
const HERE = path.dirname(fileURLToPath(import.meta.url));
const run = () => spawnSync(process.execPath, [path.join(HERE, 'ingest.mjs'), '--only=smile'], { encoding: 'utf8', env: { ...process.env, USERPROFILE: USER, HOME: USER, SANGHA_KB_OUT: STORE, SANGHA_RECEIPTS: path.join(ROOT, 'none'), TEMP: 'D:\\Temp', TMP: 'D:\\Temp' }, maxBuffer: 64 * 1024 * 1024 });
let r = run(); const index = () => JSON.parse(fs.readFileSync(path.join(STORE, 'index.json'), 'utf8'));
check('a run that finds no index gives every conversation its row', r.status === 0 && index().total === 3 && index().bySource.kimi === 1, { status: r.status, err: r.stderr.slice(0, 300), out: r.stdout.slice(-300) });
r = run();
check('the next run makes no row again', r.status === 0 && index().total === 3 && !/rows made from their files/.test(r.stdout), r.stdout.slice(-300));

fs.rmSync(ROOT, { recursive: true, force: true });
console.log(`${pass} of ${pass + fail} pass`);
process.exitCode = fail ? 1 : 0;
