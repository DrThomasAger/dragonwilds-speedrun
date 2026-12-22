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
fs.writeFileSync(path.join(log, 'transcript_full.jsonl'), [{ step_index: 0, type: 'USER_INPUT', created_at: T, content: '<USER_REQUEST>\nFollow the brook\n</USER_REQUEST>' }, { step_index: 1, type: 'PLANNER_RESPONSE', created_at: T, content: 'Followed the "silver water" to C:\\meadow\\brook\nwith joy' }].map(r => JSON.stringify(r)).join('\n') + '\n');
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
  // the search text, whose form is in text-store.mjs
  const manifest = path.join(STORE, 'turns-text.manifest.json'), turnFile = path.join(STORE, 'turns-text.turn.tmp'), read = f => fs.readFileSync(f, 'utf8');
  const named = () => JSON.parse(read(manifest)), text = () => path.join(STORE, `turns-text.${named().id}.jsonl`);
  const all = () => read(text()).split('\n').filter(Boolean).length, texts = () => fs.readdirSync(STORE).filter(n => n.endsWith('.jsonl'));
  // the lines that count, each from the bytes the manifest names
  const lines = () => { const m = named(), t = fs.readFileSync(text()); return Object.values(m.files).filter(r => r[3]).map(r => t.toString('utf8', r[2], r[2] + r[3])).sort(); };
  const conv = file => path.join(STORE, 'conversations', file);
  // as the reader does, a conversation file first and the index after it, each index with a time of its own
  const indexFile = path.join(STORE, 'index.json'); let hour = 0; const indexed = () => { const at = new Date(Date.parse(T) + ++hour * 3600000); fs.utimesSync(indexFile, at, at); };
  const put = (file, words) => { fs.writeFileSync(conv(file), words); indexed(); }, gone = file => { fs.unlinkSync(conv(file)); indexed(); };
  const change = (file, words) => { const c = JSON.parse(read(conv(file))); c.turns.push({ role: 'user', t: T, text: words }); put(file, JSON.stringify(c)); };
  const found = search => q => search({ query: q, limit: 50 }).results.map(r => r.id).join(), finds = found(lib.searchConversations), scans = found(lib.searchConversationsScan);
  change('chatgpt-moon.json', 'and a petal'); fs.writeFileSync(path.join(STORE, 'search-text.jsonl'), 'the text of the form before'); fs.writeFileSync(path.join(STORE, 'search-text.manifest.json'), '{}');
  lib.ensureTextStore();
  check('the text is written, and the one of the form before is taken away', texts().length === 1 && !fs.existsSync(path.join(STORE, 'search-text.manifest.json')) && lines().length === rows.length, fs.readdirSync(STORE));
  check('a text that is current is not written again', lib.ensureTextStore().built === false, null);
  { const stat = fs.statSync; let looks = 0; fs.statSync = (p, ...a) => { if (String(p).includes('conversations')) looks++; return stat(p, ...a); };
    const many = f => { looks = 0; f(); return looks; };
    const same = many(() => finds('petal')), after = many(() => { indexed(); finds('petal'); }), then = many(() => finds('petal'));
    check('with the index as it was no conversation file is looked at, and with a new index each is, once', same === 0 && after === rows.length && then === 0, [same, after, then, rows.length]);
    const read = fs.readFileSync; change('chatgpt-moon.json', 'and the clover'); fs.readFileSync = (p, ...a) => { if (String(p).endsWith('chatgpt-moon.json')) throw Object.assign(new Error('open'), { code: 'EBUSY' }); return read(p, ...a); };
    const away = [finds('lotus and petal'), finds('clover')]; fs.readFileSync = read; const back = finds('clover'), looksThen = many(() => finds('clover'));
    check('a conversation that could not be read is read at the next search, with the same index', away[0] === 'moon' && away[1] === '' && back === 'moon' && looksThen === 0, [away, back, looksThen]);
    fs.statSync = stat; }
  { const full = read(conv('chatgpt-moon.json')), c = JSON.parse(full); c.turns.push({ role: 'user', t: T, text: 'and the saffron' }); fs.writeFileSync(conv('chatgpt-moon.json'), JSON.stringify(c));
    const during = finds('saffron'); indexed();
    check('while the reader writes its files the text is that of the index, and the new one comes with the new index', during === '' && finds('saffron') === 'moon', [during, named().index, fs.statSync(indexFile).mtimeMs]); }
  const count = all(); change('chatgpt-moon.json', 'Ünd where does the jasmine grow\nin "spring" 🌸');
  const again = lib.ensureTextStore();
  check('one changed conversation is read, and the lines of the others are taken over', again.built && again.kept === rows.length - 1 && again.files === rows.length, again);
  check('its line is added at the end, and nothing else is written', !again.whole && again.bytes < 2000 && all() === count + 1, [again, count, all()]);
  check('its new words are found', finds('jasmine grow') === 'moon', null);
  const taken = lines(); fs.unlinkSync(manifest); const whole = lib.ensureTextStore();
  check('a text with lines taken over is the same as one written whole, and one text is there', whole.kept === 0 && JSON.stringify(taken) === JSON.stringify(lines()) && texts().length === 1, [taken.length, lines().length, texts()]);
  const old = path.join(STORE, 'turns-text.manifest.2.tmp'), long = new Date(Date.now() - 1e6);
  change('chatgpt-moon.json', 'and the marigold'); fs.writeFileSync(turnFile, 'another program');
  const beside = lib.ensureTextStore();
  check('while another program writes the text, the one there is used', beside.built === false && beside.beingWritten === true && finds('jasmine grow') === 'moon' && read(turnFile) === 'another program', beside);
  fs.utimesSync(turnFile, long, long); fs.writeFileSync(old, 'a line'); fs.utimesSync(old, long, long); lib.ensureTextStore();
  check('the turn and the file of a program that stopped are taken away after ten minutes', finds('marigold') === 'moon' && !fs.existsSync(old) && !fs.existsSync(turnFile), fs.readdirSync(STORE));
  const four = Array.from({ length: 4 }, () => spawn(process.execPath, ['--input-type=module', '-e', `const l = await import(${JSON.stringify(pathToFileURL(path.join(HERE, 'search-lib.mjs')).href)}); console.log(l.searchConversations({ query: 'jasmine grow' }).totalMatched)`], { env }));
  const said = await Promise.all(four.map(p => new Promise(done => { let s = ''; p.stdout.on('data', d => { s += d; }); p.stderr.on('data', d => { s += d; }); p.on('close', c => done(`${c} ${s.trim()}`)); })));
  check('four programs that search at once are each answered', said.every(s => s === '0 1'), said);
  change('chatgpt-moon.json', 'It was 300 \u212aelvin by the \u0130ris, C:\\garden\\pond "sunrise"\ttea'); lib.ensureTextStore();
  for (const q of ['kelvin', 'JASMINE', '\u00fcnd', '\u00dcND', '"spring"', 'c:\\garden\\pond', '\ud83c\udf38', 'marigold jasmine', 'moon', 'flowers', 'garden moon', '"silver water"', 'c:\\meadow\\brook', 'water"', 'a word that is nowhere', 'planner', 'nwith', 'truncatedturns'])
    check(`a search for ${q} finds what reading each conversation finds`, finds(q) === scans(q) && ['a word that is nowhere', 'planner', 'nwith', 'truncatedturns'].includes(q) === (finds(q) === ''), [finds(q), scans(q)]);
  change('claude-code-subagent-bee.json', 'and the wall');
  check('equal results are in the order of the index, also after one of them changed', finds('garden') === scans('garden') && finds('garden').split(',').length > 4, [finds('garden'), scans('garden')]);
  fs.appendFileSync(text(), '{"f":"chatgpt-moon.json","turns":[{"r":"user","x":"hoarfrost"}]}\n{"f":"chatgpt-moon.json","turns":[{"r":"user","x":"half a li'); change('chatgpt-moon.json', 'and the last stamen');
  check('the lines a stopped program left are not read, and are taken away before the next', finds('hoarfrost') === '' && finds('stamen') === 'moon' && !read(text()).includes('half a li') && !read(text()).includes('hoarfrost'), null);
  change('chatgpt-moon.json', 'nectar '.repeat(20000)); lib.ensureTextStore(); const many = all(); change('chatgpt-moon.json', 'and the dew');
  const before = text(), open = fs.openSync(before, 'r'), tidy = lib.ensureTextStore({ spare: 0 });
  check('once enough lines no longer count, the text is written whole without them, also while a program has it open', tidy.built && tidy.whole && all() === rows.length && many > rows.length && finds('dew') === 'moon' && finds('stamen') === 'moon' && text() !== before, [tidy, many, all()]);
  fs.closeSync(open); change('chatgpt-moon.json', 'and the hail'); const m = fs.openSync(manifest, 'r'); lib.ensureTextStore(); fs.closeSync(m);
  check('the manifest is put in place while a program has it open', finds('hail') === 'moon' && texts().length === 1, texts());
  for (const [what, spoil] of Object.entries({ 'that lost its end': () => fs.truncateSync(text(), 200), 'that lost its last bytes': () => fs.truncateSync(text(), named().end - 10), 'of no bytes': () => fs.truncateSync(text(), 0), 'whose last line is empty bytes': () => { const r = Object.values(named().files).sort((x, y) => y[2] - x[2])[0], fd = fs.openSync(text(), 'r+'); fs.writeSync(fd, Buffer.alloc(r[3]), 0, r[3], r[2]); fs.closeSync(fd); }, 'that is gone': () => fs.unlinkSync(text()) })) {
    spoil(); const made = lib.ensureTextStore();
    check(`a text ${what} is made whole from the conversations, with nothing changed since`, made.built && made.whole && lines().length === rows.length && finds('hail') === 'moon' && finds('flowers') === scans('flowers'), made);
  }
  for (const [what, spoil] of Object.entries({ 'of no bytes': t => '', 'with its first half': t => t.slice(0, t.length / 2), 'of empty bytes': t => '\0'.repeat(t.length), 'of another form': () => '{"chatgpt-moon.json":[1,2]}' })) {
    fs.writeFileSync(manifest, spoil(read(manifest)));
    check(`with a manifest ${what} a search answers, and the text is written anew`, finds('hail') === 'moon' && lib.ensureTextStore().built === false && texts().length === 1, texts());
  }
  for (const spare of [1 << 20, 0]) {
    change('chatgpt-moon.json', 'and the ' + (spare ? 'mist' : 'rime')); const full = read(conv('chatgpt-moon.json')); put('chatgpt-moon.json', full.slice(0, full.length / 2)); if (!spare) change('claude-code-lotus.json', 'three '.repeat(20000));
    const half = lib.ensureTextStore({ spare }), next = lib.ensureTextStore({ spare });
    check(`a conversation that is half written keeps its earlier line, ${spare ? 'with a line added' : 'with the text written whole'}`, half.built && !!half.whole === !spare && finds('hail') === 'moon' && next.built === false, [half, next]);
    put('chatgpt-moon.json', full);
    check('and its new words are found once it is whole', finds(spare ? 'mist' : 'rime') === 'moon', null);
  }
  { const full = read(conv('chatgpt-moon.json')); fs.unlinkSync(manifest); put('chatgpt-moon.json', full.slice(0, 200)); const one = lib.ensureTextStore(), two = lib.ensureTextStore();
    check('a conversation that is cut and has no earlier line is left out, and the text is not written at each search', one.built && two.built === false && finds('hail') === '' && scans('hail') === '', [one, two]);
    gone('chatgpt-moon.json'); check('a conversation whose file is gone is not found', finds('hail') === '' && lib.ensureTextStore().built === false, null);
    put('chatgpt-moon.json', full); check('and is found again when it is there', finds('hail') === 'moon', null);
    lib.ensureTextStore(); gone('chatgpt-moon.json'); check('the same when the text has its line', finds('hail') === '' && scans('hail') === '', finds('hail')); put('chatgpt-moon.json', full); lib.ensureTextStore(); }
  { const sync = fs.fsyncSync, was = read(manifest); change('chatgpt-moon.json', 'and the fog');
    fs.fsyncSync = fd => { fs.fsyncSync = sync; sync(fd); fs.writeFileSync(turnFile, 'another program'); };
    const left = lib.ensureTextStore(); fs.fsyncSync = sync;
    check('a program whose turn was taken meanwhile leaves the manifest and the turn as they are', left.beingWritten === true && read(manifest) === was && read(turnFile) === 'another program', left);
    fs.unlinkSync(turnFile); check('and the next one takes its lines away and writes them', finds('fog') === 'moon' && lib.ensureTextStore().built === false, null); }
  { const wr = fs.writeSync; change('chatgpt-moon.json', 'and the thaw'); let err;
    fs.writeSync = () => { throw Object.assign(new Error('no room'), { code: 'ENOSPC' }); };
    const answer = finds('fog'); try { lib.ensureTextStore(); } catch (e) { err = e.code; } fs.writeSync = wr;
    check('with a full drive a search reads the text there is, and the hourly run is told', answer === 'moon' && err === 'ENOSPC' && !fs.existsSync(turnFile), [answer, err]);
    check('and the new words are found once there is room', finds('thaw') === 'moon', null); }
  fs.unlinkSync(text()); fs.unlinkSync(manifest); fs.writeFileSync(turnFile, 'another program');
  check('with no text yet, while another program writes the first, a search still answers', finds('hail') === 'moon' && !fs.existsSync(manifest), null);
  fs.unlinkSync(turnFile); lib.ensureTextStore();
  check('and the text is whole after them, with nothing beside it', lib.ensureTextStore().built === false && lines().length === rows.length && !fs.readdirSync(STORE).some(f => f.endsWith('.tmp')) && texts().length === 1, fs.readdirSync(STORE));
}
{
  const { firstOf, trunc } = await import(pathToFileURL(path.join(HERE, 'lib.mjs')));
  check('a cut leaves each emoji whole', firstOf('a lotus 🪷', 9) === 'a lotus ' && firstOf('a lotus 🪷', 10) === 'a lotus 🪷' && firstOf('garden', 3) === 'gar' && firstOf(null, 3) === '' && trunc('a lotus 🪷 opens', 9) === 'a lotus …[+8 chars]', [firstOf('a lotus 🪷', 9), trunc('a lotus 🪷 opens', 9)]);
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
{
  // the transcripts of this PC beside the store, in one program that searches several times
  const opened = [], whole = fs.readFileSync; fs.readFileSync = (f, ...o) => { opened.push(String(f)); return whole(f, ...o); };
  const finds = q => lib.searchConversations({ query: q, limit: 10 }).results.map(r => `${r.source} ${r.id}`).join();
  const brain = id => path.join(PLACE, '.gemini', 'antigravity', 'brain', id, '.system_generated', 'logs', 'transcript.jsonl'), pi = name => path.join(PLACE, '.pi', 'agent', 'sessions', 'garden', `${name}.jsonl`);
  const lines = (f, rows) => { fs.mkdirSync(path.dirname(f), { recursive: true }); fs.appendFileSync(f, rows.map(r => JSON.stringify(r)).join('\n') + '\n'); };
  const prompt = text => ({ type: 'USER_INPUT', created_at: T, content: `<USER_REQUEST>\n${text}\n</USER_REQUEST>` }), said = text => ({ type: 'message', timestamp: T, message: { role: 'user', content: text } });
  lines(brain('lotus'), [prompt('The heron is on the lotus')]); lines(pi('2026_one'), [{ type: 'session', id: 'moon', cwd: 'Garden' }, said('The heron is on the moon')]);
  check('a transcript whose session the store has is left to the store, and is not opened', finds('heron') === '' && !opened.some(f => f.endsWith('2026_one.jsonl') || f.includes('lotus\\.system') || f.includes('lotus/.system')), [finds('heron'), opened.slice(-6)]);
  lines(brain('willow'), [prompt('The heron is on the willow')]); lines(pi('2026_two'), [{ type: 'session', id: 'fern', cwd: 'Garden' }, said('The heron is on the fern')]);
  check('one begun after the first search of a program is found by the next', finds('heron') === 'antigravity willow,pi-session fern', finds('heron'));
  opened.length = 0; finds('heron');
  check('and is opened once for as long as it stays as it is', !opened.some(f => f.endsWith('2026_two.jsonl') || f.includes('willow')), opened);
  lines(brain('willow'), [prompt('The kingfisher came too')]); lines(pi('2026_two'), [said('A kingfisher there as well')]);
  check('a transcript that grew is read again', finds('kingfisher') === 'antigravity willow,pi-session fern' && lib.getConversation('fern').turns.length === 2 && lib.getConversation('willow').turns.length === 2, finds('kingfisher'));
  lines(pi('no first line of a session'), [said('The heron rests')]);
  check('a Pi file without a session line has its own name as its id', finds('heron rests') === 'pi-session no first line of a session', finds('heron rests'));
  fs.readFileSync = whole;
}
fs.rmSync(ROOT, { recursive: true, force: true });
console.log(`${pass} of ${pass + fail} pass`);
process.exit(fail ? 1 : 0);
