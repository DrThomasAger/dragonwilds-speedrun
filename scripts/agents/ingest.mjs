// Agent Observatory ingest: find every AI/agent conversation, normalise it, write
// data/kb/agents/conversations/<source>-<id>.json + index.json + sources.json + memory.json + harvests.json.
// Read-only on all sources. Usage: node scripts/agents/ingest.mjs [--only=claude,harvests,chatgpt,...]
import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import crypto from 'node:crypto';
import { StringDecoder } from 'node:string_decoder';
import {
  OUT, CONV_DIR, SCRATCH, HOME, CLAUDE_READING, ensureDirs, writeJSON, readJSON, exists, iso, trunc, saveConversation, safeId, firstOf,
} from './lib.mjs';
import { ensureTextStore } from './search-lib.mjs';
import { readAgainWhole } from './read-again-whole.mjs';
import { readWorkspaces } from './antigravity-workspaces.mjs';
import { subagentFiles } from './claude-subagent-files.mjs';
import { withTurnsOf, asRead } from './two-transcripts.mjs';
import { repliesOnlyIn } from './antigravity-databases.mjs';
import { CHATGPT_FILE, findExports, exportFiles, accountName, unchanged, asSeen, keepTheFuller, zipsWithoutFolder, withQuietTurns, storedTurnsThatAreSo } from './chatgpt-exports.mjs';
import * as programs from './program-chats.mjs';
import * as more from './more-programs.mjs';
import { typedAgain, sentAgain } from './typed-again.mjs';
import { typedQueue, withoutPasteTags } from './typed-queue.mjs';
import { THROUGH_A_PROGRAM, throughAProgram, isSummary } from './through-a-program.mjs';
import { nameCopies } from './one-session.mjs';
import { besideItsTurn } from './thinking.mjs';
import { missingRows, mendRows } from './rows-from-files.mjs';

const only = (process.argv.find(a => a.startsWith('--only=')) || '').slice(7).split(',').filter(Boolean);
const want = s => !only.length || only.includes(s);
ensureDirs();

// ---------------------------------------------------------------- the run's own record and limits
// Each run appends one line to runs.jsonl beside the index, with its seconds, processor seconds, free memory,
// what it read again, what it carried to the next run and whether it was skipped.
const RUN = { start: new Date().toISOString(), t0: Date.now(), cpu0: process.cpuUsage(), only, pid: process.pid };
const RUNS_LOG = process.env.SANGHA_RUNS_LOG || path.join(OUT, 'runs.jsonl');
const runLine = extra => {
  const c = process.cpuUsage(RUN.cpu0), { t0, cpu0, ...rest } = RUN;
  try {
    fs.appendFileSync(RUNS_LOG, JSON.stringify({ ...rest, seconds: Math.round((Date.now() - t0) / 100) / 10,
      cpuSeconds: Math.round((c.user + c.system) / 1e5) / 10, freeMB: Math.round(os.freemem() / 1048576), ...extra }) + '\n');
  } catch {}
};
// One run at a time. The scheduled task already ignores a start while it runs. A run started by hand while
// another reads the same store writes that it was skipped and ends. A lock whose run has ended, or that is
// older than two hours, is taken over.
const LOCK = path.join(OUT, 'ingest.lock');
const running = pid => { try { process.kill(pid, 0); return true; } catch (e) { return e.code === 'EPERM'; } };
{
  let found = null; try { found = JSON.parse(fs.readFileSync(LOCK, 'utf8')); } catch {}
  const young = found && Date.now() - Date.parse(found.started) < 2 * 3600000;
  if (found && found.pid !== process.pid && young && running(found.pid)) {
    console.log('[ingest]', 'skipped, a run started at', found.started, 'by pid', found.pid, 'is still reading this store');
    runLine({ skipped: true, lockOf: found });
    process.exit(0);
  }
  if (found) { console.log('[ingest]', 'took over the lock of a run that has ended, started', found.started, 'by pid', found.pid); RUN.tookOver = found; }
  fs.writeFileSync(LOCK, JSON.stringify({ pid: process.pid, started: RUN.start }));
  process.on('exit', () => { try { if (JSON.parse(fs.readFileSync(LOCK, 'utf8')).pid === process.pid) fs.unlinkSync(LOCK); } catch {} });
}
// The scheduled task runs below normal priority, which on a busy PC gives it little processor time, as on
// 2026-12-21 at 06.33 when a pass of 4 seconds took over 40 minutes. The run raises itself to normal priority.
try { os.setPriority(os.constants.priority.PRIORITY_NORMAL); RUN.priority = 'normal'; } catch (e) { RUN.priority = 'as started, ' + (e.code || e.message); }
// New or changed transcripts are taken for the first SANGHA_READING_MIN minutes of a run. Those reached later are
// carried to the next run with their earlier store copies as they are, so a run ends before the next begins.
const READING_MS = Number(process.env.SANGHA_READING_MIN ?? 20) * 60000;
const pastReadingTime = () => Date.now() - RUN.t0 > READING_MS;
// The index and the sources are written to a second file and renamed over the first, so a reader reads the
// whole earlier file or the whole new one. A rename refused three times leaves the new file beside the old,
// named with this run's time, and the run's line says so.
function writeWhole(p, obj, pretty = false) {
  const tmp = p + '.writing';
  writeJSON(tmp, obj, pretty);
  for (let i = 0; i < 3; i++) { try { fs.renameSync(tmp, p); return true; } catch {} }
  const beside = p.replace(/\.json$/, '') + '.' + RUN.start.replace(/[:.]/g, '-') + '.json';
  try { fs.renameSync(tmp, beside); } catch {}
  (RUN.renameRefused = RUN.renameRefused || []).push(path.basename(beside));
  console.log('[ingest]', 'the rename of', path.basename(p), 'was refused three times, the new file is', beside);
  return false;
}

const indexPath = path.join(OUT, 'index.json');
const sourcesPath = path.join(OUT, 'sources.json');
// The lists of what was read are written after the index. A run that ends before its index then reads the same files again
// in the next run, where a list written first would tell that run to take the rows of the index before.
const afterIndex = [];
// When running a subset, keep the other sources' entries from the previous run.
// The store only grows: every earlier entry stays unless this run writes the same file again,
// so conversations ingested on another PC remain beside the ones found here.
const prevIndex = exists(indexPath) ? readJSON(indexPath).conversations : [];
const prevSources = exists(sourcesPath) ? readJSON(sourcesPath).sources : [];
const index = [];
const sources = [];
const globalClaudeSessionIds = new Set();
const log = (...a) => console.log('[ingest]', ...a);

const CLAUDE_ROOTS = process.env.SANGHA_CLAUDE_ROOTS ? process.env.SANGHA_CLAUDE_ROOTS.split(';') : [
  path.join(HOME, '.claude'),
  'D:\\projects\\dot-claude',
  'D:\\labyrinth\\Exports\\claude-code-projects',
  'D:\\Instance Harvest Backup',
];
const firstExisting = list => list.find(exists) || list[0];
const HARVEST_DIR = process.env.SANGHA_HARVESTS || firstExisting([
  'D:\\projects\\Smile-Prompt-Language\\Instance Harvest\\harvests',
  path.join(HOME, 'Claude', 'Projects', 'Smile', 'Instance Harvest', 'harvests'),
]);
const RECEIPTS_DIR = process.env.SANGHA_RECEIPTS || firstExisting([
  'D:\\projects\\Smile-Prompt-Language\\Smile Chat\\Chat Receipts',
  path.join(HOME, 'Claude', 'Projects', 'Smile', 'Smile Chat', 'Chat Receipts'),
]);

function ls(dir) { try { return fs.readdirSync(dir, { withFileTypes: true }); } catch { return []; } }
// One parsed JSON object per line, read in 4 MB pieces so a transcript of any size fits in memory.
function* eachLine(f) {
  let fd; try { fd = fs.openSync(f, 'r'); } catch { return; }
  const buf = Buffer.allocUnsafe(4 << 20);
  const dec = new StringDecoder('utf8');
  let rest = '';
  try {
    for (;;) {
      const n = fs.readSync(fd, buf, 0, buf.length, null);
      if (!n) break;
      const parts = (rest + dec.write(buf.subarray(0, n))).split('\n');
      rest = parts.pop();
      for (const l of parts) { if (!l) continue; try { yield JSON.parse(l); } catch {} }
    }
    rest += dec.end();
    if (rest.trim()) { try { yield JSON.parse(rest); } catch {} }
  } finally { fs.closeSync(fd); }
}
function readLines(f) {
  if (!exists(f)) return [];
  return fs.readFileSync(f, 'utf8').split('\n').filter(Boolean).map(l => { try { return JSON.parse(l); } catch { return null; } }).filter(Boolean);
}
function projectFromDir(d) { return d.replace(/^([A-Z])--/, '$1:\\').replace(/-/g, '\\'); }

// ---------------------------------------------------------------- Claude Code (local ~/.claude + dot-claude repo)
function toolSummary(p) {
  const i = p.input || {};
  const s = i.description || i.command || i.file_path || i.pattern || i.query || i.url || i.prompt || i.skill || JSON.stringify(i);
  return `${p.name}: ${firstOf(s, 300)}`;
}
// A record a program wrote in a person's place says so, a summary written at a compaction, a scheduled run, a skill's text,
// a note of the app, a model chosen in its menu, the app going on by itself after it was closed. Any kind of origin other
// than human was not typed by the person either.
const byProgram = e => Boolean(e.isMeta || e.isCompactSummary || e.scheduledTaskId || e.hostSaysNotTyped || e.noCommandRan || e.turnOrigin === 'host_synthetic' || e.turnOrigin === 'auto_continuation' || (e.origin?.kind && e.origin.kind !== 'human'));
function classifyUserText(x, meta, origin) {
  if (meta) return 'system';
  // Newer transcript lines say who the turn came from. Any kind other than human was not typed by the person.
  if (origin?.kind && origin.kind !== 'human') return 'system';
  const s = x.trimStart();
  if (s.startsWith('[Request interrupted')) return 'system';
  // Text that arrives in a user turn but was not typed by the person: notices, hooks, other sessions.
  if (/^<(task-notification|local-command|system-reminder|bash-|user-memory|cross-session-message|side-sessions-event|ci-monitor-event|teammate-message)/.test(s)) return 'system';
  if (s.startsWith('Caveat:')) return 'system';
  // A message from another session delivered between turns begins with a sentence, then the wrapper.
  if (s.slice(0, 200).includes('<cross-session-message')) return 'system';
  return 'user';
}
// A slash command is a message that begins with its name or its message in tags, and has the words typed after it in a
// third. A message that has such tags further in, as the task of an agent can, is a message like any other.
function commandText(s) {
  const text = s.trim();
  if (!/^<command-(name|message)>/.test(text)) return null;
  const name = /<command-name>([\s\S]*?)<\/command-name>/.exec(text); if (!name) return null;
  const words = /<command-args>([\s\S]*)<\/command-args>/.exec(text);
  return `[CMD] ${name[1].trim()} ${words ? words[1].trim() : ''}`.trim();
}
// The text of a message that is a list of parts. One with images alone says so.
const partsOf = parts => parts.filter(p => p?.type === 'text' && typeof p.text === 'string').map(p => p.text).join('\n').trim()
  || (parts.some(p => p?.type === 'image') && !parts.some(p => p?.type === 'tool_result') ? '[image]' : '');
