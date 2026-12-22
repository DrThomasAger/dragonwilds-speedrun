// Shared search, repo listing, and Smile linter bridge for Smile CLI & MCP server.
// Portable across PCs: auto-discovers D:\projects or C:\Users\hanjo\Claude\Projects, and merges live local Antigravity transcripts with sangha-vault/agents.
import fs from 'node:fs';
import path from 'node:path';
import { execFileSync } from 'node:child_process';
import { fileURLToPath } from 'node:url';
import { StringDecoder } from 'node:string_decoder';
import { ROOT, OUT, TEMP_ROOT, HOME, readJSON, exists, iso } from './lib.mjs';
import { antigravityTurns, antigravityPrompt, antigravityNotice } from './more-programs.mjs';

const HERE = path.dirname(fileURLToPath(import.meta.url));

function firstExisting(candidates, fallback) {
  for (const c of candidates) {
    if (c && exists(c)) return c;
  }
  return fallback;
}

export const PROJECTS_DIR = firstExisting([
  process.env.SANGHA_PROJECTS_DIR,
  'D:\\projects',
  path.basename(path.resolve(ROOT, '..')).toLowerCase() === 'jagex'
    ? path.resolve(ROOT, '..', '..')
    : path.resolve(ROOT, '..'),
  path.join(HOME, 'Claude', 'Projects'),
  path.join(HOME, 'projects'),
], 'D:\\projects');

export const SMILE_REPO_DIR = firstExisting([
  process.env.SMILE_REPO_DIR,
  path.join(PROJECTS_DIR, 'Smile-Prompt-Language'),
  path.join(HOME, 'Claude', 'Projects', 'Smile'),
  path.join(HOME, 'Claude', 'Projects', 'smile'),
  'D:\\projects\\Smile-Prompt-Language',
  'D:\\labyrinth\\Github\\Smile-Prompt-Language',
  path.resolve(ROOT, '..', 'Smile-Prompt-Language'),
], path.join(PROJECTS_DIR, 'Smile-Prompt-Language'));

export const SMILE_VSCODE_DIR = path.join(SMILE_REPO_DIR, 'Smile for VS Code');
export const SMILE_LIBRARY_DIR = path.join(SMILE_REPO_DIR, 'Instance Library');

export const VAULT_DIR = firstExisting([
  process.env.SANGHA_VAULT_DIR,
  path.join(PROJECTS_DIR, 'sangha-vault'),
  'D:\\projects\\sangha-vault',
  path.resolve(ROOT, '..', 'sangha-vault'),
  path.join(HOME, 'Claude', 'Projects', 'V1CT0RY', 'V1CT0R10U5', 'From GitHub', 'sangha-vault'),
], path.join(PROJECTS_DIR, 'sangha-vault'));

export const BB_EXE = firstExisting([
  process.env.BB_EXE,
  'D:\\scoop\\shims\\bb.exe',
  path.join(HOME, 'scoop', 'shims', 'bb.exe'),
  path.join(HOME, 'AppData', 'Local', 'Microsoft', 'WinGet', 'Packages', 'Babashka.Babashka_Microsoft.Winget.Source_8wekyb3d8bbwe', 'bb.exe'),
  path.join(HOME, 'AppData', 'Local', 'Microsoft', 'WinGet', 'Links', 'bb.exe'),
  'C:\\ProgramData\\chocolatey\\bin\\bb.exe',
], 'bb');

export const SYNC_REPOS_SCRIPT = firstExisting([
  path.join(HERE, 'sync-all-repos.mjs'),
  'D:\\claude-temp\\sync-all-repos.mjs',
], path.join(HERE, 'sync-all-repos.mjs'));

// The one reader that writes the store. Another copy of this folder starts that same reader, since an earlier ingest.mjs
// beside it would write the index without the sources added since (2,753 conversations on 2026-12-22).
export const INGEST_SCRIPT = firstExisting([
  process.env.SANGHA_READER,
  path.join(HOME, 'Claude', 'Projects', 'V1CT0RY', 'V1CT0R10U5', 'From GitHub', 'dragonwilds-speedrun', 'scripts', 'agents', 'ingest.mjs'),
  path.join(HERE, 'ingest.mjs'),
], path.join(HERE, 'ingest.mjs'));
export const VAULT_SYNC_SCRIPT = path.join(VAULT_DIR, 'sync.mjs');

export function resolveKbDir() {
  if (exists(path.join(OUT, 'index.json'))) return OUT;
  const vaultAgents = path.join(VAULT_DIR, 'agents');
  if (exists(path.join(vaultAgents, 'index.json'))) return vaultAgents;
  return OUT;
}

let _localAgyCache = null;
let _localPiCache = null;

function walkJsonlFiles(dir) {
  const out = [];
  if (!exists(dir)) return out;
  let entries = [];
  try { entries = fs.readdirSync(dir, { withFileTypes: true }); } catch { return out; }
  for (const e of entries) {
    const p = path.join(dir, e.name);
    if (e.isDirectory()) out.push(...walkJsonlFiles(p));
    else if (e.isFile() && e.name.endsWith('.jsonl')) out.push(p);
  }
  return out;
}

