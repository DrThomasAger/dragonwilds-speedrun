// (: SMILE (PROMPT SYSTEM) SYNTAX :)
// Cases for chatgpt-exports.mjs, run with node scripts/agents/chatgpt-exports.test.mjs.
// Planted exports under D:\Temp, one of them a zip made here with the tar of Windows.
import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import { spawnSync } from 'node:child_process';
import { findExports, exportFiles, accountName, unchanged, asSeen, wholeLength, keepTheFuller, zipsWithoutFolder, withQuietTurns, storedTurnsThatAreSo, spoken } from './chatgpt-exports.mjs';

let pass = 0, fail = 0;
const check = (name, ok, got) => { if (ok) { pass++; console.log('PASS', name); } else { fail++; console.log('FAIL', name, '| got', JSON.stringify(got)); } };
const ROOT = fs.mkdtempSync(path.join(fs.existsSync('D:\\Temp') ? 'D:\\Temp' : os.tmpdir(), 'chatgpt-exports-'));
const put = (rel, text) => { const f = path.join(ROOT, rel); fs.mkdirSync(path.dirname(f), { recursive: true }); fs.writeFileSync(f, text); return f; };
const name = (c, date = '2026-08-24-18-48-06') => `${c.repeat(64)}-${date}-1111222233334444`;
const [lotus, amber, cedar, willow] = [name('a'), name('b'), name('c'), name('d')];

put(`Downloads/Private/Archive/${lotus}/conversations-000.json`, '[]');
put(`Downloads/Private/Archive/${lotus}/conversations-001.json`, '[1]');
put(`Downloads/Private/Archive/${lotus}/codex.json`, '[]');
put(`Downloads/Private/Archive/${lotus}/user.json`, '{"email":"sunbeam@example.org"}');
put(`Downloads/Private/Archive/${lotus}/chat.html`, 'a page');
put(`Downloads/Private/Archive/${lotus}.zip`, 'the zip of an unpacked export');
put(`Downloads/${amber}/readme.txt`, 'an unpacked folder with no conversations');
put(`Downloads/Private/${cedar}/conversations.json`, '[2]');
put(`Downloads/Second/${cedar}/conversations.json`, '[3]');
put('Downloads/Garden/conversations.json', '[4]');
put(`Downloads/one/two/three/four/${willow}/conversations.json`, '[5]');
put('Downloads/23SHBvi4bnaHHZf1Xl4MrSigoRH2-1796378263594.zip', 'another service');
put('packing/conversations.json', JSON.stringify([{ id: 'meadow', title: 'A caf\u00e9 by the brook \u2026' }]));
put('packing/user.json', '{"email":"brook@example.org"}');
const TAR = path.join(process.env.SystemRoot || 'C:\\Windows', 'System32', 'tar.exe');
const zipAt = path.join(ROOT, 'Downloads', `${amber} (1).zip`);
const made = spawnSync(TAR, ['-a', '-cf', zipAt, '-C', path.join(ROOT, 'packing'), 'conversations.json', 'user.json'], { encoding: 'utf8' });
check('the planted zip was made', made.status === 0, made.stderr);

const D = path.join(ROOT, 'Downloads'), found = findExports([D, path.join(ROOT, 'no such place')]);
const at = found.map(e => (e.zip ? 'zip ' : 'folder ') + path.relative(D, e.at)).sort();
check('an unpacked export is found two folders down, by its own name', at.includes(`folder Private\\Archive\\${lotus}`), at);
check('the zip beside its unpacked folder is left out', !at.some(x => x.includes(`${lotus}.zip`)), at);
check('a zip is read when the folder of its name has no conversations, its copy number apart', at.includes(`zip ${amber} (1).zip`), at);
check('an export in two folders is read once', at.filter(x => x.includes(cedar)).length === 1, at);
check('a folder with another name, another service\'s zip and one five folders down are left out', at.length === 3, at);
check('one more level of folders finds it', findExports([D], 4).length === 4, findExports([D], 4).length);
check('a place that does not exist gives nothing', findExports([path.join(ROOT, 'quiet')]).length === 0, null);