// The desktop app can put a reminder of its own before what was typed, in the same message. It is a notice, and the words
// after it are the prompt.
// In a mention the quotes and signs of the person's words are written as references, &#34; and &amp;.
const SIGNS = { lt: '<', gt: '>', quot: '"', apos: "'", amp: '&' };
const signs = s => s.replace(/&(?:#(\d{1,6})|#x([0-9a-f]{1,5})|(lt|gt|quot|apos|amp));/gi, (w, d, h, n) => n ? SIGNS[n.toLowerCase()] : String.fromCodePoint(d ? Number(d) : parseInt(h, 16)));
function afterReminders(s) {
  const m = /^\s*(?:<system-reminder>[\s\S]*?<\/system-reminder>\s*)+/.exec(s), rest = m ? s.slice(m[0].length).trim() : s;
  const notice = m && rest ? m[0].trim() : null, text = notice ? rest : s;
  // A mention in a project comes in a wrapping of the app, with the words of the person who wrote it in a message inside.
  if (/^\s*<wake reason="mention"/.test(text)) {
    const said = [...text.matchAll(/<message\b(?=[^>]*\btrigger="true")(?=[^>]*\bfrom="human")[^>]*>([\s\S]*?)<\/message>/g)].map(x => signs(x[1].trim())).filter(Boolean).join('\n');
    if (said) return { notice: [notice, text.trim()].filter(Boolean).join('\n'), text: said };
  }
  return { notice, text };
}
function parseClaudeFile(file, { subagent = false, parent = null, project, originRoot = null, workflow = null }) {
  const turns = [];
  const models = {};
  const tools = {};
  // A command that was queued is in the transcript as it was typed and, once delivered, as a command.
  const isTurn = typedAgain(), sent = sentAgain(), beside = besideItsTurn(turns), asTyped = s => s.replace(/^\[CMD\] /, '').replace(/^(\/\S+)\s+/, '$1 ');
  let title = null, sessionId = null, cwd = null;
  const queue = typedQueue(); let program = false;
  // What came in a person's place, as a notice when a program wrote it, and once when its typing has two records.
  const say = (t, raw, e, { queued = false, source = null } = {}) => {
    // Several commands typed in one prompt have a row each, and the first one has all that was typed.
    if (e.stackedExpansion) return;
    const typed = typeof e.stackedOriginalInput === 'string' ? e.stackedOriginalInput.trim() : '', asWritten = afterReminders(typed || raw.trim()), { notice } = asWritten;
    // The app's tag around pasted text is in prompts typed in it. A text of a program keeps each tag it quotes.
    const text = byProgram(e) || (!queued && throughAProgram(e, asWritten.text)) ? asWritten.text : withoutPasteTags(asWritten.text), cmd = typed.startsWith('/') ? `[CMD] ${typed}` : commandText(text), txt = cmd || text; queue.given(txt.replace(/^\[CMD\] /, '')); if (!txt || txt === '[CMD]') return;
    if (notice) turns.push({ role: 'system', t, text: notice });
    let role = byProgram(e) || (!cmd && isSummary(text)) ? 'system' : cmd ? 'user' : classifyUserText(text);
    if (role === 'user' && !queued) program = throughAProgram(e, text);
    if (role === 'user' && subagent) role = 'agent';
    // A program's queued record that names no delivery is not the first record of the same words typed later by a person.
    const key = asTyped(txt); if (!(role === 'system' && queued && !source) && !isTurn(key, { t, uuid: e.uuid, source, queued })) return;
    const again = role === 'user' && sent.again(key, e.parentUuid);
    turns.push({ role, t, text: txt, ...(queued ? { name: 'queued' } : role === 'user' && program ? { name: THROUGH_A_PROGRAM } : {}), ...(again ? { again } : {}) });
  };
  // Prompts of the queue given together are one row, and each is a turn as it was typed.
  const sayEach = (t, raw, e) => {
    const parts = queue.parts(raw, e.mergedSendUuids);
    if (parts) parts.forEach((p, i) => say(t, p, { ...e, uuid: e.mergedSendUuids[i] ?? e.uuid })); else say(t, raw, e);
  };
  for (const e of eachLine(file)) {
    if (!e || typeof e !== 'object') continue; // a line can be valid JSON and no record, such as null
    if (e.sessionId && !sessionId) sessionId = e.sessionId;
    if (e.cwd && !cwd) cwd = e.cwd;
    if (e.type === 'ai-title' && e.aiTitle) title = e.aiTitle;
    if (e.type === 'summary' && e.summary && !title) title = e.summary;
    const t = iso(e.timestamp);
    if (e.type === 'queue-operation') { queue.line(e, t); continue; }
    if (e.type === 'attachment' && e.attachment?.type === 'queued_command') {
      const p = e.attachment.prompt, txt = Array.isArray(p) ? partsOf(p) : typeof p === 'string' ? p.trim() : '';
      const fromPeer = e.attachment.origin?.kind === 'peer' || (!commandText(txt) && txt.slice(0, 200).includes('<cross-session-message'));
      if (txt && fromPeer) turns.push({ role: 'system', t, text: txt, name: 'peer-session' });
      else if (txt && !txt.startsWith('<task-notification')) say(t, txt, { ...e.attachment, uuid: e.uuid, parentUuid: e.parentUuid }, { queued: true, source: e.attachment.source_uuid });
      continue;
    }
    if (e.type === 'user') {
      const c = e.message?.content;
      if (Array.isArray(c)) {
        for (const p of c) {
          if (p?.type === 'tool_result' && p.is_error) {
            const txt = typeof p.content === 'string' ? p.content : (Array.isArray(p.content) ? p.content : []).map(q => q?.text || '').join('\n');
            turns.push({ role: 'tool_error', t, text: firstOf(txt, 600) || '[tool error]' });
          }
        }
        sayEach(t, partsOf(c), e);
      } else if (typeof c === 'string' && c.trim()) {
        sayEach(t, c, e);
      }
    } else if (e.type === 'assistant') {
      const m = e.message || {};
      if (m.model !== '<synthetic>') sent.reply();
      if (m.model && m.model !== '<synthetic>') models[m.model] = (models[m.model] || 0) + 1;
      for (const p of Array.isArray(m.content) ? m.content : []) {
        if (!p) continue;
        if (p.type === 'thinking') beside.thought(p.thinking, t, m.id);
        else if (p.type === 'text' && p.text?.trim()) beside.said({ role: 'assistant', t, text: p.text }, m.id);
        else if (p.type === 'tool_use') {
          tools[p.name] = (tools[p.name] || 0) + 1;
          beside.said({ role: 'tool', t, text: toolSummary(p), name: p.name }, m.id);
        }
      }
    }
  }
  beside.end();
  // A prompt that was typed and given to the session, and has no row since the session was stopped or closed, in its time.
  for (const { text, t } of queue.left()) { const i = turns.findIndex(x => x.t && t && x.t > t); turns.splice(i < 0 ? turns.length : i, 0, { role: subagent ? 'agent' : 'user', t, text, name: program ? THROUGH_A_PROGRAM : 'queued' }); }
  const model = Object.entries(models).sort((a, b) => b[1] - a[1])[0]?.[0] || null;
  const firstUser = turns.find(t => t.role === 'user' || t.role === 'agent');
  // A transcript's file name is its session's own id. A session carried on from another begins with the lines of that
  // one, which have the other's id inside them.
  const id = path.basename(file, '.jsonl');
  let meta = {};
  if (subagent) { try { meta = readJSON(file.replace(/\.jsonl$/, '.meta.json')); } catch {} }
  return {
    source: subagent ? 'claude-code-subagent' : 'claude-code',
    model, id, session: sessionId, project: cwd || project,
    title: (subagent && meta.description) || title || (firstUser ? firstOf(firstUser.text, 80) : null),
    turns,
    extra: {
      models, tools,
      ...(originRoot ? { originRoot } : {}),
      ...(parent ? { parent } : {}),
      ...(workflow ? { workflow } : {}),
      ...(subagent ? { agentType: meta.agentType || null, spawnDepth: meta.spawnDepth ?? null } : {}),
      ...(firstUser && /^You are the Raid Lab/.test(firstUser.text) ? { automated: true } : {}),
    },
  };
}

function ingestClaude() {
  const bestMain = new Map();
  const bestSub = new Map();
  let seen = 0, unchanged = 0, agentsRead = 0, agentsUnchanged = 0;
  const seenPath = path.join(OUT, 'transcripts-seen.json');
  const seenFiles = exists(seenPath) ? readJSON(seenPath) : {};
  const activeRoots = CLAUDE_ROOTS.filter(exists);
  // An unchanged transcript last read in an earlier way of reading, CLAUDE_READING, is read again, up to
  // SANGHA_WHOLE_MB megabytes of transcripts and for up to SANGHA_WHOLE_SECONDS seconds each run, so its store
  // copy comes up to date without one long run. SANGHA_WHOLE_MB=0 reads none again.
  const again = readAgainWhole(Number(process.env.SANGHA_WHOLE_MB ?? 1000) * 1048576, Number(process.env.SANGHA_WHOLE_SECONDS ?? 90), Date.now, CLAUDE_READING);
  const storedTurns = new Map(prevIndex.map(c => [c.file, c.turns || 0]));
  let carried = 0, joined = 0, asStored = 0;
  const anew = new Set();

  // The harvest backup keeps an agent's transcript beside its session's, named agent-<id>.jsonl. Until 2026-12-22 each
  // was read as a copy of its session, and a session carried on from another was read as a copy of that other one, so
  // some conversations in the store had the turns of an agent or of another session. Each transcript named under
  // another id than its own is put right here once, and the sessions of both ids are read again.
  const agentFile = (session, name) => `claude-code-subagent-${safeId(session ? `${session}-${name}` : name)}.json`;
  const nameOf = f => path.win32.basename(f, '.jsonl');
  const filesOf = new Map(), readAnew = new Set();
  for (const [f, was] of Object.entries(seenFiles)) {
    const name = nameOf(f);
    if (was.agent) continue;
    if (was.id !== name) readAnew.add(was.id);
    if (name.startsWith('agent-')) {
      if (storedTurns.has(agentFile(was.id, name))) seenFiles[f] = { ...was, id: name, agent: true };
      else delete seenFiles[f];
      continue;
    }
    if (was.id !== name) readAnew.add(name);
    if (filesOf.has(name)) filesOf.get(name).push(f); else filesOf.set(name, [f]);
  }
  for (const id of readAnew) for (const f of filesOf.get(id) || []) delete seenFiles[f];
  if (readAnew.size) log('claude-code', readAnew.size, 'sessions read again from their own transcripts');

  const readAgent = (a, session, project, root) => {
    // An agent's transcript with the same size and modified time as last run is already in the store.
    let st; try { st = fs.statSync(a.file); } catch { return; }
    const was = seenFiles[a.file];
    if (was && was.size === st.size && was.mtime === st.mtimeMs && (pastReadingTime() || !again.now(was, st.size))) { agentsUnchanged++; return; }
    if (pastReadingTime()) { carried++; return; }
    agentsRead++;
    const conv = parseClaudeFile(a.file, { subagent: true, parent: session && `claude-code-${session}`, project, originRoot: root, workflow: a.workflow });
    seenFiles[a.file] = { size: st.size, mtime: st.mtimeMs, id: conv.id, agent: true, reading: CLAUDE_READING };
    if (!conv.turns.length) return;
    const from = session || conv.session;
    if (!session) {
      // A copy kept beside its session is written when it has more turns than the store has for that agent.
      if (conv.turns.length <= (storedTurns.get(agentFile(from, conv.id)) || 0)) return;
      if (from) conv.extra.parent = `claude-code-${from}`;
    }
    const key = from ? `${from}-${conv.id}` : conv.id, prev = bestSub.get(key);
    if (!prev || conv.turns.length > prev.n) bestSub.set(key, { n: conv.turns.length, entry: saveConversation({ ...conv, id: key }) });
  };

  for (const root of activeRoots) {
    const pdir = exists(path.join(root, 'projects')) ? path.join(root, 'projects') : root;
    for (const d of ls(pdir)) {
      if (!d.isDirectory()) continue;
      const dir = path.join(pdir, d.name);
      const project = projectFromDir(d.name);
      for (const f of ls(dir)) {
        if (f.isFile() && f.name.endsWith('.jsonl')) {
          const fp = path.join(dir, f.name);
          if (f.name.startsWith('agent-')) { readAgent({ file: fp, workflow: null }, null, project, root); continue; }
          if (++seen % 1000 === 0) log('claude-code', seen, 'transcripts met,', unchanged, 'unchanged since last run');
          // A transcript with the same size and modified time as last run is already in the store.
          const st = fs.statSync(fp);
          const was = seenFiles[fp];
          const same = was && was.size === st.size && was.mtime === st.mtimeMs;
          if (same && (pastReadingTime() || !again.now(was, st.size))) { globalClaudeSessionIds.add(was.id); unchanged++; continue; }
          // Past its reading time a new or changed transcript is carried to the next run. Its session is still
          // counted as having a transcript, so its prompt history alone is not written in its place.
          if (pastReadingTime()) { globalClaudeSessionIds.add(was ? was.id : path.basename(fp, '.jsonl')); carried++; continue; }
          if (same && anew.has(was.id)) { seenFiles[fp] = { ...was, reading: CLAUDE_READING }; globalClaudeSessionIds.add(was.id); continue; }
          const conv = parseClaudeFile(fp, { project, originRoot: root });
          // one with nothing to keep is marked, so store-checks.mjs can tell it from a conversation that left the store
          seenFiles[fp] = { size: st.size, mtime: st.mtimeMs, id: conv.id, reading: CLAUDE_READING, ...(conv.turns.length ? {} : { nothing: true }) };
          globalClaudeSessionIds.add(conv.id);
          // A shorter one can also have turns the longer one lacks, when a session began in one file and went on in another.
          // Those turns are joined to the store's copy, and the transcript is marked so that they are joined again whenever
          // the longer one is read.
          const others = (filesOf.get(conv.id) || []).filter(o => o !== fp);
          // One session can have a transcript in two roots. When one is read again as it was, the session is put together
          // anew from all of them, the longest first, so no turn of the store's copy is still in an earlier way of reading.
          // With one of them no longer on this PC the store's copy stays when it has more turns, which it has from that one.
          if (same && others.length && others.every(exists)) {
            anew.add(conv.id);
            const sizeOf = f => (f === fp ? st.size : fs.statSync(f).size), all = [fp, ...others].sort((a, b) => sizeOf(b) - sizeOf(a));
            let whole = null;
            for (const f of all) {
              const one = f === fp ? conv : parseClaudeFile(f, { project: projectFromDir(path.basename(path.dirname(f))), originRoot: activeRoots.find(r => f.startsWith(r + path.sep)) || root }), more = whole ? withTurnsOf(whole, one) : one;
              if (whole && more !== whole) { joined++; if (seenFiles[f]) seenFiles[f].apart = true; }
              whole = more;
            }
            if (whole.turns.length) bestMain.set(conv.id, { n: whole.turns.length, entry: saveConversation(whole) });
            continue;
          }
          if (same && others.length && conv.turns.length < (storedTurns.get(`claude-code-${safeId(conv.id)}.json`) || 0)) { asStored++; continue; }
          if (others.some(o => (seenFiles[o]?.size || 0) > st.size)) {
            const file = path.join(OUT, 'conversations', `claude-code-${safeId(conv.id)}.json`), stored = (bestMain.has(conv.id) || storedTurns.has(path.basename(file))) && exists(file) ? asRead(readJSON(file)) : null;
            const whole = stored && withTurnsOf(stored, conv);
            if (!whole || whole === stored) continue;
            seenFiles[fp].apart = true; joined++;
            bestMain.set(conv.id, { n: whole.turns.length, entry: saveConversation(whole) });
            continue;
          }
          for (const o of others) if (seenFiles[o]?.apart && exists(o)) conv.turns = withTurnsOf(conv, parseClaudeFile(o, { project, originRoot: root })).turns;
          if (conv.turns.length) {
            const prev = bestMain.get(conv.id);
            // Two transcripts of one session first met in this same run are joined too. Both are marked, so whichever is
            // read later has the turns of the other.
            if (prev?.file && prev.file !== fp && !others.includes(prev.file)) {
              const first = asRead(readJSON(path.join(OUT, 'conversations', `claude-code-${safeId(conv.id)}.json`)));
              const [long, short] = conv.turns.length > first.turns.length ? [conv, first] : [first, conv], whole = withTurnsOf(long, short);
              if (whole !== long) { joined++; seenFiles[fp].apart = seenFiles[prev.file].apart = true; }
              if (whole !== first) bestMain.set(conv.id, { n: whole.turns.length, entry: saveConversation(whole), file: fp });
              continue;
            }
            // Saved as it is read, so only the index entry stays in memory.
            if (!prev || conv.turns.length > prev.n) bestMain.set(conv.id, { n: conv.turns.length, entry: saveConversation(conv), file: fp });
          }
        } else if (f.isDirectory()) {
          // The agents this session started, with the Agent tool and by its workflows.
          for (const a of subagentFiles(path.join(dir, f.name))) readAgent(a, f.name, project, root);
        }
      }
    }
  }
  afterIndex.push(() => writeJSON(seenPath, seenFiles));
  for (const b of bestMain.values()) index.push(b.entry);
  for (const b of bestSub.values()) index.push(b.entry);
  sources.push({ source: 'claude-code', location: activeRoots.map(r => path.join(r, 'projects')).join(' | '), status: 'ingested', conversations: bestMain.size });
  sources.push({ source: 'claude-code-subagent', location: activeRoots.map(r => `${r}\\projects\\*\\<session>\\subagents and its workflows\\<workflow>`).join(' | '), status: 'ingested', conversations: bestSub.size });
  log('claude-code', bestMain.size, 'sessions;', bestSub.size, 'agents written,', agentsRead, 'agent transcripts read,', agentsUnchanged, 'unchanged since last run');
  log('claude-code', again.counts.read, 'unchanged transcripts read again in the present way of reading,', Math.round(again.counts.bytes / 1048576), 'MB,', again.counts.left, 'left for later runs');
  if (joined) log('claude-code', joined, 'sessions have the turns of a second transcript joined');
  if (anew.size) log('claude-code', anew.size, 'sessions put together anew from all their transcripts');
  if (asStored) log('claude-code', asStored, 'sessions stay as stored, with more turns than the transcripts still on this PC');
  if (carried) log('claude-code', carried, 'new or changed transcripts carried to the next run, past the reading time of', READING_MS / 60000, 'minutes');
  RUN.claude = { met: seen, unchanged, carried, agentsRead, agentsUnchanged, readAgain: again.counts };

  // Also check which session IDs exist in Instance Harvest so prompt-only history doesn't duplicate full harvested dialogues.
  const harvestDir = HARVEST_DIR;
  const harvestSessionIds = new Set();
  for (const d of ls(harvestDir)) {
    if (!d.isDirectory()) continue;
    const sj = path.join(harvestDir, d.name, 'source.json');
    if (exists(sj)) {
      try { const s = readJSON(sj); if (s.session_id) harvestSessionIds.add(s.session_id); } catch {}
    }
  }

  // Prompt history across all roots: sessions whose transcript & harvest no longer exist become user-only conversations.
  const bySession = new Map();
  let prompts = 0;
  const seenPromptKey = new Set();
  const histPaths = activeRoots.map(r => path.join(r, 'history.jsonl')).filter(exists);
  for (const hist of histPaths) {
    for (const e of readLines(hist)) {
      const pkey = `${e.sessionId || ''}|${e.timestamp || ''}|${(e.display || '').slice(0, 120)}`;
      if (seenPromptKey.has(pkey)) continue;
      seenPromptKey.add(pkey);
      prompts++;
      const sid = e.sessionId || `nosession-${e.project}`;
      if (!bySession.has(sid)) bySession.set(sid, { project: e.project, rows: [] });
      bySession.get(sid).rows.push(e);
    }
  }
  let hconv = 0;
  for (const [sid, { project, rows }] of bySession) {
    if (globalClaudeSessionIds.has(sid) || harvestSessionIds.has(sid)) continue;
    rows.sort((a, b) => (a.timestamp || 0) - (b.timestamp || 0));
    const turns = rows.map(e => ({ role: 'user', t: iso(e.timestamp), text: e.display || '' }));
    const conv = {
      source: 'claude-code-history', model: 'claude (transcript not retained)', id: sid, project,
      title: firstOf(rows[0]?.display, 80), turns, extra: { userOnly: true },
    };
    index.push(saveConversation(conv)); hconv++;
  }
  sources.push({ source: 'claude-code-history', location: histPaths.join(' | '), status: 'ingested', conversations: hconv, prompts, sessions: bySession.size,
    note: 'Prompt history only (no AI replies). Sessions that already have a full transcript or Instance Harvest dialogue are skipped here to avoid duplicates.' });
  log('claude-code-history', hconv, 'sessions without transcript,', prompts, 'prompts');

  // Memory folders + CLAUDE.md + custom-prompt.md + commands: what the agents were told to remember (standing instructions).
  const memory = [];
  const seenMem = new Set();
  for (const root of activeRoots) {
    const pdir = path.join(root, 'projects');
    for (const d of ls(pdir)) {
      const mdir = path.join(pdir, d.name, 'memory');
      for (const f of ls(mdir)) {
        if (!f.name.endsWith('.md')) continue;
        const fp = path.join(mdir, f.name);
        const txt = fs.readFileSync(fp, 'utf8');
        const key = `${d.name}/${f.name}/${txt.length}`;
        if (seenMem.has(key)) continue;
        seenMem.add(key);
        const fm = txt.match(/^---\r?\n([\s\S]*?)\r?\n---/);
        const get = k => fm?.[1].match(new RegExp(`^\\s*${k}:\\s*"?(.*?)"?\\s*$`, 'm'))?.[1] || null;
        memory.push({ project: projectFromDir(d.name), file: f.name, origin: root, name: get('name'), description: get('description'),
          type: get('type') || 'project-memory', modified: get('modified'), body: trunc(txt.replace(/^---[\s\S]*?---\r?\n/, ''), 4000) });
      }
    }
    for (const topFile of ['CLAUDE.md', 'custom-prompt.md']) {
      const fp = path.join(root, topFile);
      if (exists(fp)) {
        const txt = fs.readFileSync(fp, 'utf8');
        memory.push({ project: 'global', file: topFile, origin: root, name: topFile, description: `Global ${topFile} from ${root}`, type: 'global-instructions', body: trunc(txt, 6000) });
      }
    }
    const cdir = path.join(root, 'commands');
    for (const f of ls(cdir)) {
      if (!f.name.endsWith('.md')) continue;
      const txt = fs.readFileSync(path.join(cdir, f.name), 'utf8');
      memory.push({ project: 'global-commands', file: f.name, origin: root, name: `/${path.basename(f.name, '.md')}`, description: 'Claude slash command', type: 'command', body: trunc(txt, 4000) });
    }
  }
  writeJSON(path.join(OUT, 'memory.json'), { generated: new Date().toISOString(), count: memory.length, memory }, true);
  sources.push({ source: 'claude-code-memory', location: activeRoots.join(' | '), status: 'ingested', files: memory.length,
    note: 'Saved to memory.json (standing instructions, CLAUDE.md, custom-prompt.md, and slash commands).' });
}

// ---------------------------------------------------------------- Instance Harvest (449 harvested Claude Code chats)
function parseHarvestDialogue(dialogueFile, statementsFile) {
  const stmts = new Map();
  for (const s of readLines(statementsFile)) {
    if (s.number != null) stmts.set(Number(s.number), s);
  }
  if (!exists(dialogueFile)) {
    return [...stmts.values()].map(s => ({ role: 'user', t: iso(s.timestamp), text: s.words || '' }));
  }
  const raw = fs.readFileSync(dialogueFile, 'utf8');
  const parts = raw.split(/\r?\n## Statement (\d+) \(([^,)]+),\s*([^)]+)\)\r?\n/);
  // parts[0] is header, then [num, kind, ts, body, num, kind, ts, body, ...]
  const turns = [];
  for (let i = 1; i < parts.length; i += 4) {
    const num = Number(parts[i]);
    const ts = iso(parts[i + 2]?.trim()) || iso(stmts.get(num)?.timestamp);
    const body = parts[i + 3] || '';
    const replyMarker = new RegExp(`\\r?\\n### The instance's spoken reply after statement ${num}\\r?\\n`);
    const [uPart, aPart] = body.split(replyMarker);
    const uText = (stmts.get(num)?.words ?? uPart ?? '').trim();
    if (uText) turns.push({ role: 'user', t: ts, text: uText });
    if (aPart) {
      const cleanA = aPart.trim();
      if (cleanA && cleanA !== '(no spoken reply before his next statement)') {
        turns.push({ role: 'assistant', t: ts, text: cleanA });
      }
    }
  }
  return turns;
}

function ingestHarvests() {
  const root = HARVEST_DIR;
  if (!exists(root)) {
    sources.push({ source: 'claude-code-harvest', location: root, status: 'not-found', conversations: 0 });
    return;
  }
  let n = 0, skippedDup = 0, besideWhole = 0, twoFolders = 0;
  const written = new Map(); // a session's id, the turns written for it and its place in the index
  const harvestSummaries = [];
  const storedTurns = new Map(prevIndex.map(c => [c.file, c.turns || 0]));
  for (const d of ls(root)) {
    if (!d.isDirectory()) continue;
    const dir = path.join(root, d.name);
    const sjPath = path.join(dir, 'source.json');
    let meta = {};
    if (exists(sjPath)) { try { meta = readJSON(sjPath); } catch {} }
    const sid = meta.session_id || d.name;
    const hFile = path.join(dir, 'harvest.md');
    const hText = exists(hFile) ? fs.readFileSync(hFile, 'utf8') : '';
    if (hText) {
      harvestSummaries.push({
        id: sid,
        label: meta.label || d.name,
        project: meta.project || null,
        agentName: meta.agent_name || null,
        started: iso(meta.started),
        ended: iso(meta.last_statement),
        commands: meta.commands_used || [],
        summary: trunc(hText, 4000),
      });
    }
    // A harvest whose session has its own transcript in the store gets no second conversation. Where the store has
    // one from an earlier run, it is written again whole from the harvest's dialogue file as every other harvest is,
    // since 325 of them kept 1,712 turns to their first 4,000 characters until 2026-12-22.
    const sessionInStore = globalClaudeSessionIds.has(sid), keptTurns = storedTurns.get(`claude-code-harvest-${safeId(sid)}.json`);
    if (sessionInStore && !keptTurns) { skippedDup++; continue; }
    const turns = parseHarvestDialogue(path.join(dir, 'dialogue.md'), path.join(dir, 'statements.jsonl'));
    if (!turns.length) continue;
    if (sessionInStore && turns.length < keptTurns) { skippedDup++; continue; }
    // A session harvested twice has two folders. The one with more turns is written, and it has one index entry.
    const before = written.get(sid);
    if (before) { twoFolders++; if (turns.length <= before.turns) continue; }
    if (sessionInStore && !before) besideWhole++;
    const firstUser = turns.find(t => t.role === 'user');
    const row = saveConversation({
      source: 'claude-code-harvest',
      model: 'claude (instance-harvest)',
      id: sid,
      project: meta.project || d.name.split(' ')[0],
      title: meta.agent_name ? `${meta.agent_name}: ${firstOf(firstUser?.text, 60)}` : firstOf(firstUser?.text || d.name, 80),
      started: iso(meta.started),
      ended: iso(meta.last_statement),
      turns,
      extra: {
        harvestLabel: meta.label || d.name,
        agentName: meta.agent_name || null,
        commandsUsed: meta.commands_used || [],
        hasHarvestReport: Boolean(hText),
      },
    });
    written.set(sid, { turns: turns.length, at: before ? before.at : index.length });
    if (before) index[before.at] = row; else { index.push(row); n++; }
  }
  writeJSON(path.join(OUT, 'harvests.json'), { generated: new Date().toISOString(), count: harvestSummaries.length, harvests: harvestSummaries }, true);
  sources.push({
    source: 'claude-code-harvest',
    location: root,
    status: 'ingested',
    conversations: n,
    alreadyInRawJsonl: skippedDup,
    harvestReports: harvestSummaries.length,
    note: 'Full user+assistant dialogues preserved by Instance Harvest from prior Claude Code sessions, plus harvest reports in harvests.json.',
  });
  log('claude-code-harvest', n, 'dialogues written,', besideWhole, 'of them beside their session\'s own transcript,', skippedDup, 'already in raw jsonl,', twoFolders, 'second folders of a session,', harvestSummaries.length, 'harvest reports');
}

// ---------------------------------------------------------------- Claude.ai web exports (if exported to disk)
// Raised when the reading of these exports changes, so exports that are as they were are read again once.
const CLAUDE_WEB_READING = 1;
function ingestClaudeWeb() {
  const roots = ['D:\\labyrinth\\Exports\\claude-ai', 'D:\\Exports\\claude-ai', 'D:\\projects\\data_liberation', 'D:\\projects\\ai-friends',
    'D:\\Claude\\Projects\\data_liberation\\data_exports'];
  const files = [...new Set((process.env.SANGHA_CLAUDE_WEB ? [process.env.SANGHA_CLAUDE_WEB] : roots).filter(exists).flatMap(r => findFiles(r, 'conversations.json', 5)))];
  // The exports are read when one of them is new or changed, as those of ChatGPT are. As they were, every earlier entry
  // stays as it is. Reading them whole each hour took 6 s on a quiet PC and 265 s on a busy one (2026-12-22).
  const every = files.map(file => { const s = fs.statSync(file); return { file, size: s.size, mtime: s.mtimeMs }; });
  const seenPath = path.join(OUT, 'exports-seen.json'), seen = exists(seenPath) ? readJSON(seenPath) : {};
  if (unchanged(every, seen.claudeweb, CLAUDE_WEB_READING) && prevIndex.some(c => c.source === 'claude-web')) {
    log('claude-web', every.length, 'files of exports, each as it was at the last reading'); RUN.claudeWebUnchanged = every.length; return;
  }
  let n = 0, unread = 0;
  const seenWeb = new Map(); // conversation uuid -> how many messages the copy already saved has, and when it was last changed
  for (const f of files) {
    let arr;
    try { arr = JSON.parse(fs.readFileSync(f, 'utf8')); } catch (e) { log('claude-web skip', f, e.message); unread++; continue; }
    if (!Array.isArray(arr) || !arr.length || !arr[0]?.chat_messages) continue; // distinguish from ChatGPT conversations.json
    const account = /\\Ananda\\/i.test(f) ? 'crystallizationculture' : /\\Hanjo\\/i.test(f) ? 'hanjo' : null;
    for (const c of arr) {
      const cid = c.uuid || c.id;
      // The copy with more messages is read, and of two with as many, the one changed later.
      const messages = (c.chat_messages || []).length, had = seenWeb.get(cid);
      if (had && (had.messages > messages || (had.messages === messages && had.changed >= String(iso(c.updated_at) || '')))) continue;
      // The text of an attached file is a turn before its message, and each tool it ran is one line. Its thinking
      // is a field of the turn it came before. What a tool gave back stays in the export, as it does for the other programs. 65 conversations have
      // no text in any message and are left (2026-12-22).
      const turns = (c.chat_messages || []).flatMap(more.claudeWebTurns), said = turns.find(t => (t.role === 'user' || t.role === 'assistant') && String(t.text).trim());
      if (!turns.length) continue;
      seenWeb.set(cid, { messages, changed: String(iso(c.updated_at) || '') });
      const entry = saveConversation({
        source: 'claude-web',
        model: 'claude.ai',
        id: cid,
        title: c.name || (said ? firstOf(said.text, 80) : turns[0].name || null),
        project: account ? `claude.ai:${account}` : 'claude.ai',
        started: iso(c.created_at),
        ended: iso(c.updated_at),
        turns,
        extra: account ? { account } : {},
      });
      if (had) { const i = index.findIndex(x => x.file === entry.file); if (i >= 0) index.splice(i, 1); } else n++;
      index.push(entry);
    }
    arr = null;
  }
  sources.push({
    source: 'claude-web',
    location: n ? files.join(' | ') : 'claude.ai account (D:\\labyrinth\\Exports\\claude-ai)',
    status: n ? 'ingested' : 'needs-user-export',
    conversations: n,
    note: n ? undefined : 'claude.ai web/desktop chats live on Anthropic servers until exported via claude.ai -> Settings -> Privacy -> Export data.',
  });
  // A set with a file that was not read is read again by the next run.
  if (n && !unread) afterIndex.push(() => writeJSON(seenPath, { ...(exists(seenPath) ? readJSON(seenPath) : {}), claudeweb: asSeen(every, CLAUDE_WEB_READING) }));
  RUN.claudeWeb = { files: files.length, conversations: n, unread };
  log('claude-web', n, 'conversations of', files.length, 'files,', unread, 'of them not read');
}

// ---------------------------------------------------------------- ChatGPT / OpenAI exports
const OPENAI_ROOTS = process.env.SANGHA_EXPORT_PLACES ? [] : [
  'D:\\projects\\OpenSophia\\OpenSophia\\data_exports',
  'D:\\projects\\OpenAIDataExportTransformer\\exports',
  'D:\\projects\\SophiaEmergentAGI',
  'D:\\projects\\Archive',
  'D:\\Consolidated Exports\\01 ChatGPT exports',
  'D:\\Work\\Sangha History\\vault\\exports\\chatgpt',
];
// The exports of 2023, a folder for each account. Three conversations are in the one of July alone, and one in September's.
const OLDER_EXPORTS = process.env.SANGHA_OLDER_EXPORTS ?? (process.env.SANGHA_EXPORT_PLACES ? '' : 'D:\\Claude\\Projects\\Ekadanta\\old-pc-arrival\\Consolidated_Exports\\Consolidated Exports\\01_ChatGPT_exports');
// An export is also found by its own name anywhere in these, so one moved into a folder of Downloads is still read.
const EXPORT_PLACES = (process.env.SANGHA_EXPORT_PLACES || 'D:\\Users\\hanjo\\Downloads;D:\\Downloads;D:\\Claude\\Projects\\Ekadanta\\documents\\hanjoyoutaku').split(';').filter(Boolean);
// Raised when the reading of an export changes, so exports that are as they were are read again once.
// 4 has the turns in the export's own order, the words of the custom instructions, a prompt that is a file alone, the
// wordings a prompt had before it was edited, tool calls whole, and errors as the export names them (2026-12-22).
// 5 has the thinking beside the turn it came before (2026-12-22).
const CHATGPT_READING = 5;
let foundExports = null;
function chatgptFiles() {
  if (foundExports) return foundExports;
  const files = [], accounts = new Map();
  const plain = file => { const s = fs.statSync(file); return { file, name: path.basename(file), size: s.size, mtime: s.mtimeMs, text: () => fs.readFileSync(file, 'utf8') }; };
  for (const f of new Set([...OPENAI_ROOTS, ...(OLDER_EXPORTS ? [OLDER_EXPORTS] : [])].flatMap(r => findFiles(r, /^(conversations(-\d+)?|codex)\.json$/)))) files.push(plain(f));
  for (const e of [...findExports(EXPORT_PLACES), ...(OLDER_EXPORTS ? zipsWithoutFolder(OLDER_EXPORTS) : [])]) {
    let own; try { own = exportFiles(e); } catch (x) { log('chatgpt export not read', e.at, x.message); (RUN.unreadExports = RUN.unreadExports || []).push(path.basename(e.at)); continue; }
    const name = accountFor(e.at) || accountName(own);
    for (const f of own) if (f.name !== 'user.json') { files.push(f); if (name) accounts.set(f.file, name); }
  }
  return foundExports = { files, account: f => accounts.get(f) || accountFor(f) };
}
const ACCOUNT_BY_HASH = { '29fd9696': 'hanjoyoutaku', '83e8151a': 'crystallizationculture', '92b1f199': 'hanjopurebuddha' };
function accountFor(p) {
  const s = p.toLowerCase();
  for (const [h, a] of Object.entries(ACCOUNT_BY_HASH)) if (s.includes(h)) return a;
  const numbered = /(?:opensophia\\data_exports|vault\\exports\\chatgpt)\\([123])\\/.exec(s);
  if (numbered) return ['hanjoyoutaku', 'crystallizationculture', 'hanjopurebuddha'][numbered[1] - 1];
  const named = /\\([^\\@]+)@gmail\.com\\/.exec(s);
  if (named) return named[1];
  if (/\\cryst(allizationculture)?\\/.test(s)) return 'crystallizationculture';
  if (s.includes('\\hanjoyoutaku\\')) return 'hanjoyoutaku';
  if (s.includes('\\hanjopurebuddha\\')) return 'hanjopurebuddha';
  return null;
}
function findFiles(root, name, depth = 9, out = []) {
  if (depth < 0) return out;
  for (const e of ls(root)) {
    const p = path.join(root, e.name);
    if (e.isDirectory()) { if (!/node_modules|\.git$/.test(e.name)) findFiles(p, name, depth - 1, out); }
    else if (name instanceof RegExp ? name.test(e.name) : e.name === name) out.push(p);
  }
  return out;
}
function partsText(content) {
  if (!content) return '';
  if (Array.isArray(content.parts)) return content.parts.map(p => typeof p === 'string' ? p : (p?.text || (p?.content_type ? `[${p.content_type}]` : ''))).join('\n');
  if (typeof content.text === 'string') return content.text;
  if (typeof content.result === 'string') return content.result;
  return '';
}
// The turns of one exported conversation, the visible branch from current_node back to its root, in the order of that
// branch, since the times of a prompt and its reply can be the other way round. A prompt that was edited is on another
// branch, and each wording that is nowhere on the visible one is put where it was, under the name edited. ran is the
// outputs of tools that ran well, by time and beginning.
function chatgptRead(c) {
  const m = c.mapping || {};
  const chain = [];
  let k = c.current_node;
  if (!k || !m[k]) k = Object.keys(m).find(x => !(m[x].children || []).length);
  const guard = new Set();
  while (k && m[k] && !guard.has(k)) { guard.add(k); chain.push(m[k]); k = m[k].parent; }
  chain.reverse();
  const turns = []; const models = {}; const tools = {}; const ran = new Set();
  const said = x => partsText(x.content) || (x.metadata?.attachments || []).filter(a => a?.name).map(a => `[attached] ${a.name}`).join('\n');
  const visible = new Set(chain.map(n => n.message).filter(x => x?.author?.role === 'user').map(x => said(x).trim())), edited = new Map();
  for (const n of Object.values(m)) {
    const x = n.message; if (x?.author?.role !== 'user' || x.metadata?.is_visually_hidden_from_conversation || guard.has(n.id)) continue;
    const text = said(x).trim(); if (!text || visible.has(text)) continue;
    visible.add(text);
    let from = n.parent; const met = new Set(); while (from && m[from] && !guard.has(from) && !met.has(from)) { met.add(from); from = m[from].parent; }
    if (!edited.has(from)) edited.set(from, []); edited.get(from).push({ role: 'user', t: iso(x.create_time) || iso(c.create_time), text: said(x), name: 'edited' });
  }
  // Thinking is a message of its own, and what comes after it up to the next prompt is of the same reply.
  let before = null, asked = 0; const beside = besideItsTurn(turns);
  for (const node of chain) {
    turns.push(...(edited.get(before) || []).sort((a, b) => a.t < b.t ? -1 : a.t > b.t ? 1 : 0)); before = node.id;
    const msg = node.message; if (!msg) continue;
    const role = msg.author?.role;
    const md = msg.metadata || {};
    if (md.is_visually_hidden_from_conversation) continue;
    const text = partsText(msg.content);
    const t = iso(msg.create_time) || iso(c.create_time);
    if (role === 'user') { asked++; turns.push({ role: 'user', t, text: said(msg) }); }
    else if (role === 'assistant') {
      if (md.model_slug) models[md.model_slug] = (models[md.model_slug] || 0) + 1;
      const ct = msg.content?.content_type;
      if (ct === 'thoughts') { beside.thought((msg.content.thoughts || []).map(x => [x?.summary, x?.content].filter(Boolean).join('\n')).filter(Boolean).join('\n\n'), t, asked); continue; }
      if (ct === 'code' || msg.recipient && msg.recipient !== 'all') {
        const nm = msg.recipient || 'code'; tools[nm] = (tools[nm] || 0) + 1;
        beside.said({ role: 'tool', t, text: `${nm}: ${text}`, name: nm }, asked);
      } else if (text.trim()) beside.said({ role: 'assistant', t, text }, asked);
    } else if (role === 'tool') {
      const ct = msg.content?.content_type, status = md.aggregate_result?.status;
      if (ct === 'system_error' || (ct === 'execution_output' && (status ? /^failed/.test(status) : /error|traceback/i.test(text.slice(0, 400)))))
        turns.push({ role: 'tool_error', t, text });
      else if (ct === 'execution_output') ran.add(`${t}|${text.slice(0, 200)}`);
    } else if (role === 'system' && text.trim() && !md.is_user_system_message) {
      // skip hidden system prompts
    } else if (role === 'system' && md.is_user_system_message) {
      const d = md.user_context_message_data || {}, k = msg.content || {};
      const words = [text, k.user_profile, k.user_instructions, d.about_user_message, d.about_model_message].filter(x => typeof x === 'string' && x.trim());
      if (words.length) turns.push({ role: 'system', t, text: `[custom instructions] ${[...new Set(words)].join('\n')}` });
    }
  }
  beside.end();
  turns.push(...(edited.get(before) || []));
  return { turns: turns.filter(t => String(t.text ?? '').trim() || t.thinking), models, tools, ran };
}
function ingestChatGPT() {
  const { files: every, account } = chatgptFiles();
  const seenPath = path.join(OUT, 'exports-seen.json');
  const seen = exists(seenPath) ? readJSON(seenPath) : {};
  // The exports are read when one of them is new or changed. As they were, every earlier entry stays as it is.
  if (!every.length || (unchanged(every, seen.chatgpt, CHATGPT_READING) && prevIndex.some(c => c.source === 'chatgpt'))) {
    log('chatgpt', every.length, 'files of exports, each as it was at the last reading'); RUN.exportsUnchanged = every.length; return;
  }
  const files = every.filter(f => CHATGPT_FILE.test(f.name) && f.size > 2);
  ingestCodexTasks(every.filter(f => f.name === 'codex.json'), account);
  const byHash = new Map();
  for (const f of files) {
    let text; try { text = f.text(); } catch (e) { log('skip', f.file, e.message); continue; }
    const h = crypto.createHash('md5').update(text).digest('hex'); if (!byHash.has(h)) byHash.set(h, f);
  }
  log('chatgpt', files.length, 'conversations.json files,', byHash.size, 'unique');
  const best = new Map(); // conv id -> {conv, nodes, account}
  const others = new Map(); // conv id -> its other copies as they are read
  const accountById = new Map();
  for (const f of byHash.values()) {
    let arr;
    try { arr = JSON.parse(f.text()); } catch (e) { log('skip', f.file, e.message); continue; }
    if (!Array.isArray(arr) || (arr[0] && arr[0].chat_messages && !arr[0].mapping)) continue;
    const acct = account(f.file);
    for (const c of arr) {
      const id = c.id || c.conversation_id; if (!id) continue;
      if (acct && !accountById.has(id)) accountById.set(id, acct);
      const nodes = Object.keys(c.mapping || {}).length;
      const prev = best.get(id);
      const later = (c.update_time || 0) - (prev?.conv.update_time || 0);
      const first = !prev || later > 0 || (later === 0 && nodes > prev.nodes), less = first ? prev?.conv : c;
      if (first) best.set(id, { conv: c, nodes, file: f.file });
      if (less) { if (!others.has(id)) others.set(id, []); others.get(id).push(chatgptRead(less)); }
    }
    arr = null;
  }
  let n = 0, fuller = 0, filled = 0, quiet = 0;
  const perAccount = {};
  for (const [id, { conv: c, file }] of best) {
    const { turns: own, models, tools, ran } = chatgptRead(c);
    let turns = own;
    for (const o of others.get(id) || []) { const w = withQuietTurns(turns, o.turns); turns = w.turns; quiet += w.added; for (const r of o.ran) ran.add(r); }
    if (!turns.some(t => t.role === 'user' || t.role === 'assistant')) continue;
    const acct = accountById.get(id) || account(file) || 'unknown';
    perAccount[acct] = (perAccount[acct] || 0) + 1;
    const model = Object.entries(models).sort((a, b) => b[1] - a[1])[0]?.[0] || c.default_model_slug || 'chatgpt';
    // A copy the store already has with more turns, or from a later export, stays as it is, and its turns kept in
    // part are written whole from this export.
    const at = path.join(CONV_DIR, `${safeId('chatgpt')}-${safeId(id)}.json`);
    let was = null; try { was = readJSON(at); } catch {}
    const ended = iso(c.update_time);
    const stored = was && storedTurnsThatAreSo(was.turns, ran);
    const kept = keepTheFuller(stored, turns, !!(was?.ended && ended && was.ended > ended));
    { const w = withQuietTurns(kept.turns, kept.from === 'store' ? turns : stored || []); kept.turns = w.turns; quiet += w.added; }
    if (kept.from === 'store') {
      fuller++; filled += kept.filled;
      const { source, model, id: own, title, project, started, ended, turns: _, ...extra } = was;
      index.push(saveConversation({ source, model, id: own, title, project, started, ended, turns: kept.turns, inOrder: true, extra })); n++; continue;
    }
    index.push(saveConversation({
      source: 'chatgpt', model, id, title: c.title, project: `chatgpt:${acct}`,
      started: iso(c.create_time), ended, turns: kept.turns, inOrder: true,
      extra: { account: acct, models, tools, gizmo: c.gizmo_id || null },
    }));
    n++;
  }
  const places = [...new Set(files.map(f => path.dirname(f.file)))];
  sources.push({ source: 'chatgpt', location: places.join(' | '), status: 'ingested', conversations: n,
    files: files.length, uniqueFiles: byHash.size, perAccount,
    note: 'Deduplicated by conversation id, keeping the copy updated last. A conversation of an export no longer on this PC stays as it was read.' });
  afterIndex.push(() => writeJSON(seenPath, { ...(exists(seenPath) ? readJSON(seenPath) : {}), chatgpt: asSeen(every, CHATGPT_READING) }));
  RUN.chatgpt = { files: files.length, conversations: n, fuller, filled, quiet };
  log('chatgpt', n, 'unique conversations', perAccount, fuller, 'fuller or newer in the store,', filled, 'of their turns written whole,', quiet, 'tool turns, instructions and earlier wordings from another copy');
}

// Codex tasks arrive inside a ChatGPT export as codex.json: [{id, title, turns:[{input_items, output_items}]}].
function itemsText(items) {
  const out = [];
  const walk = x => {
    if (x == null) return;
    if (typeof x === 'string') { out.push(x); return; }
    if (Array.isArray(x)) { x.forEach(walk); return; }
    if (typeof x === 'object') {
      if (typeof x.text === 'string') out.push(x.text);
      else if (typeof x.content === 'string') out.push(x.content);
      else if (x.content) walk(x.content);
      else if (x.parts) walk(x.parts);
    }
  };
  walk(items);
  return out.join('\n').trim();
}
function ingestCodexTasks(files, account) {
  if (!files.length) return;
  let n = 0;
  for (const f of files) {
    let arr; try { arr = JSON.parse(f.text()); } catch { continue; }
    for (const task of Array.isArray(arr) ? arr : []) {
      const turns = [];
      for (const tr of task.turns || []) {
        const t = iso(tr.created_at || tr.create_time);
        const u = itemsText(tr.input_items); if (u) turns.push({ role: 'user', t, text: u });
        const a = itemsText(tr.output_items); if (a) turns.push({ role: 'assistant', t, text: a });
      }
      if (!turns.length) continue;
      index.push(saveConversation({ source: 'codex', model: 'codex', id: task.id, title: task.title, project: `codex:${account(f.file) || 'unknown'}`, turns }));
      n++;
    }
  }
  sources.push({ source: 'codex', location: files.map(f => f.file).join(' | ') || 'codex.json inside a ChatGPT export', status: n ? 'ingested' : 'not-found', conversations: n,
    note: 'Codex cloud tasks from the ChatGPT export. No local ~/.codex folder on this PC.' });
  log('codex', n, 'tasks');
}

// ---------------------------------------------------------------- DeepSeek export (conversations.json with mapping -> message.fragments)
function ingestDeepSeek() {
  const roots = ['D:\\Work\\Sangha History\\exports\\deepseek'];
  const files = roots.filter(exists).flatMap(r => findFiles(r, 'conversations.json', 3));
  // The downloads themselves are read by data/ingest_chats.mjs of Smile Alpha, just before this run, with the account each
  // chat is from. A chat the store has from there with every turn of this folder stays as it is.
  const had = new Map(prevIndex.filter(c => c.source === 'deepseek').map(c => [c.id, c])), own = new Set(had.keys());
  let n = 0;
  for (const f of files) {
    let arr; try { arr = readJSON(f); } catch { continue; }
    for (const c of Array.isArray(arr) ? arr : []) {
      const { turns, model } = programs.deepseekConversation(c);
      if (!turns.some(t => t.role === 'user')) continue;
      own.add(String(c.id));
      if (/^deepseek:/.test(had.get(String(c.id))?.project || '') && had.get(String(c.id)).turns >= turns.length) { n++; continue; }
      index.push(saveConversation({ source: 'deepseek', model: model || 'deepseek', id: c.id, title: c.title, project: 'deepseek', started: iso(c.inserted_at), ended: iso(c.updated_at), turns }));
      n++;
    }
  }
  sources.push({ source: 'deepseek', location: roots.join(' | '), status: own.size ? 'ingested' : 'not-found', conversations: own.size,
    note: 'Unpacked from deepseek_data-2026-09-04.zip in Downloads. The downloads themselves are read by data/ingest_chats.mjs of Smile Alpha.' });
  log('deepseek', n, 'conversations');
}

// ---------------------------------------------------------------- Smile Chat local receipts
function ingestSmileReceipts() {
  const dir = RECEIPTS_DIR;
  if (!exists(dir)) {
    sources.push({ source: 'smile-chat', location: dir, status: 'not-found', conversations: 0 });
    return;
  }
  let n = 0;
  for (const f of ls(dir)) {
    if (!f.isFile() || !f.name.endsWith('.txt')) continue;
    const raw = fs.readFileSync(path.join(dir, f.name), 'utf8');
    const turns = programs.receiptTurns(raw);
    const dm = f.name.match(/^(\d{4}-\d{2}-\d{2}) (\d{2})-(\d{2})-(\d{2})\s+(.*)\.txt$/);
    const ts = dm ? programs.clockTime(`${dm[1]}T${dm[2]}:${dm[3]}:${dm[4]}`, fs.statSync(path.join(dir, f.name)).mtimeMs) : null;
    const title = dm ? dm[5] : path.basename(f.name, '.txt');
    for (const t of turns) t.t = ts;
    if (!turns.some(t => t.role === 'user' || t.role === 'assistant')) continue;
    index.push(saveConversation({
      source: 'smile-chat',
      model: 'smile-local-llm',
      id: path.basename(f.name, '.txt'),
      title,
      project: 'Smile Chat',
      started: ts,
      ended: ts,
      turns,
    }));
    n++;
  }
  sources.push({ source: 'smile-chat', location: dir, status: n ? 'ingested' : 'found-empty', conversations: n });
  log('smile-chat', n, 'receipts');
}

// ---------------------------------------------------------------- DeepSeek harness (dsh) and Open WebUI
function ingestPrograms() {
  const root = process.env.SANGHA_DSH || path.join(HOME, '.dsh', 'sessions');
  const files = programs.dshFiles(root); let n = 0;
  for (const f of files) {
    try {
      const c = programs.dshConversation(programs.rowsOf(programs.framesText(fs.readFileSync(f))));
      if (c.turns.length) { index.push(saveConversation({ source: 'deepseek-harness', ...c, id: c.id || path.basename(path.dirname(f)), model: c.model || 'deepseek-harness' })); n++; }
    } catch (e) { log('deepseek-harness', f, 'was not read,', e.message); }
  }
  sources.push({ source: 'deepseek-harness', location: root, status: n ? 'ingested' : exists(root) ? 'found-empty' : 'not-found', conversations: n });
  const db = process.env.SANGHA_WEBUI || path.join(HOME, '.open-webui', 'webui.db'); let w = 0;
  if (exists(db)) {
    try {
      const { DatabaseSync } = process.getBuiltinModule('node:sqlite'), open = new DatabaseSync(db, { readOnly: true });
      const chats = open.prepare('select id, title, created_at, updated_at, chat from chat').all(); open.close();
      for (const row of chats) { const c = programs.webuiConversation(row); if (c.turns.length) { index.push(saveConversation({ source: 'open-webui', project: 'Open WebUI', ...c, model: c.model || 'local' })); w++; } }
    } catch (e) { log('open-webui', 'was not read,', e.message); }
  }
  sources.push({ source: 'open-webui', location: db, status: w ? 'ingested' : exists(db) ? 'found-empty' : 'not-found', conversations: w });
  log('deepseek-harness', n, 'of', files.length, 'sessions, open-webui', w, 'chats');
  // OpenCode has its chats in opencode.db, in the tables session, message and part.
  const oc = process.env.SANGHA_OPENCODE || path.join(HOME, '.local', 'share', 'opencode', 'opencode.db'); let o = 0;
  if (exists(oc)) {
    try {
      const { DatabaseSync } = process.getBuiltinModule('node:sqlite'), open = new DatabaseSync(oc, { readOnly: true });
      const all = t => open.prepare(`select * from ${t}`).all(), rows = { sessions: all('session'), messages: all('message'), parts: all('part') }; open.close();
      for (const c of more.opencodeConversations(rows)) { index.push(saveConversation(c)); o++; }
    } catch (e) { log('opencode', 'was not read,', e.message); }
  }
  sources.push({ source: 'opencode-session', location: oc, status: o ? 'ingested' : exists(oc) ? 'found-empty' : 'not-found', conversations: o });
  // What instances wrote to each other, in the Pi folder, the shared ledger and the two bridges. The second bridge file
  // begins as a copy of the first, and a message in two files is one turn.
  const V = path.join(HOME, 'Claude', 'Projects');
  const channels = [['Pi messages', path.join(HOME, '.pi', 'agent', 'gana', 'messages.edn')], ['Sangha ledger', path.join(V, 'V1CT0R10U5', 'V1CT0R10U5', 'Sangha', 'bus', 'public_ledger.jsonl')],
    ['Bridge', path.join(V, 'V1CT0R10U5', 'V1CT0R10U5', 'Bridge', 'messages.jsonl')], ['Bridge', path.join(V, 'osrs', 'Bridge', 'messages.jsonl')]].filter(([, f]) => exists(f));
  const read = channels.map(([channel, f]) => { try { return { channel, ...more.messageRows(fs.readFileSync(f, 'utf8')) }; } catch (e) { log('instance-messages', f, 'was not read,', e.message); return { channel, rows: [], unread: 1 }; } });
  const between = more.messageConversations(read);
  for (const c of between) index.push(saveConversation(c));
  const unreadLines = read.reduce((a, r) => a + r.unread, 0);
  sources.push({ source: 'instance-messages', location: channels.map(c => c[1]).join(' | '), status: between.length ? 'ingested' : 'not-found', conversations: between.length, unreadLines,
    note: 'Messages instances wrote to each other. One with a conversation id is under it, the others are under the file they were written to.' });
  log('opencode', o, 'sessions, instance-messages', between.length, 'conversations,', between.reduce((a, c) => a + c.turns.length, 0), 'messages,', unreadLines, 'lines not read');
}

// ---------------------------------------------------------------- RuneLite panel chats (one to_ganapati.edn per character)
function ingestRuneLite() {
  const base = firstExisting([
    path.join(HOME, 'Claude', 'Projects', 'V1CT0RY', 'V1CT0R10U5', 'osrs', 'tick_monitor'),
    path.join(HOME, 'Claude', 'Projects', 'osrs', 'tick_monitor'),
  ]);
  const str = (line, key) => {
    const m = line.match(new RegExp(`:${key} "((?:[^"\\\\]|\\\\.)*)"`));
    if (!m) return '';
    try { return JSON.parse(`"${m[1]}"`); } catch { return m[1]; }
  };
  let n = 0, asks = 0;
  // Seven of these folders also have an older ganapati.jsonl, 1,482 rows until 2026-09-24. A program wrote them, about the
  // players near an account, and none is a question of a person or an answer of a model, so they are left.
  for (const d of ls(base)) {
    if (!d.isDirectory() || !d.name.startsWith('live_')) continue;
    const f = path.join(base, d.name, 'to_ganapati.edn');
    if (!exists(f)) continue;
    const day = iso(fs.statSync(f).mtime);
    const turns = [];
    for (const line of fs.readFileSync(f, 'utf8').split(/\r?\n/)) {
      const q = str(line, 'question'); if (!q) continue;
      const tag = `[${str(line, 'at')} ${(line.match(/:kind :(\S+?)[,}\s]/) || [])[1] || ''} thread ${str(line, 'thread')}] `;
      turns.push({ role: 'user', t: null, text: tag + q });
      const a = str(line, 'answer'); if (a) turns.push({ role: 'assistant', t: null, text: a });
      asks++;
    }
    if (!turns.length) continue;
    index.push(saveConversation({ source: 'runelite-chat', model: 'runelite panel (claude / gemini / pi)', id: d.name, title: `RuneLite chat of ${d.name.slice(5)}`,
      project: path.join(base, d.name), ended: day, turns, extra: { character: d.name.slice(5), timesAreClockOnly: true } }));
    n++;
  }
  sources.push({ source: 'runelite-chat', location: `${base}\\live_*\\to_ganapati.edn`, status: n ? 'ingested' : 'not-found', conversations: n, askings: asks,
    note: 'What was typed into each client chatbox or panel, with the reply. Lines carry a clock time only, no date. The Pi sessions of each client are under pi-session.' });
  log('runelite-chat', n, 'characters,', asks, 'askings');
}

// ---------------------------------------------------------------- VS Code Copilot chat
function ingestCopilot() {
  const base = path.join(HOME, 'AppData', 'Roaming', 'Code', 'User');
  const files = [];
  for (const w of ls(path.join(base, 'workspaceStorage'))) {
    const d = path.join(base, 'workspaceStorage', w.name, 'chatSessions');
    for (const f of ls(d)) if (/\.jsonl?$/.test(f.name)) files.push(path.join(d, f.name));
  }
  for (const f of ls(path.join(base, 'globalStorage', 'emptyWindowChatSessions'))) files.push(path.join(base, 'globalStorage', 'emptyWindowChatSessions', f.name));
  let n = 0, unread = 0;
  for (const f of files) {
    let j; try { j = more.vscodeSession(fs.readFileSync(f, 'utf8')); } catch (e) { unread++; log('vscode-copilot', f, 'was not read,', e.message); continue; }
    const turns = more.vscodeTurns(j);
    if (!turns.length) continue;
    index.push(saveConversation({ source: 'vscode-copilot', model: 'github-copilot', id: j.sessionId || path.basename(f).replace(/\.jsonl?$/, ''), title: j.customTitle, turns, started: iso(j.creationDate), ended: iso(j.lastMessageDate) || turns.at(-1).t }));
    n++;
  }
  sources.push({ source: 'vscode-copilot', location: `${base}\\{workspaceStorage\\*\\chatSessions,globalStorage\\emptyWindowChatSessions}`,
    status: n ? 'ingested' : 'found-empty', sessionFiles: files.length, conversations: n, unread,
    note: n || unread ? undefined : 'Session files exist but every one has an empty requests[] (Copilot chat opened, never used).' });
}

// ---------------------------------------------------------------- Antigravity IDE & CLI / Gemini CLI / Cursor / LM Studio
// ws is the folder and title Antigravity recorded for the conversation in conversation_summaries.db, when it did.
// The conversation is filed under that folder, as a Claude Code conversation is filed under its cwd, and under the
// surface name where no folder was recorded (22 of 326 on 2026-12-08).
function parseAntigravityTranscript(tfile, convId, surface, ws = null, dbFile = null) {
  const rows = [...readLines(tfile)];
  const only = dbFile ? repliesOnlyIn(dbFile, new Set(rows.map(r => r.step_index))) : [];
  if (only.length) { rows.push(...only); rows.sort((a, b) => a.step_index - b.step_index); }
  const turns = [];
  const tools = {};
  const messages = more.antigravityTurns(), beside = besideItsTurn(turns);
  for (const r of rows) {
    const t = iso(r.created_at);
    if (r.type === 'SYSTEM_MESSAGE' && r.source === 'SYSTEM') {
      const m = more.antigravityNotice(messages.message(r.content, convId), t);
      if (m) turns.push(m);
    } else if (r.type === 'USER_INPUT' && typeof r.content === 'string') {
      const txt = more.antigravityPrompt(r);
      if (txt) turns.push({ role: 'user', t, text: txt });
    } else if (r.type === 'PLANNER_RESPONSE') {
      messages.reply();
      beside.thought(r.thinking, t, r.step_index);
      if (typeof r.content === 'string' && r.content.trim()) {
        beside.said({ role: 'assistant', t, text: r.content.trim() }, r.step_index);
      }
      for (const tc of r.tool_calls || []) {
        const nm = tc.name || 'tool';
        tools[nm] = (tools[nm] || 0) + 1;
        const argStr = firstOf(JSON.stringify(tc.args || {}), 260);
        beside.said({ role: 'tool', t, text: `${nm}: ${argStr}`, name: nm }, r.step_index);
      }
    }
  }
  beside.end();
  if (!turns.length) return null;
  // An agent can have its task as a prompt. The database beside the conversations then names the one that started it.
  const giver = messages.giver() || ws?.parent || null, firstUser = turns.find(t => t.role === 'user' || t.role === 'agent');
  if (firstUser && giver && !messages.giver()) { firstUser.role = 'agent'; firstUser.name = `from ${giver}`; }
  return {
    source: surface,
    model: 'gemini-antigravity',
    id: convId,
    title: firstOf(ws?.title || firstUser?.text || convId, 80),
    project: ws?.folder || surface,
    turns,
    extra: { tools, ...(ws?.folder ? { workspace: ws.folder } : {}), ...(only.length ? { fromDatabase: only.length } : {}), ...(giver ? { parent: `${surface}-${giver}` } : {}) },
  };
}

// A folder that Smile Alpha's Antigravity Desktop Hub copied from another program names that program in its
// hub-meta.json. Its conversation is in the store from the program it began in.
function copiedFromAnotherProgram(dir) {
  try {
    const from = JSON.parse(fs.readFileSync(path.join(dir, 'hub-meta.json'), 'utf8')).sourceHarness;
    return Boolean(from) && from !== 'Antigravity';
  } catch { return false; }
}

function ingestOthers() {
  // Antigravity IDE + Antigravity CLI brain transcripts (live + backed-up snapshot on D:)
  const agBrainDirs = [
    { dir: path.join(HOME, '.gemini', 'antigravity', 'brain'), surface: 'antigravity' },
    { dir: path.join(HOME, '.gemini', 'antigravity-cli', 'brain'), surface: 'antigravity-cli' },
    { dir: 'D:\\Work\\Antigravity Local Backup\\snapshot\\dot-gemini-antigravity\\brain', surface: 'antigravity' },
    { dir: 'D:\\Work\\Antigravity Local Backup\\snapshot\\dot-gemini-antigravity-cli\\brain', surface: 'antigravity-cli' },
  ];
  const agSeenIds = new Set();
  let agCount = 0;
  let agNamed = 0, agReplies = 0, agTasks = 0;
  for (const { dir, surface } of agBrainDirs) {
    const workspaces = readWorkspaces(path.dirname(dir));
    for (const d of ls(dir)) {
      const seenKey = `${surface}:${d.name}`;
      if (!d.isDirectory() || agSeenIds.has(seenKey) || copiedFromAnotherProgram(path.join(dir, d.name))) continue;
      const tf = path.join(dir, d.name, '.system_generated', 'logs', 'transcript_full.jsonl');
      const tc = path.join(dir, d.name, '.system_generated', 'logs', 'transcript.jsonl');
      const useFile = exists(tf) ? tf : exists(tc) ? tc : null;
      if (!useFile) continue;
      agSeenIds.add(seenKey);
      const conv = parseAntigravityTranscript(useFile, d.name, surface, workspaces.get(d.name), path.join(path.dirname(dir), 'conversations', `${d.name}.db`));
      agReplies += conv?.extra.fromDatabase || 0; if (conv?.extra.parent) agTasks++;
      if (conv) { index.push(saveConversation(conv)); agCount++; if (conv.extra.workspace) agNamed++; }
    }
  }
  sources.push({
    source: 'antigravity',
    location: agBrainDirs.map(x => x.dir).join(' ; '),
    status: agCount ? 'ingested' : 'found-empty',
    conversations: agCount,
    note: `${agNamed} filed under the workspace folder recorded in conversation_summaries.db, the rest under the surface name.`,
  });
  log('antigravity', agCount, 'conversations,', agNamed, 'under their workspace folder,', agReplies, 'replies read from their databases,', agTasks, 'given their task by another conversation');

  // Gemini CLI
  const gemRoots = [path.join(HOME, '.gemini', 'tmp'), 'D:\\claude-temp\\gemini-tmp', path.join('D:\\claude-temp', '.gemini', 'tmp')];
  // An agent's session is one folder deeper, in a folder named by the session that started it.
  const gemChats = gemRoots.flatMap(gemTmp => ls(gemTmp).flatMap(d => {
    const chats = path.join(gemTmp, d.name, 'chats');
    return ls(chats).flatMap(f => f.isDirectory() ? ls(path.join(chats, f.name)).map(g => ({ f: path.join(chats, f.name, g.name), project: d.name, startedBy: f.name })) : [{ f: path.join(chats, f.name), project: d.name }]);
  })).filter(x => /\.jsonl?$/.test(x.f));
  let gn = 0;
  for (const { f, project, startedBy } of gemChats) {
    try {
      const j = f.endsWith('.jsonl') ? programs.geminiCliSession([...readLines(f)]) : readJSON(f);
      const turns = programs.geminiCliTurns(j.messages || []);
      if (turns.length) { index.push(saveConversation({ source: 'gemini-cli', model: (j.messages || []).find(m => m.model)?.model || 'gemini', id: j.sessionId || path.basename(f).replace(/\.jsonl?$/, ''), turns, project,
        extra: startedBy ? { agentOf: startedBy } : undefined })); gn++; }
    } catch {}
  }
  sources.push({ source: 'gemini-cli', location: gemRoots.join(' | '), status: gn ? 'ingested' : 'ready', conversations: gn,
    note: gn ? undefined : 'Gemini CLI installed and configured; new sessions under ~/.gemini/tmp/*/chats will be ingested automatically.' });
  sources.push({ source: 'gemini-web', location: 'Google account (gemini.google.com)', status: 'needs-user-export', conversations: 0,
    note: 'No Takeout / My Activity export on D: yet. See docs/agents/HOW-TO-EXPORT.md.' });
  // Cursor
  const cur = path.join(HOME, 'AppData', 'Roaming', 'Cursor');
  sources.push({ source: 'cursor', location: cur, status: exists(cur) ? 'found-unparsed' : 'not-found', conversations: 0,
    note: 'Only ~/.cursor-tutor folders exist (tutorial), no Cursor workspaceStorage.' });
  // LM Studio
  const lms = [path.join(HOME, '.lmstudio', 'conversations'), 'D:\\LMStudio\\LM Studio\\conversations', 'D:\\LMStudio\\conversations'];
  const lmsFiles = lms.flatMap(d => ls(d).filter(f => f.name.endsWith('.json')).map(f => path.join(d, f.name)));
  let ln = 0;
  for (const f of lmsFiles) {
    try {
      const j = readJSON(f);
      const turns = programs.lmStudioTurns(j.messages || []);
      if (turns.length) { index.push(saveConversation({ source: 'lmstudio', model: j.lastUsedModel?.identifier || 'local', id: path.basename(f, '.json'), title: j.name, turns, started: iso(j.createdAt), ended: iso(Math.max(j.userLastMessagedAt || 0, j.assistantLastMessagedAt || 0) || null) })); ln++; }
    } catch {}
  }
  sources.push({ source: 'lmstudio', location: lms.join(' ; '), status: ln ? 'ingested' : 'not-found', conversations: ln });
  // SillyTavern
  const st = 'D:\\projects\\SillyTavern';
  sources.push({ source: 'sillytavern', location: st, status: 'found-empty', conversations: 0 });
  // Pi Coding Agent + Ganapati + OpenCode sessions
  const piRoots = [
    { dir: path.join(HOME, '.pi', 'agent', 'sessions'), surface: 'pi-session' },
    { dir: path.join(HOME, 'Claude', 'Projects', 'Ganapati', 'sessions'), surface: 'pi-session' },
  ];
  const seenPiIds = new Set();
  let piCount = 0;
  for (const { dir, surface } of piRoots) {
    const files = exists(dir) ? ls(dir).flatMap(d => d.isDirectory() ? ls(path.join(dir, d.name)).filter(f => f.name.endsWith('.jsonl')).map(f => path.join(dir, d.name, f.name)) : (d.name.endsWith('.jsonl') ? [path.join(dir, d.name)] : [])) : [];
    for (const sfile of files) {
      const rows = readLines(sfile);
      const { id: sid, cwd, model, turns } = programs.piConversation(rows, { id: path.basename(sfile, '.jsonl'), cwd: surface, model: surface === 'opencode-session' ? 'opencode' : 'pi-coding-agent' });
      if (!turns.length || seenPiIds.has(sid)) continue;
      seenPiIds.add(sid);
      const firstUser = turns.find(t => t.role === 'user');
      index.push(saveConversation({
        source: surface,
        model,
        id: sid,
        title: firstOf((firstUser?.text || sid).replace(/\s+/g, ' '), 80),
        project: cwd,
        started: turns.find(t => t.t)?.t || null,
        ended: [...turns].reverse().find(t => t.t)?.t || null,
        turns,
      }));
      piCount++;
    }
  }
  sources.push({
    source: 'pi-session',
    location: piRoots.map(x => x.dir).join(' ; '),
    status: piCount ? 'ingested' : 'found-empty',
    conversations: piCount,
  });
  log('pi-session', piCount, 'conversations');
  sources.push({ source: 'codex-cli', location: path.join(HOME, '.codex'), status: exists(path.join(HOME, '.codex')) ? 'found-unparsed' : 'not-found', conversations: 0 });
}

// ---------------------------------------------------------------- Drive docs (fetched by an agent into scratch)
const SPEAKER = /^\s*(?:\*\*)?(You|User|Me|Human|Hanjo|Thomas|Tom|ChatGPT|GPT-?4o?|GPT|Assistant|AI|Claude2?|Claude|Gemini|Bard|Sophia|Kimi|Grok)(?:\*\*)?\s*(?:said)?\s*:\s*(.*)$/i;
const HUMAN = /^(you|user|me|human|hanjo|thomas|tom)$/i;
function ingestDrive() {
  const dir = path.join(SCRATCH, 'drive');
  const manifest = path.join(dir, 'manifest.jsonl');
  if (!exists(manifest)) { sources.push({ source: 'drive', location: dir, status: 'not-fetched', conversations: 0 }); return; }
  const seen = new Set(); let n = 0, instr = 0;
  for (const m of readLines(manifest)) {
    if (seen.has(m.id)) continue; seen.add(m.id);
    const f = path.join(dir, `${m.id}.txt`); if (!exists(f)) continue;
    const txt = fs.readFileSync(f, 'utf8');
    const turns = []; let cur = null;
    for (const line of txt.split(/\r?\n/)) {
      const mm = line.match(SPEAKER);
      if (mm) { cur = { role: HUMAN.test(mm[1]) ? 'user' : 'assistant', t: null, text: mm[2] || '', name: mm[1] }; turns.push(cur); }
      else if (cur) cur.text += '\n' + line;
    }
    const t0 = iso(m.createdTime);
    for (const t of turns) t.t = t0;
    const isChat = m.kind === 'chat-transcript' && turns.filter(t => t.role === 'user').length >= 1 && turns.some(t => t.role === 'assistant');
    const model = /claude/i.test(m.title) ? 'claude (web)' : /gemini/i.test(m.title) ? 'gemini (web)' : /gpt|chatgpt|sophia/i.test(m.title) ? 'chatgpt (web)' : 'unknown';
    if (isChat) {
      index.push(saveConversation({ source: 'drive-chat', model, id: m.id, title: m.title, project: 'drive', started: t0, ended: iso(m.modifiedTime), turns, extra: { url: m.viewUrl } }));
      n++;
    } else {
      // Unstructured doc: keep as a single document turn (instructions are what the user asks agents to follow).
      index.push(saveConversation({ source: m.kind === 'instructions' ? 'drive-instructions' : 'drive-doc', model, id: m.id, title: m.title, project: 'drive',
        started: t0, ended: iso(m.modifiedTime), turns: [{ role: m.kind === 'instructions' ? 'user' : 'system', t: t0, text: txt }], extra: { url: m.viewUrl, document: true } }));
      instr++;
    }
  }
  sources.push({ source: 'drive', location: 'Google Drive (fetched to D:\\claude-temp\\agents\\drive)', status: 'ingested', conversations: n, documents: instr });
}

// ---------------------------------------------------------------- run
const steps = {
  claude: ingestClaude,
  harvests: ingestHarvests,
  claudeweb: ingestClaudeWeb,
  chatgpt: ingestChatGPT,
  deepseek: ingestDeepSeek,
  runelite: ingestRuneLite,
  smile: ingestSmileReceipts,
  programs: ingestPrograms,
  copilot: ingestCopilot,
  others: ingestOthers,
  drive: ingestDrive,
};
for (const [k, fn] of Object.entries(steps)) if (want(k)) { const t0 = Date.now(); fn(); log(k, 'done in', ((Date.now() - t0) / 1000).toFixed(1), 's'); }

// Merge with previous entries for sources not re-run.
const ranSources = new Set(sources.map(s => s.source));
const ranConvSources = new Set(index.map(c => c.source));
const newFiles = new Set(index.map(c => c.file));
const finalIndex = [...prevIndex.filter(c => !newFiles.has(c.file)), ...index];
// A conversation in the store with no row, as after an index that was lost, is given its row from its own file.
const fromFiles = missingRows(CONV_DIR, finalIndex);
if (fromFiles.rows.length) { finalIndex.push(...fromFiles.rows); RUN.rowsFromFiles = fromFiles.rows.length; log(fromFiles.rows.length, 'rows made from their files'); }
let lastChecks = null; try { lastChecks = readJSON(path.join(OUT, 'store-checks.json')); } catch {}
const mended = mendRows(CONV_DIR, finalIndex, lastChecks);
if (mended.length) { RUN.rowsMended = mended.length; log(mended.length, 'rows made anew from their files, which the last check found unlike them'); }
if (fromFiles.unread.length) log(fromFiles.unread.length, 'files with no row could not be read', fromFiles.unread.slice(0, 5));
const finalSources = [...prevSources.filter(s => !ranSources.has(s.source)), ...sources];
finalIndex.sort((a, b) => String(a.started).localeCompare(String(b.started)));
const copies = nameCopies(finalIndex);
const bySource = {};
for (const c of finalIndex) bySource[c.source] = (bySource[c.source] || 0) + 1;
writeWhole(indexPath, { generated: new Date().toISOString(), total: finalIndex.length, copies, bySource, conversations: finalIndex });
writeWhole(sourcesPath, { generated: new Date().toISOString(), sources: finalSources }, true);
for (const write of afterIndex) write();
log('index', finalIndex.length, bySource, copies, 'of them a second copy of another');
// The text that a search of every turn reads is brought up to the store here, so a search has only to read it.
let searchText; { const t0 = Date.now(); try { searchText = ensureTextStore(); } catch (e) { searchText = { error: String(e.message || e).slice(0, 200) }; } searchText.seconds = Math.round((Date.now() - t0) / 100) / 10; log('search text', searchText); }
runLine({ total: finalIndex.length, searchText });
