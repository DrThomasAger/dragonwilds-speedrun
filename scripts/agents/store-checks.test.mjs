// A planted store beside its rows, equal in every check, and then with one difference of each kind. node store-checks.test.mjs
import fs from 'node:fs'; import path from 'node:path'; import { spawnSync } from 'node:child_process'; import { fileURLToPath } from 'node:url';
const here = path.dirname(fileURLToPath(import.meta.url)), dir = fs.mkdtempSync(path.join(fs.existsSync('D:/Temp') ? 'D:/Temp' : (process.env.TEMP || '/tmp'), 'store-checks-'));
let good = 0, all = 0; const is = (name, ok, more = '') => { all++; if (ok) good++; console.log(ok ? 'pass' : 'FAIL', name, ok ? '' : more); };
const say = (role, text, more = {}) => ({ role, t: '2026-12-22T10:00:00.000Z', text, ...more });
const planted = () => ({
  rows: [
    { source: 'claude-code', id: 'rose', file: 'claude-code-rose.json', turns: 2, roles: { user: 1, assistant: 1 } },
    { source: 'claude-code-harvest', id: 'rose', file: 'claude-code-harvest-rose.json', turns: 1, roles: { user: 1 }, copyOf: 'claude-code-rose.json' },
    { source: 'kimi', id: 'lily', file: 'kimi-lily.json', turns: 1, roles: { attachment: 1 } }],
  turns: { 'claude-code-rose.json': [say('user', 'plant a rose'), say('assistant', '', { thinking: 'where the sun is' })], 'claude-code-harvest-rose.json': [say('user', 'plant  a rose')], 'kimi-lily.json': [say('attachment', '', { name: 'lily.png' })] },
  seen: { 'a.jsonl': { reading: 3 }, 'b.jsonl': { reading: 3 } } });
function run(change = () => {}) {
  const p = planted(); change(p); fs.rmSync(dir, { recursive: true, force: true }); fs.mkdirSync(path.join(dir, 'conversations'), { recursive: true });
  for (const [f, turns] of Object.entries(p.turns)) fs.writeFileSync(path.join(dir, 'conversations', f), JSON.stringify({ turns }));
  fs.writeFileSync(path.join(dir, 'index.json'), JSON.stringify({ generated: '2026-12-22T10:30:00.000Z', conversations: p.rows })); fs.writeFileSync(path.join(dir, 'transcripts-seen.json'), JSON.stringify(p.seen));
  const r = spawnSync(process.execPath, [path.join(here, 'store-checks.mjs')], { encoding: 'utf8', env: { ...process.env, SANGHA_STORE: dir, SANGHA_CHECKS_OUT: '' } });
  return { code: r.status, out: r.stdout + r.stderr, found: JSON.parse(fs.readFileSync(path.join(dir, 'store-checks.json'), 'utf8')) };
}
const e = run(); is('a store equal to its files passes each check', e.code === 0 && e.found.checks.length === 9 && e.found.checks.every(c => c.equal && c.differ === 0), e.out);
is('what it found has its time, the store it read and the rows', Date.parse(e.found.at) > 0 && e.found.store === '2026-12-22T10:30:00.000Z' && e.found.rows === 3, JSON.stringify(e.found).slice(0, 300));
is('no half written file stays', !fs.readdirSync(dir).some(f => f.endsWith('.writing')));
const one = (name, change) => { const r = run(change), off = r.found.checks.filter(c => !c.equal); is('one difference is found, ' + name, r.code === 1 && off.length === 1 && off[0].name === name && off[0].differ === 1, JSON.stringify(off) + r.out.slice(0, 600)); };
one('every row has its file', p => { delete p.turns['kimi-lily.json']; });
one('one id once in a source', p => { p.rows.push({ ...p.rows[2] }); });
one('the row counts the turns of its file', p => { p.rows[0].turns = 3; });
one('the row counts each role of its file', p => { p.rows[0].roles = { user: 2, assistant: 1 }; });
one('a turn in part is shorter than its whole', p => { p.turns['claude-code-rose.json'][0] = say('user', 'plant a rose', { whole: 5, kept: 5 }); });
one('a turn has words, thinking or a file', p => { p.turns['claude-code-rose.json'][1] = say('assistant', '  '); });
one('a copy names a session that is there', p => { p.rows[1].copyOf = 'claude-code-iris.json'; });
one('a copy names the session itself', p => { p.rows[0].copyOf = 'kimi-lily.json'; p.turns['kimi-lily.json'].push(say('user', 'plant a rose')); p.rows[2].turns = 2; p.rows[2].roles = { attachment: 1, user: 1 }; });
one('every transcript was read the newest way', p => { p.seen['a.jsonl'].reading = 2; });
fs.rmSync(dir, { recursive: true, force: true }); console.log(`${good} of ${all} pass`); process.exitCode = good === all ? 0 : 1;