const L = exportFiles(found.find(e => e.at.includes(lotus))), Z = exportFiles(found.find(e => e.zip));
check('the conversation parts, codex.json and user.json of a folder are given, and no page', L.map(f => f.name).sort().join() === 'codex.json,conversations-000.json,conversations-001.json,user.json', L.map(f => f.name));
check('the files of a zip are given by name', Z.map(f => f.name).sort().join() === 'conversations.json,user.json', Z.map(f => f.name));
check('a file inside a zip reads with its accents whole', JSON.parse(Z.find(f => f.name === 'conversations.json').text())[0].title === 'A caf\u00e9 by the brook \u2026', null);
check('the account is the part of its address before the @', accountName(L) === 'sunbeam' && accountName(Z) === 'brook' && accountName([]) === null, [accountName(L), accountName(Z)]);

const seen = JSON.parse(JSON.stringify(asSeen(L, 2)));
check('files as they were are unchanged', unchanged(L, seen, 2) === true, null);
check('a new way of reading reads them again', unchanged(L, seen, 3) === false, null);
check('a file with another size is read again', unchanged(L.map((f, i) => i ? f : { ...f, size: f.size + 1 }), seen, 2) === false, null);
check('one file more is read again', unchanged([...L, ...Z], seen, 2) === false, null);
check('nothing seen before, or no file at all, is not unchanged', unchanged(L, undefined, 2) === false && unchanged([], seen, 2) === false, null);

const long = 'May every being be at ease. '.repeat(200).slice(0, 5533), cut = long.slice(0, 4000) + '\u2026[+1533 chars]';
check('the whole length of a turn kept in part', wholeLength(cut) === 5533, wholeLength(cut));
check('a whole turn, a short one and no text have none', [long, 'hello', '', null, long.slice(0, 4000)].every(t => wholeLength(t) === null), null);
const user = text => ({ role: 'user', text }), reply = text => ({ role: 'assistant', text });
check('an export with as many turns is taken as it is', keepTheFuller([user(cut)], [user(long)]).from === 'export', null);
check('no copy in the store takes the export', keepTheFuller(null, [user(long)]).from === 'export', null);
const kept = keepTheFuller([user(cut), reply('a later reply'), user('and one more')], [user(long)]);
check('a copy with more turns stays, and its turn kept in part is written whole', kept.from === 'store' && kept.turns.length === 3 && kept.turns[0].text === long && kept.filled === 1, { from: kept.from, filled: kept.filled });
const newer = keepTheFuller([user(cut), reply('as edited later')], [user(long), reply('as it was then')], true);
check('a newer copy with as many turns stays, and its turn kept in part is written whole', newer.from === 'store' && newer.turns[0].text === long && newer.turns[1].text === 'as edited later', { from: newer.from, filled: newer.filled });
const other = keepTheFuller([user(cut), reply('one')], [reply(long)]);
check('a turn of another role fills nothing', other.filled === 0 && other.turns[0].text === cut, other.filled);