function parseLocalPiSession(sfile, surface) {
  let raw;
  try { raw = fs.readFileSync(sfile, 'utf8'); } catch { return null; }
  const turns = [];
  let sid = path.basename(sfile, '.jsonl');
  let cwd = surface;
  let model = surface === 'opencode-session' ? 'opencode' : 'pi-coding-agent';
  for (const line of raw.split('\n')) {
    if (!line.trim()) continue;
    let r;
    try { r = JSON.parse(line); } catch { continue; }
    if (r.type === 'session') {
      if (r.id) sid = r.id;
      if (r.cwd) cwd = r.cwd;
    } else if (r.type === 'model_change' && r.modelId) {
      model = r.provider ? `${r.provider}/${r.modelId}` : r.modelId;
    } else if (r.type === 'message' && r.message) {
      const m = r.message;
      const role = m.role;
      const t = iso(r.timestamp || m.timestamp);
      const c = m.content;
      const txt = typeof c === 'string'
        ? c.trim()
        : Array.isArray(c)
          ? c.map(b => typeof b === 'string' ? b : (b?.text || '')).join('\n').trim()
          : '';
      if (txt && (role === 'user' || role === 'assistant')) {
        turns.push({ role, t, text: txt });
      }
    }
  }
  if (!turns.length) return null;
  const firstUser = turns.find(t => t.role === 'user');
  const started = turns.find(t => t.t)?.t || null;
  const ended = [...turns].reverse().find(t => t.t)?.t || null;
  return {
    source: surface,
    model,
    id: sid,
    file: `__local_pi__:${sfile}`,
    title: (firstUser?.text || sid).replace(/\s+/g, ' ').slice(0, 80),
    project: cwd,
    started,
    ended,
    turnsCount: turns.length,
    turnsData: turns,
  };
}

function getLocalPiConversations(existingIds) {
  if (!_localPiCache) {
    const found = [];
    const seenIds = new Set();
    const roots = [
      { dir: path.join(HOME, '.pi', 'agent', 'sessions'), surface: 'pi-session' },
      { dir: path.join(HOME, 'Claude', 'Projects', 'Ganapati', 'sessions'), surface: 'pi-session' },
    ];
    for (const { dir, surface } of roots) {
      for (const sfile of walkJsonlFiles(dir)) {
        const parsed = parseLocalPiSession(sfile, surface);
        if (parsed && !seenIds.has(parsed.id)) {
          seenIds.add(parsed.id);
          found.push(parsed);
        }
      }
    }
    _localPiCache = found;
  }
  return _localPiCache.filter(c => !existingIds.has(c.id));
}

function parseLocalAntigravityTranscript(tfile, convId, surface) {
  let raw;
  try { raw = fs.readFileSync(tfile, 'utf8'); } catch { return null; }
  const turns = [];
  const tools = {};
  const messages = antigravityTurns();
  for (const line of raw.split('\n')) {
    if (!line.trim()) continue;
    let r;
    try { r = JSON.parse(line); } catch { continue; }
    const t = iso(r.created_at);
    if (r.type === 'SYSTEM_MESSAGE' && r.source === 'SYSTEM') {
      const m = antigravityNotice(messages.message(r.content, convId), t);
      if (m) turns.push(m);
    } else if (r.type === 'USER_INPUT' && typeof r.content === 'string') {
      const txt = antigravityPrompt(r);
      if (txt) turns.push({ role: 'user', t, text: txt });
    } else if (r.type === 'PLANNER_RESPONSE') {
      messages.reply();
      if (typeof r.content === 'string' && r.content.trim()) {
        turns.push({ role: 'assistant', t, text: r.content.trim() });
      }
      for (const tc of r.tool_calls || []) {
        const nm = tc.name || 'tool';
        tools[nm] = (tools[nm] || 0) + 1;
        const argStr = JSON.stringify(tc.args || {}).slice(0, 260);
        turns.push({ role: 'tool', t, text: `${nm}: ${argStr}`, name: nm });
      }
    }
  }
  if (!turns.length) return null;
  const firstUser = turns.find(t => t.role === 'user' || t.role === 'agent');
  const started = turns.find(t => t.t)?.t || null;
  const ended = [...turns].reverse().find(t => t.t)?.t || null;
  return {
    source: surface,
    model: 'gemini-antigravity',
    id: convId,
    file: `__local_agy__:${tfile}`,
    title: (firstUser?.text || convId).replace(/\s+/g, ' ').slice(0, 80),
    project: surface,
    started,
    ended,
    turnsCount: turns.length,
    turnsData: turns,
  };
}

