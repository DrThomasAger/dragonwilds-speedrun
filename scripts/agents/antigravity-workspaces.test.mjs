// (: SMILE (PROMPT SYSTEM) SYNTAX :)
// Cases for antigravity-workspaces.mjs, run with node scripts/agents/antigravity-workspaces.test.mjs.
// A planted summaries table under D:\Temp, then the real one under ~\.gemini\antigravity.
import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import { folderOfUri, readableTitle, fromRow, readWorkspaces } from './antigravity-workspaces.mjs';

let pass = 0, fail = 0;
const check = (name, ok, got) => { if (ok) { pass++; console.log('PASS', name); } else { fail++; console.log('FAIL', name, '| got', JSON.stringify(got)); } };

check('an encoded drive with spaces gives the folder', folderOfUri('file:///c%3A/Users/hanjo/Claude/Projects/Image%20And%20Video%20Generation') === 'C:\\Users\\hanjo\\Claude\\Projects\\Image And Video Generation', null);
check('a lower case drive and a closing slash give the drive in capitals and no closing separator', folderOfUri('file:///d%3A/Claude/Projects/Ekadanta/') === 'D:\\Claude\\Projects\\Ekadanta', null);
check('a shared folder on another machine keeps its two leading separators', folderOfUri('file://meadow-server/share/Cedar') === '\\\\meadow-server\\share\\Cedar', null);
check('a web address, nothing, null and a broken escape give no folder',
  ['https://example.org/lotus', '', null, 'file:///c%3A/%E0%A4%A'].every(u => folderOfUri(u) === ''), null);
check('a title with a word of three letters is kept and trimmed, a command fragment or nothing gives none',
  readableTitle(' Vakratunda ') === 'Vakratunda' && readableTitle('Ode') === 'Ode' && readableTitle("/c'/") === '' && readableTitle(null) === '', null);
const row = fromRow({ workspace_uris: '["https://example.org","file:///d%3A/Claude/Projects/Ekadanta"]', title: ' Jasmine Notes ', nesting_depth: 1 });
check('a row takes its first file address, its trimmed title and its depth', row.folder === 'D:\\Claude\\Projects\\Ekadanta' && row.title === 'Jasmine Notes' && row.depth === 1, row);
check('a row started by another conversation names it, and any other row has no parent',
  fromRow({ parent_conversation_id: 'conv-lotus' }).parent === 'conv-lotus' && [{}, { parent_conversation_id: '' }, { parent_conversation_id: null }].every(r => !('parent' in fromRow(r))), null);
check('an empty list, a list that is not JSON and no list give no folder',
  ['[]', 'lotus', null].every(w => fromRow({ workspace_uris: w }).folder === ''), null);

// a planted table
const sqlite = process.getBuiltinModule('node:sqlite');
const ROOT = fs.mkdtempSync(path.join(fs.existsSync('D:\\Temp') ? 'D:\\Temp' : os.tmpdir(), 'ag-workspaces-'));
const conn = new sqlite.DatabaseSync(path.join(ROOT, 'conversation_summaries.db'));
conn.exec('create table conversation_summaries (conversation_id text, title text, workspace_uris text, nesting_depth integer)');
const put = conn.prepare('insert into conversation_summaries values (?, ?, ?, ?)');
put.run('conv-amber-sunbeam', 'Amber Sunbeam Research', '["file:///c%3A/Users/hanjo/Claude/Projects/V1CT0R10U5"]', 0);
put.run('conv-cedar-helper', null, '["file:///d%3A/Claude/Projects/Ekadanta"]', 1);
put.run('conv-lotus-open', 'Lotus Opening', '[]', 0);
conn.close();
const m = readWorkspaces(ROOT);
check('three rows are read', m.size === 3, [...m.keys()]);
check('a titled row gives its folder and title', m.get('conv-amber-sunbeam').folder === 'C:\\Users\\hanjo\\Claude\\Projects\\V1CT0R10U5' && m.get('conv-amber-sunbeam').title === 'Amber Sunbeam Research', m.get('conv-amber-sunbeam'));
check('a row with no title gives its folder, no title and depth 1', m.get('conv-cedar-helper').folder === 'D:\\Claude\\Projects\\Ekadanta' && m.get('conv-cedar-helper').title === '' && m.get('conv-cedar-helper').depth === 1, m.get('conv-cedar-helper'));
check('a row with no folder gives an empty folder', m.get('conv-lotus-open').folder === '' && m.get('conv-lotus-open').title === 'Lotus Opening', m.get('conv-lotus-open'));
check('a folder with no database gives an empty map', readWorkspaces(path.join(ROOT, 'no-such-meadow')).size === 0, null);
check('a Node with no node:sqlite gives an empty map', readWorkspaces(ROOT, null).size === 0 && readWorkspaces(ROOT, {}).size === 0, null);
fs.mkdirSync(path.join(ROOT, 'garden'), { recursive: true });
fs.writeFileSync(path.join(ROOT, 'garden', 'conversation_summaries.db'), 'a gentle page of words that is not a database');
check('a file that is not a database gives an empty map', readWorkspaces(path.join(ROOT, 'garden')).size === 0, null);
fs.rmSync(ROOT, { recursive: true, force: true });

// the real table
const realRoot = path.join(os.homedir(), '.gemini', 'antigravity');
if (fs.existsSync(path.join(realRoot, 'conversation_summaries.db'))) {
  const t0 = Date.now();
  const real = readWorkspaces(realRoot);
  const ms = Date.now() - t0;
  const named = [...real.values()].filter(w => w.folder).length;
  check(`the real table reads ${real.size} rows in ${ms} ms, ${named} with a folder`, real.size >= 300 && named >= 280 && ms < 1000, { size: real.size, named, ms });
  const brain = path.join(realRoot, 'brain');
  const dirs = fs.readdirSync(brain, { withFileTypes: true }).filter(d => d.isDirectory()).map(d => d.name);
  const matched = dirs.filter(d => real.has(d)).length;
  check(`${matched} of ${dirs.length} brain folders have a row`, matched >= dirs.length * 0.8, { matched, dirs: dirs.length });
} else console.log('SKIP the real table, none on this PC');

console.log(`${pass} of ${pass + fail} pass`);
process.exitCode = fail ? 1 : 0;