put('older/sunbeam@example.org/2023-11-12_latest/conversations.json', '[]'); put('older/sunbeam@example.org/2023-11-12_latest.zip', 'beside its folder'); put('older/sunbeam@example.org/2023-09-24_has_1.zip', 'alone'); put('older/a/b/c/too deep.zip', 'four down');
check('an older zip without its folder beside it is found', zipsWithoutFolder(path.join(ROOT, 'older')).map(e => path.basename(e.at)).join() === '2023-09-24_has_1.zip', zipsWithoutFolder(path.join(ROOT, 'older')));
const tt = (role, t, text) => ({ role, t, text }), names = r => r.turns.map(t => t.text).join();
const both = [tt('user', 1, 'a'), tt('assistant', 3, 'b')];
check('a tool turn is put between the turns it was between', names(withQuietTurns(both, [both[0], tt('tool', 2, 'x'), both[1]])) === 'a,x,b', null);
check('two of them keep their order', names(withQuietTurns(both, [both[0], tt('tool', 2, 'x'), tt('tool_error', 2, 'y'), both[1], tt('tool', 4, 'z')])) === 'a,x,y,b,z', null);
check('instructions before the first turn come first', names(withQuietTurns(both, [tt('system', 0, 'i'), both[0]])) === 'i,a,b', null);
check('one both have is there once', withQuietTurns([both[0], tt('tool', 2, 'x'), both[1]], [both[0], tt('tool', 2, 'x'), both[1]]).added === 0, null);
check('a prompt or reply of the earlier copy alone is left, since it can be of a branch edited later', names(withQuietTurns(both, [both[0], tt('assistant', 2, 'an earlier reply'), tt('user', 2.5, 'an earlier prompt'), both[1]])) === 'a,b', null);
check('a reply whose text was written another way still marks the place', names(withQuietTurns(both, [both[0], tt('assistant', 3, 'b, written another way'), tt('tool', 4, 'z')])) === 'a,b,z', null);
const was = (t, text) => ({ role: 'user', t, text, name: 'edited' });
check('an earlier wording of a prompt is put where it was', names(withQuietTurns(both, [both[0], was(2, 'an earlier wording'), both[1]])) === 'a,an earlier wording,b', null);
check('one that is the visible prompt of the other copy is there once', withQuietTurns(both, [was(1, 'a'), both[1]]).added === 0, null);
check('prompts and replies are counted without tools, instructions and earlier wordings', spoken([...both, was(2, 'w'), tt('tool', 2, 'x'), tt('system', 0, 'i')]) === 2, null);
check('a copy with more lines of tools alone does not stay', keepTheFuller([...both, tt('tool', 2, 'x'), tt('tool_error', 2, 'y')], both).from === 'export', null);
const call = 'dalle.text2im: ' + 'a lotus pond at dawn, '.repeat(40);
{ const k = keepTheFuller([...both, tt('user', 5, 'c'), tt('tool', 4, call.slice(0, 316))], [...both, tt('tool', 4, call)]);
  check('a tool call kept to its first 300 characters is written whole', k.from === 'store' && k.turns[3].text === call && k.filled === 1, k.filled); }
{ const k = keepTheFuller([...both, tt('user', 5, 'c'), tt('tool', 4, call.slice(0, 316))], [...both, tt('tool', 6, call)]);
  check('a call of another time fills nothing', k.filled === 0, k.filled); }
{ const ran = new Set(['2|a list with the word error in it']), left = storedTurnsThatAreSo([tt('system', 0, '[custom instructions] '), tt('system', 0, '[custom instructions] Write in full'), tt('tool_error', 2, 'a list with the word error in it'), tt('tool_error', 3, 'NameError'), both[0]], ran);
  check('instructions without words and an error of a tool that ran well are left out of a stored copy', left.map(t => t.text).join() === '[custom instructions] Write in full,NameError,a', left.map(t => t.text)); }
check('no earlier turns change nothing', withQuietTurns(both, []).turns.length === 2, null);

const t0 = performance.now(), real = findExports(['D:\\Users\\hanjo\\Downloads', 'D:\\Downloads']), ms = Math.round(performance.now() - t0);
console.log('on this PC', real.length, 'exports in', ms, 'ms', real.map(e => (e.zip ? 'zip ' : 'folder ') + path.basename(e.at).slice(0, 8) + ' in ' + path.dirname(e.at)));
check('each export found on this PC has its conversations', real.every(e => exportFiles(e).some(f => /^conversations/.test(f.name))), real.length);
fs.rmSync(ROOT, { recursive: true, force: true });
console.log(`${pass} of ${pass + fail} pass`);
process.exitCode = fail ? 1 : 0;