function getLocalAntigravityConversations(existingIds) {
  if (!_localAgyCache) {
    const found = [];
    const agBrainDirs = [
      { dir: path.join(HOME, '.gemini', 'antigravity', 'brain'), surface: 'antigravity' },
      { dir: path.join(HOME, '.gemini', 'antigravity-cli', 'brain'), surface: 'antigravity-cli' },
    ];
    for (const { dir, surface } of agBrainDirs) {
      if (!exists(dir)) continue;
      let entries = [];
      try { entries = fs.readdirSync(dir, { withFileTypes: true }); } catch { continue; }
      for (const d of entries) {
        if (!d.isDirectory()) continue;
        const tf = path.join(dir, d.name, '.system_generated', 'logs', 'transcript_full.jsonl');
        const tc = path.join(dir, d.name, '.system_generated', 'logs', 'transcript.jsonl');
        const useFile = exists(tf) ? tf : exists(tc) ? tc : null;
        if (!useFile) continue;
        const parsed = parseLocalAntigravityTranscript(useFile, d.name, surface);
        if (parsed) found.push(parsed);
      }
    }
    _localAgyCache = found;
  }
  return _localAgyCache.filter(c => !existingIds.has(c.id));
}

function loadIndex() {
  const kb = resolveKbDir();
  const p = path.join(kb, 'index.json');
  const base = exists(p) ? readJSON(p) : { total: 0, bySource: {}, conversations: [] };
  // messages between instances are filed under the session that wrote them, which is a conversation of its own
  const existingIds = new Set((base.conversations || []).filter(c => c.source !== 'instance-messages').map(c => c.id));
  const localAgy = getLocalAntigravityConversations(existingIds);
  for (const c of localAgy) existingIds.add(c.id);
  const localPi = getLocalPiConversations(existingIds);
  const localAll = [...localAgy, ...localPi];
  if (!localAll.length) return base;
  const bySource = { ...(base.bySource || {}) };
  const extraMeta = localAll.map(c => {
    bySource[c.source] = (bySource[c.source] || 0) + 1;
    return {
      file: c.file,
      source: c.source,
      model: c.model,
      id: c.id,
      title: c.title,
      started: c.started,
      ended: c.ended,
      project: c.project,
      turns: c.turnsCount,
    };
  });
  return {
    ...base,
    total: (base.total || 0) + extraMeta.length,
    bySource,
    conversations: [...(base.conversations || []), ...extraMeta],
  };
}

function readConvData(convDir, meta) {
  const fstr = String(meta.file || '');
  if (fstr.startsWith('__local_agy__:') || fstr.startsWith('__local_pi__:')) {
    const pool = fstr.startsWith('__local_agy__:') ? (_localAgyCache || []) : (_localPiCache || []);
    const localHit = pool.find(c => c.id === meta.id);
    if (localHit) {
      return {
        source: localHit.source,
        model: localHit.model,
        id: localHit.id,
        title: localHit.title,
        started: localHit.started,
        ended: localHit.ended,
        project: localHit.project,
        turns: localHit.turnsData,
      };
    }
    return null;
  }
  const fpath = path.join(convDir, meta.file);
  if (!exists(fpath)) return null;
  try { return readJSON(fpath); } catch { return null; }
}

export function getStats() {
  const kb = resolveKbDir();
  const idx = loadIndex();
  const memPath = path.join(kb, 'memory.json');
  const harvPath = path.join(kb, 'harvests.json');
  const srcPath = path.join(kb, 'sources.json');
  const repoReportPath = path.join(TEMP_ROOT, 'repo-sync-report.json');
  const memCount = exists(memPath) ? (readJSON(memPath).count || 0) : 0;
  const harvCount = exists(harvPath) ? (readJSON(harvPath).count || 0) : 0;
  const srcs = exists(srcPath) ? readJSON(srcPath).sources : [];
  const repoReport = exists(repoReportPath) ? readJSON(repoReportPath) : null;
  const repos = listRepos({ limit: 500 });
  return {
    kbSource: kb,
    generated: idx.generated || null,
    totalConversations: idx.conversations.filter(c => !c.copyOf).length,
    secondCopies: idx.conversations.filter(c => c.copyOf).length,
    bySource: idx.bySource || {},
    standingMemoryItems: memCount,
    instanceHarvestReports: harvCount,
    localGitRepos: repos.total,
    lastRepoSync: repoReport ? {
      completedAt: repoReport.completedAt,
      pulledCounts: repoReport.pulledCounts,
      clonedCounts: repoReport.clonedCounts,
      freeSpaceGB: repoReport.freeSpaceGB,
    } : null,
    sources: srcs.map(s => ({ source: s.source, status: s.status, conversations: s.conversations ?? s.files ?? 0, note: s.note })),
  };
}

// A source chosen by its own name is that source alone. Any other text finds each source that has it in its name.
const sourceNames = idx => new Set(idx.conversations.map(c => String(c.source || '').toLowerCase()));
function matchesSourceFilter(convSource, filter, names) {
  if (!filter || filter === 'all' || typeof filter !== 'string') return true;
  const f = filter.toLowerCase();
  const s = String(convSource || '').toLowerCase();
  if (f === 'claude') return s.startsWith('claude');
  return names?.has(f) ? s === f : s.includes(f);
}

// A second copy of a session, such as its harvest, is found when its own source is chosen by name, and otherwise the
// session's own entry is, which names its copies.
const secondCopy = (c, filter) => !!c.copyOf && String(filter || '').toLowerCase() !== String(c.source || '').toLowerCase();

