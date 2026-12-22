// (: SMILE (PROMPT SYSTEM) SYNTAX :)
// What an AI reads of the store, by the search library, the smile command and the history server, on a planted store
// under D:\\Temp.
//   node scripts/agents/store-readers.test.mjs
import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import { spawn, spawnSync } from 'node:child_process';
import { fileURLToPath, pathToFileURL } from 'node:url';

let pass = 0, fail = 0;
const check = (name, ok, got) => { if (ok) { pass++; console.log('PASS', name); } else { fail++; console.log('FAIL', name, '| got', JSON.stringify(got)?.slice(0, 600)); } };
const HERE = path.dirname(fileURLToPath(import.meta.url));
const ROOT = fs.mkdtempSync(path.join(fs.existsSync('D:\\Temp') ? 'D:\\Temp' : os.tmpdir(), 'store-readers-'));
const STORE = path.join(ROOT, 'store'), PLACE = path.join(ROOT, 'user');
fs.mkdirSync(path.join(STORE, 'conversations'), { recursive: true }); fs.mkdirSync(PLACE, { recursive: true });
const T = '2026-12-03T05:00:00.000Z', LONG = 'petal '.repeat(1000);
const rows = [];
const keep = (source, id, turns, extra = {}, meta = {}) => {
  const file = `${source}-${id}.json`;
  fs.writeFileSync(path.join(STORE, 'conversations', file), JSON.stringify({ source, id, title: `${id} of the garden`, project: 'Garden', model: extra.model || null, started: T, ended: T, turns }));
  rows.push({ file, source, id, title: `${id} of the garden`, started: T, ended: T, project: 'Garden', turns: turns.length, roles: {}, ...meta });
};
const turn = (role, text, name) => ({ role, t: T, text, ...(name ? { name } : {}) });
keep('claude-web', 'rose', [turn('attachment', LONG, 'petals.txt'), turn('user', 'Read the file'), turn('assistant', 'Read'), turn('tool', 'web_fetch: a page'), turn('tool_error', 'the page is resting')], { model: 'claude.ai' });
keep('claude-code-subagent', 'bee', [turn('agent', 'Count the flowers'), turn('system', 'a notice'), turn('assistant', 'Eleven')], { model: 'opus' });
keep('instance-messages', 'river', [turn('agent', 'The brook is full', 'Bodhi Coder to all, garden'), turn('user', 'Lovely', 'Hanjo, written down by Iban One')]);
keep('chatgpt', 'moon', [turn('user', 'Name a flowr', 'edited'), turn('user', 'Name a flower'), turn('assistant', 'A lotus')], { model: 'gpt' });
keep('claude-code', 'lotus', [turn('user', 'one'), turn('assistant', 'two')]);
keep('claude-code-harvest', 'lotus', [turn('user', 'one')], {}, { copyOf: 'claude-code-lotus.json' });
keep('claude-web', 'pond', [turn('user', 'How deep is the pond'), { ...turn('assistant', ''), thinking: 'I look at the lilies' }, turn('user', 'Carry on'), { ...turn('assistant', 'Two metres'), thinking: 'The lilies root at two metres' }], { model: 'claude.ai' });
fs.writeFileSync(path.join(STORE, 'index.json'), JSON.stringify({ generated: T, total: rows.length, copies: 1, bySource: {}, conversations: rows }));
// an Antigravity conversation of this PC that is not in the index yet, whose messages are
const log = path.join(PLACE, '.gemini', 'antigravity', 'brain', 'river', '.system_generated', 'logs'); fs.mkdirSync(log, { recursive: true });
fs.writeFileSync(path.join(log, 'transcript_full.jsonl'), [{ step_index: 0, type: 'USER_INPUT', created_at: T, content: '<USER_REQUEST>\nFollow the brook\n</USER_REQUEST>' }, { step_index: 1, type: 'PLANNER_RESPONSE', created_at: T, content: 'Followed' }].map(r => JSON.stringify(r)).join('\n') + '\n');
const env = { ...process.env, SANGHA_KB_OUT: STORE, USERPROFILE: PLACE, HOME: PLACE, TEMP: ROOT, TMP: ROOT, SANGHA_TEXT_CACHE: path.join(ROOT, 'text') };
Object.assign(process.env, env);

