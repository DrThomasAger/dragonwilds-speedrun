// (: SMILE (PROMPT SYSTEM) SYNTAX :)
// Replies read from an Antigravity database, on planted databases and then beside every transcript on this PC, with no
// word of them printed.  node scripts/agents/antigravity-databases.test.mjs
import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import { DatabaseSync } from 'node:sqlite';
import { fieldsOf, replyOf, timeOf, repliesOnlyIn } from './antigravity-databases.mjs';
let pass = 0, fail = 0;
const check = (name, ok, got) => { ok ? pass++ : fail++; console.log(ok ? 'PASS' : 'FAIL', name, ok ? '' : `| got ${JSON.stringify(got)?.slice(0, 400)}`); };
const varint = n => { const o = []; let v = BigInt(n); do { o.push(Number(v & 127n) | (v > 127n ? 128 : 0)); v >>= 7n; } while (v); return Buffer.from(o); };
const field = (n, v) => typeof v === 'number' ? Buffer.concat([varint(n << 3), varint(v)]) : Buffer.concat([varint(n << 3 | 2), varint(Buffer.byteLength(v)), Buffer.from(v)]);
const call = (name, args) => field(7, Buffer.concat([field(1, 'call-1'), field(2, name), field(3, args)]));
const payload = (text, ...calls) => Buffer.concat([field(1, 15), field(20, Buffer.concat([...(text ? [field(1, text)] : []), ...calls]))]);
const at = field(1, Buffer.concat([field(1, 1795000000), field(2, 500)]));
const long = 'May every being be at ease 🪷. '.repeat(1200);

check('a long reply with characters above ASCII is read whole', replyOf(payload(long)).content === long, null);
check('a reply\'s tool calls have their names and arguments', JSON.stringify(replyOf(payload('', call('read_file', '{"Path":"D:/garden.smile"}'), call('search_web', '{"query":"lotus"}'))).tool_calls) === '[{"name":"read_file","args":{"Path":"D:/garden.smile"}},{"name":"search_web","args":{"query":"lotus"}}]', null);
check('arguments that are not JSON leave the call with its name', replyOf(payload('', call('read_file', 'open'))).tool_calls[0].name === 'read_file', null);
check('bytes that are no message give no fields, and a payload with no reply gives none', fieldsOf(Buffer.from([255])) === null && replyOf(Buffer.from([255])) === null && replyOf(Buffer.alloc(0)) === null, null);
check('the time of a step is read from its metadata', timeOf(at) === new Date(1795000000000).toISOString() && timeOf(null) === null && timeOf(Buffer.alloc(0)) === null, timeOf(at));

const ROOT = fs.mkdtempSync(path.join(fs.existsSync('D:\\Temp') ? 'D:\\Temp' : os.tmpdir(), 'antigravity-planted-')), file = path.join(ROOT, 'a garden with # and %20.db');
const db = new DatabaseSync(file); db.exec('create table steps (idx integer primary key, step_type integer, metadata blob, step_payload blob)');
const put = db.prepare('insert into steps values (?, ?, ?, ?)');
put.run(0, 14, at, payload('his prompt')); put.run(1, 15, at, payload('a reply both have')); put.run(2, 15, at, payload('a reply the database has')); put.run(3, 15, at, payload('')); put.run(4, 15, null, payload('', call('read_file', '{}'))); put.run(5, 15, at, null); db.close();
const only = repliesOnlyIn(file, new Set([0, 1]));
check('a reply that only the database has is a row of the transcript\'s form', JSON.stringify(only[0]) === JSON.stringify({ step_index: 2, type: 'PLANNER_RESPONSE', created_at: new Date(1795000000000).toISOString(), content: 'a reply the database has', tool_calls: [] }), only[0]);
check('an empty reply and one with no payload are passed over, and a reply of tool calls alone is kept', only.map(r => r.step_index).join() === '2,4', only.map(r => r.step_index));
check('a file that is not there, one that is no database, and a PC with no SQLite give none', repliesOnlyIn(path.join(ROOT, 'none.db'), new Set()).length === 0 && (fs.writeFileSync(path.join(ROOT, 'text.db'), 'a kind note'), repliesOnlyIn(path.join(ROOT, 'text.db'), new Set()).length === 0) && repliesOnlyIn(file, new Set(), null).length === 0, null);
check('reading leaves the folder as it was', fs.readdirSync(ROOT).length === 2, fs.readdirSync(ROOT));
fs.rmSync(ROOT, { recursive: true, force: true });

const A = path.join(os.homedir(), '.gemini', 'antigravity'), dbs = fs.existsSync(path.join(A, 'conversations')) ? fs.readdirSync(path.join(A, 'conversations')).filter(f => f.endsWith('.db')) : [];
let same = 0, other = 0, alone = 0; const t0 = Date.now();
for (const f of dbs) {
  const log = path.join(A, 'brain', f.slice(0, -3), '.system_generated', 'logs', 'transcript_full.jsonl'); if (!fs.existsSync(log)) continue;
  const rows = new Map(); for (const l of fs.readFileSync(log, 'utf8').split('\n')) try { const r = JSON.parse(l); if (r.type === 'PLANNER_RESPONSE') rows.set(r.step_index, r); } catch {}
  for (const r of repliesOnlyIn(path.join(A, 'conversations', f), new Set())) { const x = rows.get(r.step_index); if (!x) alone++; else if ((x.content || '').trim() === r.content.trim() && String(x.created_at).slice(0, 19) === r.created_at?.slice(0, 19)) same++; else other++; }
}
check('every reply that both have is the same text at the same second', other === 0, { same, other });
console.log(dbs.length, 'databases,', same, 'replies the same in both,', alone, 'in the database alone,', Date.now() - t0, 'ms');
console.log(`${pass} of ${pass + fail} pass`);
process.exitCode = fail ? 1 : 0;