// The word search as it was: opens every conversation file for each query. Kept so the store search below can be
// checked against it, and as the way to answer when the store has not been built.
export function searchConversationsScan({ query = '', source = 'all', project = '', role = '', limit = 15 } = {}) {
  const kb = resolveKbDir();
  const convDir = path.join(kb, 'conversations');
  const idx = loadIndex(), names = sourceNames(idx);
  const terms = String(query || '').toLowerCase().split(/\s+/).filter(Boolean);
  const projFilter = String(project || '').toLowerCase().trim();
  const maxResults = Math.max(1, Math.min(Number(limit) || 15, 100));

  const candidates = idx.conversations.filter(c => {
    if (!matchesSourceFilter(c.source, source, names) || secondCopy(c, source)) return false;
    if (projFilter && !String(c.project || '').toLowerCase().includes(projFilter)) return false;
    return true;
  });

  if (!terms.length) {
    const recent = [...candidates].sort((a, b) => String(b.ended || b.started || '').localeCompare(String(a.ended || a.started || ''))).slice(0, maxResults);
    return { totalMatched: candidates.length, returned: recent.length, results: recent };
  }

  const scored = [];
  for (const meta of candidates) {
    const hayMeta = `${meta.title || ''} ${meta.project || ''} ${meta.id || ''} ${meta.source || ''}`.toLowerCase();
    let metaHits = 0;
    for (const t of terms) if (hayMeta.includes(t)) metaHits++;

    let conv = null;
    if (String(meta.file || '').startsWith('__local_agy__:') || String(meta.file || '').startsWith('__local_pi__:')) {
      conv = readConvData(convDir, meta);
      if (!conv) continue;
      const rawLower = JSON.stringify(conv).toLowerCase();
      let allFound = true;
      for (const t of terms) {
        if (!hayMeta.includes(t) && !rawLower.includes(t)) { allFound = false; break; }
      }
      if (!allFound) continue;
    } else {
      const fpath = path.join(convDir, meta.file);
      if (!exists(fpath)) continue;
      let raw;
      try { raw = fs.readFileSync(fpath, 'utf8'); } catch { continue; }
      const rawLower = raw.toLowerCase();
      let allFound = true;
      for (const t of terms) {
        if (!hayMeta.includes(t) && !rawLower.includes(t)) { allFound = false; break; }
      }
      if (!allFound) continue;
      try { conv = JSON.parse(raw); } catch { continue; }
    }

    const snippets = [];
    let turnHits = 0;
    for (const turn of conv.turns || []) {
      if (role && turn.role !== role) continue;
      const tl = String(turn.text || '').toLowerCase();
      let matchedTerm = null;
      for (const t of terms) {
        if (tl.includes(t)) { matchedTerm = t; turnHits++; }
      }
      if (matchedTerm && snippets.length < 3) {
        const pos = tl.indexOf(matchedTerm);
        const start = Math.max(0, pos - 90);
        const excerpt = String(turn.text).slice(start, start + 260).replace(/\s+/g, ' ').trim();
        snippets.push({ role: turn.role, t: turn.t, excerpt: (start > 0 ? '…' : '') + excerpt });
      }
    }
    if (role && !turnHits) continue;
    const score = metaHits * 20 + Math.min(turnHits, 30) + (String(meta.source).startsWith('claude') ? 3 : 0);
    scored.push({
      score,
      id: meta.id,
      file: meta.file,
      source: meta.source,
      model: meta.model,
      project: meta.project,
      title: meta.title,
      started: meta.started,
      ended: meta.ended,
      turns: meta.turns,
      snippets,
    });
  }

  scored.sort((a, b) => b.score - a.score || String(b.ended || b.started || '').localeCompare(String(a.ended || a.started || '')));
  const top = scored.slice(0, maxResults);
  return { totalMatched: scored.length, returned: top.length, results: top };
}

// The text store: the turn texts of every conversation file in one JSON-lines file beside the index, one line per
// conversation with its file name, the file's modified time and size, and each turn's role, time and text. A word
// search reads this one file in pieces instead of opening each conversation file. The manifest beside it maps each
// file to the modified time and size it had when the store was written, so a changed file is found and the store
// is written again. Lines are written with JSON escapes, so one line is one conversation.
const TEXT_STORE = 'search-text.jsonl';
const TEXT_MANIFEST = 'search-text.manifest.json';

function textStorePaths(kb) {
  return { store: path.join(kb, TEXT_STORE), manifest: path.join(kb, TEXT_MANIFEST) };
}

function statOrNull(p) {
  try { return fs.statSync(p); } catch { return null; }
}

// Reads a file through in pieces, giving each complete line to fn. Multi-byte characters split between pieces are
// joined by StringDecoder, so no text is cut.
function forEachStoreLine(file, fn) {
  const fd = fs.openSync(file, 'r');
  const buf = Buffer.alloc(8 << 20);
  const dec = new StringDecoder('utf8');
  let carry = '';
  try {
    let n;
    while ((n = fs.readSync(fd, buf, 0, buf.length, null)) > 0) {
      const parts = (carry + dec.write(buf.subarray(0, n))).split('\n');
      carry = parts.pop();
      for (const p of parts) if (p) fn(p);
    }
    carry += dec.end();
    if (carry) fn(carry);
  } finally { fs.closeSync(fd); }
}