const lib = await import(pathToFileURL(path.join(HERE, 'search-lib.mjs')));
check('the library reads the planted store', lib.resolveKbDir() === STORE, lib.resolveKbDir());
{
  const s = lib.getStats();
  check('a conversation is counted once and its further copy beside it', s.secondCopies === 1 && s.totalConversations === rows.length, [s.totalConversations, s.secondCopies]); // one copy less, one Antigravity session more
  check('a session of this PC is found when only its messages are in the index', lib.searchConversations({ query: 'Follow the brook', limit: 10 }).results.some(r => r.source === 'antigravity' && r.id === 'river'), lib.searchConversations({ query: 'Follow the brook', limit: 10 }));
}
{
  const whole = lib.getConversation('rose'), short = lib.getConversation('rose', { fileCharacters: 2000 });
  check('an attached file is whole for a program that reads the chat', whole.turns[0].text === LONG && !('characters' in whole.turns[0]), null);
  check('and with a number of characters it has that many, its length and where the whole is', short.turns[0].text.startsWith(LONG.slice(0, 2000) + '\n[') && short.turns[0].characters === LONG.length && short.turns[0].text.includes('claude-web-rose.json'), short.turns[0].text.slice(1990));
  const last = lib.getConversation('rose', { lastTurns: 2 });
  check('the last turns of a chat are given in their order, with how many come before', last.turns.map(t => t.role).join() === 'tool,tool_error' && last.truncatedTurns === 3 && lib.getConversation('rose', { maxTurns: 2 }).truncatedTurns === 3 && whole.truncatedTurns === 0, last);
  check('every other turn stays as it is', JSON.stringify(short.turns.slice(1)) === JSON.stringify(whole.turns.slice(1)), null);
  check('a session opened by its id is its own entry', lib.getConversation('lotus').source === 'claude-code' && lib.getConversation('claude-code-harvest-lotus').source === 'claude-code-harvest', lib.getConversation('lotus').source);
}
{
  const said = (id, o) => lib.continueConversation(id, o).split('\n').slice(2).filter(Boolean).map(l => l.replace(/^\[\d\d:\d\d\] /, ''));
  const rose = said('rose', { fileCharacters: 20 });
  check('a continued chat names the attached file, the person and the model', rose[0].startsWith('Attached file petals.txt: petal petal') && rose.includes('Hanjo: Read the file') && rose.includes('claude.ai: Read'), rose);
  check('and leaves out tools and their errors', !rose.join().includes('resting') && !rose.join().includes('web_fetch'), rose);
  check('a task another agent gave has that agent as its writer', said('bee').join('|') === 'The agent that gave the task: Count the flowers|opus: Eleven', said('bee'));
  check('messages between instances have the writer each one names', said('instance-messages-river').join('|') === 'Bodhi Coder to all, garden: The brook is full|Hanjo, written down by Iban One: Lovely', said('instance-messages-river'));
  check('a reply that has thinking and no words is left out of a continued chat', said('pond').join('|') === 'Hanjo: How deep is the pond|Hanjo: Carry on|claude.ai: Two metres', said('pond'));
  const all = lib.getConversation('pond').turns, words = lib.getConversation('pond', { thinking: false }).turns;
  check('a program reads the thinking beside its turn', all[3].thinking === 'The lilies root at two metres' && all[1].thinking === 'I look at the lilies' && !('thinkingCharacters' in all[3]), all);
  check('or its number of characters alone', !words.some(t => 'thinking' in t) && words[3].thinkingCharacters === 29 && words[1].thinkingCharacters === 20 && !('thinkingCharacters' in words[0]) && words[3].text === 'Two metres', words);
  const printed = (...a) => spawnSync(process.execPath, [path.join(HERE, 'smile-cli.mjs'), 'chat', 'pond', ...a], { env, encoding: 'utf8' }).stdout || '';
  check('the smile command names how much thinking there is, and prints it with --thinking', printed().includes('29 characters of thinking') && !printed().includes('root at two') && printed('--thinking').includes('The lilies root at two metres') && printed().includes('this reply has no words'), printed());
  check('a wording that was edited is left out', said('moon').join('|') === 'Hanjo: Name a flower|gpt: A lotus', said('moon'));
}
{
  // the search text, taken over line by line where a conversation is as it was
  const text = path.join(STORE, 'search-text.jsonl'), manifest = path.join(STORE, 'search-text.manifest.json');
  // of several lines of one conversation the last is the one that counts
  const lines = () => [...new Map(fs.readFileSync(text, 'utf8').split('\n').filter(Boolean).map(l => [JSON.parse(l).f, l])).values()].sort();
  const all = () => fs.readFileSync(text, 'utf8').split('\n').filter(Boolean).length;
  const change = (file, words) => { const f = path.join(STORE, 'conversations', file), c = JSON.parse(fs.readFileSync(f, 'utf8')); c.turns.push({ role: 'user', t: T, text: words }); fs.writeFileSync(f, JSON.stringify(c)); };
  lib.ensureTextStore();
  check('a text that is current is not written again', lib.ensureTextStore().built === false, null);
  change('chatgpt-moon.json', 'Ünd where does the jasmine grow\nin "spring" 🌸');
  const again = lib.ensureTextStore();
  check('one changed conversation is read, and the lines of the others are taken over', again.built && again.kept === rows.length - 1 && again.files === rows.length, again);
  check('its line is added at the end, and nothing else is written', !again.whole && again.bytes < 2000 && all() === rows.length + 1, [again, all()]);
  check('its new words are found', lib.searchConversations({ query: 'jasmine grow', limit: 5 }).results.map(r => r.id).join() === 'moon', null);
  const taken = lines(); fs.unlinkSync(text); fs.unlinkSync(manifest); const whole = lib.ensureTextStore();
  check('a text with lines taken over is the same as one written whole', whole.kept === 0 && JSON.stringify(taken) === JSON.stringify(lines()), [taken.length, lines().length]);
  change('chatgpt-moon.json', 'and the marigold'); fs.writeFileSync(text + '.turn.tmp', ''); fs.writeFileSync(text + '.2.tmp', 'a line'); fs.utimesSync(text + '.2.tmp', new Date(Date.now() - 1e6), new Date(Date.now() - 1e6));
  const beside = lib.ensureTextStore();
  check('while another program writes the text, the one there is used', beside.built === false && beside.beingWritten === true && lib.searchConversations({ query: 'jasmine grow', limit: 5 }).totalMatched === 1, beside);
  check('a file a stopped program left is taken away', !fs.existsSync(text + '.2.tmp') && fs.existsSync(text + '.turn.tmp'), null);
  fs.unlinkSync(text + '.turn.tmp');
  const four = Array.from({ length: 4 }, () => spawn(process.execPath, ['--input-type=module', '-e', `const l = await import(${JSON.stringify(pathToFileURL(path.join(HERE, 'search-lib.mjs')).href)}); console.log(l.searchConversations({ query: 'jasmine grow' }).totalMatched)`], { env }));
  const said = await Promise.all(four.map(p => new Promise(done => { let s = ''; p.stdout.on('data', d => { s += d; }); p.stderr.on('data', d => { s += d; }); p.on('close', c => done(`${c} ${s.trim()}`)); })));
  check('four programs that search at once are each answered', said.every(s => s === '0 1'), said);
  const finds = q => lib.searchConversations({ query: q, limit: 50 }).results.map(r => r.id).join(), scans = q => lib.searchConversationsScan({ query: q, limit: 50 }).results.map(r => r.id).join();
  change('chatgpt-moon.json', 'It was 300 \u212aelvin by the \u0130ris, C:\\garden\\pond "sunrise"\ttea'); lib.ensureTextStore();
  for (const q of ['kelvin', 'JASMINE', '\u00fcnd', '\u00dcND', '"spring"', 'c:\\garden\\pond', '\ud83c\udf38', 'marigold jasmine', 'moon', 'flowers', 'garden moon', 'a word that is nowhere'])
    check(`a search for ${q} finds what reading each conversation finds`, finds(q) === scans(q) && (q === 'a word that is nowhere') === (finds(q) === ''), [finds(q), scans(q)]);
  fs.appendFileSync(text, '{"f":"chatgpt-moon.json","turns":[{"r":"user","x":"half a li'); change('chatgpt-moon.json', 'and the last stamen');
  const after = lib.ensureTextStore();
  check('a line a stopped program left is taken away before the next', after.built && !after.whole && finds('stamen') === 'moon' && !fs.readFileSync(text, 'utf8').includes('half a li'), after);
  change('chatgpt-moon.json', 'nectar '.repeat(20000)); lib.ensureTextStore(); const many = all(); change('chatgpt-moon.json', 'and the dew'); const tidy = lib.ensureTextStore({ spare: 0 });
  check('once enough lines no longer count, the text is written whole without them', tidy.built && tidy.whole && all() === rows.length && many > rows.length && finds('dew') === 'moon' && finds('stamen') === 'moon', [tidy, many, all()]);
  fs.writeFileSync(manifest, JSON.stringify(Object.fromEntries(Object.entries(JSON.parse(fs.readFileSync(manifest, 'utf8'))).map(([k, m]) => [k, m.slice(0, 2)])))); { const l = lines().find(x => x.startsWith('{"f":"chatgpt-moon.json"')); fs.writeFileSync(text, '{"f":"claude-code-rose.json","turns":[{"r":"user","x":"an earlier line"}]}\n'.replace('claude-code-rose.json', JSON.parse(lines().find(x => x !== l)).f) + fs.readFileSync(text, 'utf8')); } change('chatgpt-moon.json', 'and the hail');
  const older = lib.ensureTextStore();
  check('a manifest of the earlier form is taken over, with its lines', older.built && older.whole && older.kept === rows.length - 1 && finds('hail') === 'moon' && all() === rows.length && !fs.readFileSync(text, 'utf8').includes('an earlier line'), older);
  fs.truncateSync(text, 200); change('chatgpt-moon.json', 'and the rain'); const cut = lib.ensureTextStore();
  check('a text that lost its end is made whole from the conversations', cut.built && lines().length === rows.length && finds('rain') === 'moon' && finds('flowers') === scans('flowers'), cut);
  fs.unlinkSync(text); fs.unlinkSync(manifest); fs.writeFileSync(text + '.turn.tmp', '');
  check('with no text yet, while another program writes the first, a search still answers', finds('rain') === 'moon' && !fs.existsSync(text), null);
  fs.unlinkSync(text + '.turn.tmp'); lib.ensureTextStore();
  check('and the text is whole after them, with nothing beside it', lib.ensureTextStore().built === false && lines().length === rows.length && !fs.readdirSync(STORE).some(f => f.endsWith('.tmp')), fs.readdirSync(STORE));
}
check('the sync starts one reader, wherever this folder is', path.basename(lib.INGEST_SCRIPT) === 'ingest.mjs', lib.INGEST_SCRIPT);
{
  const cli = (...a) => spawnSync(process.execPath, [path.join(HERE, 'smile-cli.mjs'), ...a], { env, encoding: 'utf8' });
  const chat = cli('chat', 'rose');
  check('smile chat shows the name of a file beside its role, and the file in short', /--- ATTACHMENT petals\.txt \[/.test(chat.stdout) && chat.stdout.length < 4000, [chat.stdout.slice(0, 300), chat.stderr.slice(0, 300)]);
  check('smile chat --whole-files gives all of it', cli('chat', 'rose', '--whole-files').stdout.includes(LONG.trim()), null);
  check('smile chat --last gives the last turns as JSON', JSON.parse(cli('chat', 'rose', '--last=1', '--json').stdout || '{}').turns?.[0].text === 'the page is resting', null);
  check('smile stats counts the further copies beside the conversations', /Total conversations : \d+, and 1 further copies/.test(cli('stats').stdout), cli('stats').stdout.slice(0, 300));
}
{
  const asked = [{ id: 1, method: 'initialize', params: { protocolVersion: '2025-06-18' } }, { method: 'notifications/initialized' }, { id: 2, method: 'tools/list' }, { id: 3, method: 'tools/call', params: { name: 'conversation_stats', arguments: {} } },
    { id: 4, method: 'tools/call', params: { name: 'search_conversations', arguments: { query: 'flowers' } } }, { id: 5, method: 'tools/call', params: { name: 'get_conversation', arguments: { id: 'rose' } } },
    { id: 6, method: 'tools/call', params: { name: 'get_conversation', arguments: { id: 'rose', wholeFiles: true } } }, { id: 7, method: 'tools/call', params: { name: 'continue_conversation', arguments: { id: 'bee' } } },
    { id: 8, method: 'tools/call', params: { name: 'get_conversation', arguments: { id: 'a chat of no name' } } }, { id: 9, method: 'a method of another day' }];
  const server = spawn(process.execPath, [path.join(HERE, 'mcp-server.mjs')], { env, stdio: ['pipe', 'pipe', 'pipe'] });
  let text = '', err = ''; server.stdout.on('data', d => { text += d; }); server.stderr.on('data', d => { err += d; });
  server.stdin.end(asked.map(m => JSON.stringify({ jsonrpc: '2.0', ...m })).join('\n') + '\n');
  await new Promise(done => server.on('close', done));
  const said = new Map(text.split('\n').filter(Boolean).map(l => JSON.parse(l)).map(m => [m.id, m]));
  const of = id => said.get(id)?.result?.content?.[0]?.text || '';
  check('the history server says who it is, in the version the program speaks', said.get(1)?.result.serverInfo.name === 'sangha-history' && said.get(1).result.protocolVersion === '2025-06-18' && said.get(1).jsonrpc === '2.0', [said.get(1), err.slice(0, 300)]);
  check('and lists its tools, each with what it takes', said.get(2)?.result.tools.length >= 10 && said.get(2).result.tools.every(t => t.name && t.description && t.inputSchema?.type === 'object'), said.get(2)?.result.tools.map(t => t.name));
  check('it gives the counts of the store', JSON.parse(of(3) || '{}').secondCopies === 1, of(3).slice(0, 200));
  check('it finds a conversation by its words', JSON.parse(of(4) || '{}').results?.some(r => r.id === 'bee'), of(4).slice(0, 300));
  check('it gives an attached file in short, and whole when wanted', of(5).length < 6000 && of(6).length > LONG.length, [of(5).length, of(6).length]);
  check('it continues a chat with its writers', of(7).includes('The agent that gave the task: Count the flowers'), of(7).slice(0, 300));
  check('a chat that is not there and a method it does not have are answered', said.get(8)?.result.isError === true && said.get(9)?.error?.code === -32601, [said.get(8), said.get(9)]);
}
fs.rmSync(ROOT, { recursive: true, force: true });
console.log(`${pass} of ${pass + fail} pass`);
process.exit(fail ? 1 : 0);
