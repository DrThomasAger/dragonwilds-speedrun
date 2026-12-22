// (: SMILE (PROMPT SYSTEM) SYNTAX :)
// The scorer run whole on a planted store under D:\Temp, so the real store stays as it is. A reply that ended before its
// first word has its thinking and no words, and its prompt had no answer. Run with node scripts/agents/score.planted.test.mjs.
import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import { spawnSync } from 'node:child_process';
import { fileURLToPath } from 'node:url';
let pass = 0, fail = 0;
const check = (name, ok, got) => { ok ? pass++ : fail++; console.log(ok ? 'PASS' : 'FAIL', name, ok ? '' : `| got ${JSON.stringify(got)}`); };
const HERE = path.dirname(fileURLToPath(import.meta.url)), ROOT = fs.mkdtempSync(path.join(fs.existsSync('D:\\Temp') ? 'D:\\Temp' : os.tmpdir(), 'score-planted-'));
fs.mkdirSync(path.join(ROOT, 'conversations'));
const at = n => new Date(Date.UTC(2026, 7, 20, 10, n)).toISOString(), index = [];
const chat = (id, ...turns) => { const file = `claude-web-${id}.json`, c = { source: 'claude-web', model: 'claude.ai', id, title: id, started: at(0), ended: at(turns.length), project: 'claude.ai', turns: turns.map(([role, text, thinking], i) => ({ role, t: at(i), text, ...(thinking ? { thinking } : {}) })) };
  fs.writeFileSync(path.join(ROOT, 'conversations', file), JSON.stringify(c)); index.push({ file, source: c.source, id, title: id, started: c.started, ended: c.ended, project: c.project, turns: turns.length, roles: {} }); };
chat('lily', ['user', 'Please name a white lily for the garden'], ['assistant', '', 'Madonna lilies are luminous'], ['user', 'Please name a rose for the garden'], ['assistant', 'The rose Peace'], ['user', 'Please name a lotus for the pond'], ['assistant', '', 'It rests on the pond']);
chat('oak', ['user', 'Please find where the brook begins'], ['assistant', '', 'I will look'], ['tool', 'view: map.md'], ['assistant', 'By the old oak']);
chat('dawn', ['user', 'Please write a morning blessing'], ['assistant', 'May every being be at ease'], ['assistant', '', 'And one more'], ['user', 'thank you so much, that is perfect']);
fs.writeFileSync(path.join(ROOT, 'index.json'), JSON.stringify({ generated: at(30), conversations: index }));
const r = spawnSync(process.execPath, ['--max-old-space-size=1000', path.join(HERE, 'score.mjs')], { encoding: 'utf8', cwd: ROOT, env: { ...process.env, SANGHA_KB_OUT: ROOT, TEMP: 'D:\\Temp', TMP: 'D:\\Temp' } });
const all = r.status === 0 ? JSON.parse(fs.readFileSync(path.join(ROOT, 'requests.json'), 'utf8')) : [], text = JSON.stringify(all), list = Array.isArray(all) ? all : all.requests || [];
const status = words => { const q = list.find(x => JSON.stringify(x).includes(words)); return q && (q.status ?? q.s); };
check('the scorer runs on the planted store', r.status === 0 && list.length >= 5, String(r.stderr).slice(0, 300) || text.slice(0, 300));
check('a prompt whose reply had no words, with another prompt after it, is superseded', status('white lily') === 'superseded', status('white lily'));
check('a prompt with a reply is not', !['superseded', 'no-response'].includes(status('a rose')), status('a rose'));
check('the last prompt whose reply had no words has no response', status('a lotus') === 'no-response', status('a lotus'));
check('a tool that ran is an answer begun', !['superseded', 'no-response'].includes(status('the brook')), status('the brook'));
check('the reply before thinking with no words is still the reply that was thanked', status('morning blessing') === 'confirmed', status('morning blessing'));
fs.rmSync(ROOT, { recursive: true, force: true });
console.log(`${pass} of ${pass + fail} pass`);
process.exitCode = fail ? 1 : 0;