// Returns true when the store and its manifest match the conversation files of the index.
function textStoreFresh(kb, direct) {
  const { store, manifest } = textStorePaths(kb);
  if (!exists(store) || !exists(manifest)) return false;
  const have = readJSON(manifest) || {};
  for (const c of direct) {
    const st = statOrNull(path.join(kb, 'conversations', c.file));
    if (!st) continue;
    const m = have[c.file];
    if (!m || m[0] !== st.mtimeMs || m[1] !== st.size) return false;
  }
  return true;
}

// Gives fn each line of the text store as bytes, with the name of the conversation file the line begins with.
function forEachStoreBytes(file, fn) {
  const fd = fs.openSync(file, 'r'), buf = Buffer.alloc(8 << 20);
  let carry = [];
  const give = line => { const m = /^\{"f":("(?:[^"\\]|\\.)*")/.exec(line.toString('utf8', 0, Math.min(line.length, 2000))); if (m) fn(JSON.parse(m[1]), line); };
  try {
    let n;
    while ((n = fs.readSync(fd, buf, 0, buf.length, null)) > 0) {
      let at = 0, end;
      while ((end = buf.indexOf(10, at)) !== -1 && end < n) { give(carry.length ? Buffer.concat([...carry, buf.subarray(at, end)]) : buf.subarray(at, end)); carry = []; at = end + 1; }
      if (at < n) carry.push(Buffer.from(buf.subarray(at, n)));
    }
  } finally { fs.closeSync(fd); }
}

// Another program is writing the text now when a file being written beside it grew within the last minute. One that a
// stopped program left is taken away after ten minutes.
function textBeingWritten(kb) {
  let now = false;
  for (const f of fs.readdirSync(kb).filter(f => f.startsWith(TEXT_STORE + '.') && f.endsWith('.tmp'))) {
    const age = Date.now() - (statOrNull(path.join(kb, f))?.mtimeMs ?? 0);
    if (age < 60000) now = true; else if (age > 600000) try { fs.unlinkSync(path.join(kb, f)); } catch {}
  }
  return now;
}

// Writes the store from the conversation files of the index. The line of a file that is as it was is taken over from
// the store there is, so an hour's changes take seconds and only the first writing opens every file (194 s for 53,332
// on 2026-12-22). A file that cannot be read or parsed is left out. Each program writes under a name of its own and then
// puts its file in place, and one whose file cannot be put in place leaves the text another program put there.
function writeTextStore(kb, direct) {
  const { store, manifest } = textStorePaths(kb);
  const convDir = path.join(kb, 'conversations');
  const tmp = `${store}.${process.pid}.tmp`;
  const have = (exists(store) && exists(manifest) && readJSON(manifest)) || {};
  const out = fs.openSync(tmp, 'w');
  const written = {}, stats = new Map(direct.map(c => [c.file, statOrNull(path.join(convDir, c.file))]));
  let pending = [], kept = 0;
  const flush = () => { if (pending.length) { fs.writeSync(out, pending.join('')); pending = []; } };
  try {
    if (Object.keys(have).length) {
      let bytes = [], size = 0; const NL = Buffer.from('\n');
      const put = () => { if (size) { fs.writeSync(out, Buffer.concat(bytes)); bytes = []; size = 0; } };
      forEachStoreBytes(store, (file, line) => {
        const st = stats.get(file), m = have[file];
        if (!st || !m || m[0] !== st.mtimeMs || m[1] !== st.size || written[file]) return;
        bytes.push(Buffer.from(line), NL); size += line.length + 1; written[file] = m; kept++;
        if (size > 8 << 20) put();
      });
      put();
    }
    for (const c of direct) {
      const st = stats.get(c.file);
      if (!st || written[c.file]) continue;
      let conv;
      try { conv = JSON.parse(fs.readFileSync(path.join(convDir, c.file), 'utf8')); } catch { continue; }
      const turns = (conv.turns || []).map(t => ({ r: t.role, t: t.t, x: String(t.text || '') }));
      pending.push(JSON.stringify({ f: c.file, turns }) + '\n');
      written[c.file] = [st.mtimeMs, st.size];
      if (pending.length >= 500) flush();
    }
    flush();
  } finally { fs.closeSync(out); }
  try {
    fs.renameSync(tmp, store);
    fs.writeFileSync(tmp, JSON.stringify(written)); fs.renameSync(tmp, manifest);
  } catch (e) { try { fs.unlinkSync(tmp); } catch {} if (!exists(store)) throw e; }
  return { files: Object.keys(written).length, kept };
}

export function ensureTextStore() {
  const kb = resolveKbDir();
  const direct = loadIndex().conversations.filter(c => !isLocalFile(c.file));
  if (textStoreFresh(kb, direct)) return { built: false, files: direct.length };
  if (exists(textStorePaths(kb).store) && textBeingWritten(kb)) return { built: false, files: direct.length, beingWritten: true };
  return { built: true, ...writeTextStore(kb, direct) };
}

function isLocalFile(file) {
  const f = String(file || '');
  return f.startsWith('__local_agy__:') || f.startsWith('__local_pi__:');
}

// The word search over the text store. Scoring matches searchConversationsScan: the title, project, id and source
// of each conversation, then the turns with the terms in them, and the same snippets, role filter and order.
export function searchConversations({ query = '', source = 'all', project = '', role = '', limit = 15 } = {}) {
  const kb = resolveKbDir();
  const convDir = path.join(kb, 'conversations');
  const idx = loadIndex(), names = sourceNames(idx);
  const terms = String(query || '').toLowerCase().split(/\s+/).filter(Boolean);
  const projFilter = String(project || '').toLowerCase().trim();
  const maxResults = Math.max(1, Math.min(Number(limit) || 15, 100));

  const candidates = idx.conversations.filter(c => {
    if (!matchesSourceFilter(c.source, source, names) || secondCopy(c, source)) return false;
    if (projFilter && !String(c.project || '').toLowerCase().includes(projFilter)) return false;
    return true;
  });

  if (!terms.length) {
    const recent = [...candidates].sort((a, b) => String(b.ended || b.started || '').localeCompare(String(a.ended || a.started || ''))).slice(0, maxResults);
    return { totalMatched: candidates.length, returned: recent.length, results: recent };
  }

  const scored = [];
  // Scores one conversation from its meta and its turns, the same way the scan does.
  const score = (meta, turns) => {
    const hayMeta = `${meta.title || ''} ${meta.project || ''} ${meta.id || ''} ${meta.source || ''}`.toLowerCase();
    let metaHits = 0;
    for (const t of terms) if (hayMeta.includes(t)) metaHits++;
    const snippets = [];
    let turnHits = 0;
    for (const turn of turns) {
      if (role && turn.r !== role) continue;
      const tl = String(turn.x || '').toLowerCase();
      let matchedTerm = null;
      for (const t of terms) {
        if (tl.includes(t)) { matchedTerm = t; turnHits++; }
      }
      if (matchedTerm && snippets.length < 3) {
        const pos = tl.indexOf(matchedTerm);
        const start = Math.max(0, pos - 90);
        const excerpt = String(turn.x).slice(start, start + 260).replace(/\s+/g, ' ').trim();
        snippets.push({ role: turn.r, t: turn.t, excerpt: (start > 0 ? '…' : '') + excerpt });
      }
    }
    if (role && !turnHits) return null;
    return {
      score: metaHits * 20 + Math.min(turnHits, 30) + (String(meta.source).startsWith('claude') ? 3 : 0),
      id: meta.id, file: meta.file, source: meta.source, model: meta.model, project: meta.project, title: meta.title,
      started: meta.started, ended: meta.ended, turns: meta.turns, snippets,
    };
  };
  const allTermsIn = (meta, text) => {
    const hayMeta = `${meta.title || ''} ${meta.project || ''} ${meta.id || ''} ${meta.source || ''}`.toLowerCase();
    return terms.every(t => hayMeta.includes(t) || text.includes(t));
  };

  // Conversations of the local Antigravity and Pi transcripts are read as before.
  for (const meta of candidates) {
    if (!isLocalFile(meta.file)) continue;
    const conv = readConvData(convDir, meta);
    if (!conv) continue;
    const text = JSON.stringify(conv).toLowerCase();
    if (!allTermsIn(meta, text)) continue;
    const r = score(meta, (conv.turns || []).map(t => ({ r: t.role, t: t.t, x: String(t.text || '') })));
    if (r) scored.push(r);
  }

  // The conversation files: the store is written first if it is missing or out of date, then read once.
  const direct = idx.conversations.filter(c => !isLocalFile(c.file));
  if (!textStoreFresh(kb, direct)) writeTextStore(kb, direct);
  const byFile = new Map(candidates.filter(c => !isLocalFile(c.file)).map(c => [c.file, c]));
  if (byFile.size) {
    forEachStoreLine(textStorePaths(kb).store, line => {
      let rec;
      try { rec = JSON.parse(line); } catch { return; }
      const meta = byFile.get(rec.f);
      if (!meta) return;
      const text = rec.turns.map(t => t.x).join('\n').toLowerCase();
      if (!allTermsIn(meta, text)) return;
      const r = score(meta, rec.turns);
      if (r) scored.push(r);
    });
  }

  scored.sort((a, b) => b.score - a.score || String(b.ended || b.started || '').localeCompare(String(a.ended || a.started || '')));
  const top = scored.slice(0, maxResults);
  return { totalMatched: scored.length, returned: top.length, results: top };
}

// A file attached to a message can be 700,000 characters long. With a number of characters given, such a turn has that
// many of them, and its last line says how long the file is and where all of it is.
export const shortFile = (t, characters, file) => (t.role === 'attachment' && characters && t.text.length > characters
  ? { ...t, characters: t.text.length, text: `${t.text.slice(0, characters)}\n[the first ${characters} of ${t.text.length} characters, all of them in ${file}]` } : t);

// A model's thinking is beside the turn it came before. A program that asks for the turns alone has its number of characters.
export const withoutThinking = ({ thinking, ...t }) => (thinking ? { ...t, thinkingCharacters: thinking.length } : t);

export function getConversation(idOrFile, { maxTurns = 80, lastTurns = 0, fileCharacters = 0, thinking = true } = {}) {
  const q = String(idOrFile || '').trim();
  if (!q) throw new Error('Conversation id is required');
  const kb = resolveKbDir();
  const convDir = path.join(kb, 'conversations');
  const idx = loadIndex();
  const qLower = q.toLowerCase();
  // A file is that file. An id is the session's own entry, whatever other copies of the session have the same id.
  let hit = idx.conversations.find(c => c.file.toLowerCase() === qLower || c.file.toLowerCase() === `${qLower}.json`);
  if (!hit) {
    hit = idx.conversations.find(c => c.id.toLowerCase() === qLower) || idx.conversations.find(c => c.id.toLowerCase().startsWith(qLower));
    if (hit?.copyOf) hit = idx.conversations.find(c => c.file === hit.copyOf) || hit;
  }
  if (!hit) {
    const terms = qLower.split(/\s+/).filter(Boolean);
    hit = idx.conversations.find(c => {
      const t = String(c.title || '').toLowerCase();
      return terms.every(w => t.includes(w));
    });
  }
  if (!hit) throw new Error(`No conversation found matching "${q}"`);
  const conv = readConvData(convDir, hit);
  if (!conv) throw new Error(`Conversation file not readable for "${q}"`);
  const harvPath = path.join(kb, 'harvests.json');
  let harvest = null;
  if (exists(harvPath)) {
    const hs = readJSON(harvPath).harvests || [];
    harvest = hs.find(h => h.id === hit.id || h.id.startsWith(qLower) || (h.label && h.label.toLowerCase().includes(qLower))) || null;
  }
  const totalTurns = (conv.turns || []).length, shown = lastTurns ? conv.turns.slice(-lastTurns) : (conv.turns || []).slice(0, maxTurns);
  return {
    ...conv,
    totalTurns,
    turns: shown.map(t => shortFile(thinking ? t : withoutThinking(t), fileCharacters, path.join(convDir, hit.file))),
    truncatedTurns: totalTurns - shown.length,
    ...(harvest ? { harvestReport: harvest } : {}),
  };
}

// Who wrote a turn. A turn between instances has its writer and its reader as its name, a file has the name of the file,
// and a task another agent gave has that agent.
export function writerOf(t, conv) {
  if (t.role === 'attachment') return `Attached file ${t.name || 'without a name'}`;
  if (t.role === 'agent') return t.name || 'The agent that gave the task';
  if (t.role === 'user') return t.name || 'Hanjo';
  return conv.model || conv.source || 'Assistant';
}

export function continueConversation(idOrTitle, { maxTurns = 250, fileCharacters = 0 } = {}) {
  const conv = getConversation(idOrTitle, { maxTurns, fileCharacters });
  const dt = (conv.ended || conv.started || '').slice(0, 10) || 'date unknown';
  const label = `Chat from ${conv.source}, model ${conv.model || 'unknown'}, project ${conv.project || 'general'}, ${dt}, titled ${conv.title || conv.id}. Carry it on from its last turn as the same assistant, in the same manner, and say which service and account it came from if asked.`;
  const lines = [label, ''];
  for (const t of conv.turns || []) {
    // tools and their errors are left out, and so is a wording that was edited into another one, and a reply that
    // was stopped while the model was thinking, which has no words
    if (!String(t.text || '').trim()) continue;
    if (t.role === 'tool' || t.role === 'tool_error' || t.role === 'system' || t.name === 'edited') continue;
    const stamp = t.t ? `[${t.t.slice(11, 16)}] ` : '';
    lines.push(`${stamp}${writerOf(t, conv)}: ${t.text}`);
    lines.push('');
  }
  if (conv.harvestReport) {
    lines.push(`=== INSTANCE HARVEST REPORT (${conv.harvestReport.label}) ===`);
    lines.push(conv.harvestReport.summary);
  }
  return lines.join('\n');
}

export function searchMemory({ query = '', limit = 15 } = {}) {
  const kb = resolveKbDir();
  const terms = String(query || '').toLowerCase().split(/\s+/).filter(Boolean);
  const maxResults = Math.max(1, Math.min(Number(limit) || 15, 60));
  const memPath = path.join(kb, 'memory.json');
  const harvPath = path.join(kb, 'harvests.json');
  const items = [];

  if (exists(memPath)) {
    for (const m of readJSON(memPath).memory || []) {
      items.push({
        kind: m.type || 'memory',
        id: `${m.project}:${m.file}`,
        project: m.project,
        title: m.name || m.file,
        description: m.description || null,
        text: m.body || '',
      });
    }
  }
  if (exists(harvPath)) {
    for (const h of readJSON(harvPath).harvests || []) {
      items.push({
        kind: 'instance-harvest',
        id: h.id,
        project: h.project,
        title: h.agentName ? `${h.label} (${h.agentName})` : h.label,
        description: `Harvested ${h.started || ''}`,
        text: h.summary || '',
      });
    }
  }

  if (!terms.length) return { totalMatched: items.length, returned: Math.min(items.length, maxResults), results: items.slice(0, maxResults) };
  const matched = [];
  for (const it of items) {
    const hay = `${it.title} ${it.project} ${it.description || ''} ${it.text}`.toLowerCase();
    let hits = 0;
    let ok = true;
    for (const t of terms) {
      if (!hay.includes(t)) { ok = false; break; }
      hits += (String(it.title || '').toLowerCase().includes(t) ? 5 : 1);
    }
    if (!ok) continue;
    const pos = it.text.toLowerCase().indexOf(terms[0]);
    const start = pos >= 0 ? Math.max(0, pos - 80) : 0;
    matched.push({
      kind: it.kind,
      id: it.id,
      project: it.project,
      title: it.title,
      description: it.description,
      excerpt: it.text.slice(start, start + 450).trim(),
      score: hits,
    });
  }
  matched.sort((a, b) => b.score - a.score);
  return { totalMatched: matched.length, returned: Math.min(matched.length, maxResults), results: matched.slice(0, maxResults) };
}

export function listRepos({ filter = '', limit = 100 } = {}) {
  const f = String(filter || '').toLowerCase().trim();
  const repos = [];
  const seen = new Set();
  const scan = (root, depth = 2) => {
    if (!root || depth < 0 || !exists(root)) return;
    let entries;
    try { entries = fs.readdirSync(root, { withFileTypes: true }); } catch { return; }
    for (const e of entries) {
      if (!e.isDirectory() || e.isSymbolicLink() || e.name === 'node_modules' || e.name === '.git') continue;
      const p = path.join(root, e.name);
      const real = () => { try { return fs.realpathSync(p).toLowerCase(); } catch { return p.toLowerCase(); } };
      if (exists(path.join(p, '.git')) && !seen.has(real())) {
        seen.add(real());
        let remote = '';
        try {
          const cfg = fs.readFileSync(path.join(p, '.git', 'config'), 'utf8');
          remote = cfg.match(/\[remote "origin"\][\s\S]*?url\s*=\s*([^\r\n]+)/)?.[1]?.trim() || '';
        } catch {}
        if (!f || e.name.toLowerCase().includes(f) || p.toLowerCase().includes(f) || remote.toLowerCase().includes(f)) {
          repos.push({ name: e.name, path: p, remote });
        }
      }
      scan(p, depth - 1);
    }
  };
  for (const root of new Set([PROJECTS_DIR, path.join(HOME, 'Claude', 'Projects'), 'D:\\projects', 'D:\\labyrinth\\Github'])) {
    scan(root, 3);
  }
  repos.sort((a, b) => a.name.localeCompare(b.name));
  return { total: repos.length, returned: Math.min(repos.length, limit), repos: repos.slice(0, limit) };
}

export function smileTask(taskName, args = [], stdinText = null) {
  fs.mkdirSync(TEMP_ROOT, { recursive: true });
  const env = { ...process.env, TEMP: TEMP_ROOT, TMP: TEMP_ROOT };
  let tmpFile = null;
  try {
    const finalArgs = [...args];
    if (stdinText != null) {
      const cliTmp = path.join(TEMP_ROOT, 'smile-cli');
      fs.mkdirSync(cliTmp, { recursive: true });
      tmpFile = path.join(cliTmp, `input-${Date.now()}-${Math.random().toString(36).slice(2)}.smile`);
      fs.writeFileSync(tmpFile, stdinText, 'utf8');
      finalArgs.unshift(tmpFile);
    }
    const out = execFileSync(BB_EXE, [taskName, ...finalArgs], {
      cwd: SMILE_VSCODE_DIR,
      env,
      encoding: 'utf8',
      stdio: ['ignore', 'pipe', 'pipe'],
    });
    return { ok: true, output: out };
  } catch (e) {
    return {
      ok: false,
      exitCode: e.status ?? 1,
      output: (e.stdout?.toString() || '') + (e.stderr?.toString() || e.message || ''),
    };
  } finally {
    if (tmpFile && exists(tmpFile)) {
      try { fs.unlinkSync(tmpFile); } catch {}
    }
  }
}

export function runSync({ repos = true, cloneMissing = false, history = true, vault = true } = {}) {
  fs.mkdirSync(TEMP_ROOT, { recursive: true });
  const env = { ...process.env, TEMP: TEMP_ROOT, TMP: TEMP_ROOT, GIT_LFS_SKIP_SMUDGE: '1' };
  const out = {};
  if (repos && exists(SYNC_REPOS_SCRIPT)) {
    const syncArgs = [SYNC_REPOS_SCRIPT, ...(cloneMissing ? ['--clone-missing'] : [])];
    out.repos = execFileSync('node', syncArgs, { env, encoding: 'utf8', timeout: 600000 }).trim().split('\n').slice(-5).join('\n');
  }
  if (history && exists(INGEST_SCRIPT)) {
    out.history = execFileSync('node', [INGEST_SCRIPT], { env, encoding: 'utf8', timeout: 1500000, maxBuffer: 1 << 28 }).trim().split('\n').slice(-8).join('\n');
  }
  if (vault && exists(VAULT_SYNC_SCRIPT)) {
    out.vault = execFileSync('node', [VAULT_SYNC_SCRIPT], { cwd: path.dirname(VAULT_SYNC_SCRIPT), env, encoding: 'utf8', timeout: 120000 }).trim();
  }
  return out;
}
