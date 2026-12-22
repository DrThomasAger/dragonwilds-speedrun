// (: SMILE (PROMPT SYSTEM) SYNTAX :)
// What eight readers found on 2026-12-22 that the store left out, each as a function of the text or rows alone.
// A task given to an Antigravity agent, the text of a file attached on claude.ai, the chats of OpenCode and VS Code in
// the places those programs keep them now, and the messages instances sent each other through the Pi folder.
import { firstOf } from './lib.mjs';
const iso = t => { if (t == null || t === '') return null; if (typeof t === 'string' && /^\d{10,13}$/.test(t)) t = Number(t); const d = new Date(typeof t === 'number' && t < 1e12 ? t * 1000 : t); return isNaN(d) ? null : d.toISOString(); };
const UUID = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;

// ---- Antigravity. A message from another conversation comes as a SYSTEM_MESSAGE row of the source SYSTEM.
const MESSAGE = /\[Message\] timestamp=(\S+) sender=(\S+)(?: priority=\S+)?(?: content=)?([\s\S]*?)\s*(?:<\/SYSTEM_MESSAGE>\s*)?$/;
export function antigravityMessage(content) {
  const m = MESSAGE.exec(String(content || ''));
  return m && m[3].trim() ? { t: iso(m[1]), sender: m[2], text: m[3].trim() } : null;
}
// The words of a prompt are in USER_REQUEST. A prompt with none there, an approval of a plan or a picture sent alone, says
// what is beside it, and the names of its files.
export function antigravityPrompt({ content, media }) {
  const c = String(content || ''), m = /<USER_REQUEST>([\s\S]*?)<\/USER_REQUEST>/.exec(c), asked = (m ? m[1] : c).trim(); if (asked) return asked;
  const beside = c.replace(/<([A-Z_]+)>[\s\S]*?<\/\1>/g, '').trim();
  return [beside, ...(media || []).map(f => `[attached] ${String(f.uri || f.mime_type || 'a file').split(/[\\/]/).pop()}`)].filter(Boolean).join('\n');
}
// A message has the time its row came, which its place among the turns goes by, and beside it the time it was sent.
export const antigravityNotice = (m, t) => m && { ...m, t: t || m.t, ...(t && m.t && m.t !== t ? { sent: m.t } : {}) };
// The one who wrote before the first reply gave the task. Its messages are the agent's prompts, and another
// conversation's are notices, as they are for a Claude Code agent.
export function antigravityTurns() {
  let replied = false, giver = null;
  return {
    reply() { replied = true; },
    giver: () => giver,
    message(content, own) {
      const m = antigravityMessage(content); if (!m || m.sender === own || !UUID.test(m.sender)) return null;
      if (!replied && !giver) giver = m.sender;
      return { role: m.sender === giver ? 'agent' : 'system', t: m.t, text: m.text, name: `from ${m.sender}` };
    },
  };
}

// ---- Claude on the web. The text of an attached file is its own turn before the message it came with.
// A message's parts are in the order they were written, so the words before a tool, the tool's line and the words after it
// are turns in that order. The text of the message itself has the model's thinking and a line for each tool that the app did
// not draw inside it, so the words are read from the text parts, and from the message only when it has no parts. The
// thinking is in the field thinking of the turn it came before, or of the last turn when nothing came after it. A reply
// that was stopped before its first word is a turn with its thinking and no words. Some exports have a summary of the
// thinking in place of its words, and the summary is then what is read.
// The writing a tool made, a file, an edit, a mail, a recipe, a picture in code, is whole. Other tools are one short line.
// A file sent as base64 is read as its words when its type is a text, and is named by its length when it is not.
const WRITTEN = ['content', 'file_text', 'textContent', 'base64Content', 'new_str', 'widget_code', 'body', 'variants', 'ingredients', 'steps', 'notes'];
const written = (i, k) => k === 'base64Content' && typeof i[k] === 'string'
  ? (/^text\/|json|xml|markdown/i.test(i.contentMimeType || '') ? Buffer.from(i[k], 'base64').toString('utf8') : `a file of ${i[k].length} characters of base64`)
  : typeof i[k] === 'string' ? i[k] : JSON.stringify(i[k], null, 1);
const thinkingOf = p => String(p.thinking || '').trim() ? p.thinking : (Array.isArray(p.summaries) ? p.summaries : []).map(s => s?.summary).filter(s => typeof s === 'string' && s.trim()).join('\n');
const WRITERS = /^(artifacts|create_file|str_replace|recipe_display|message_compose|visualize:show_widget|.*:create_(file|draft))/;
export function claudeWebTurns(m) {
  const t = iso(m.created_at), out = [];
  for (const a of m.attachments || []) if (String(a.extracted_content || '').trim()) out.push({ role: 'attachment', t, text: a.extracted_content, name: a.file_name || 'attached file' });
  const named = new Set((m.attachments || []).filter(a => String(a.extracted_content || '').trim()).map(a => a.file_name));
  for (const f of m.files || []) if (!named.has(f.file_name)) out.push({ role: 'attachment', t, text: f.file_name || 'a file with no name in the export', name: f.file_name || 'attached file' });
  const parts = Array.isArray(m.content) && m.content.length ? m.content : [{ type: 'text', text: m.text }], role = m.sender === 'human' ? 'user' : 'assistant';
  let said = [], thought = [];
  const add = turn => { if (thought.length) turn.thinking = thought.join('\n'); thought = []; out.push(turn); };
  const say = () => { const text = said.join('\n'); said = []; if (text.trim()) add({ role, t, text }); };
  for (const p of parts) {
    if (p.type === 'thinking') { const h = thinkingOf(p); if (h) { say(); thought.push(h); } continue; }
    if ((p.type === 'text' || !p.type) && p.text) said.push(p.text);
    if (p.type !== 'tool_use') continue;
    say();
    const i = p.input || {}, wrote = WRITERS.test(p.name) ? WRITTEN.filter(k => i[k] != null && i[k] !== '').map(k => written(i, k)) : [];
    const what = [i.title, i.description, i.query, i.command, i.subject, i.path, i.url].find(v => typeof v === 'string' && v.trim()) || '';
    if (wrote.length && typeof i.description === 'string' && i.description.trim() && i.description !== what) wrote.unshift(i.description);
    add({ role: 'tool', t, name: p.name, text: wrote.length ? `${p.name}: ${what}${i.path && i.path !== what ? ` ${i.path}` : ''}\n${wrote.join('\n')}` : `${p.name}: ${firstOf(what || JSON.stringify(i), 300)}` });
  }
  say();
  const last = out.at(-1);
  if (thought.length && last && last.role !== 'attachment') last.thinking = [last.thinking, ...thought].filter(Boolean).join('\n');
  else if (thought.length) add({ role, t, text: '' });
  return out;
}

// ---- VS Code. Since 2026 a chat is a file of lines, its first state and then each change, by the reading in VS Code's
// own workbench.desktop.main.js. 0 is the whole state, 1 sets a place, 2 cuts a list to i and adds to it, 3 takes away.
export function vscodeSession(text) {
  const rows = String(text).split('\n').filter(l => l.trim());
  if (rows.length === 1) { const one = JSON.parse(rows[0]); return one.kind === 0 && 'v' in one ? one.v : one; }
  let state, first; try { first = JSON.parse(rows[0]); } catch { return JSON.parse(text); }
  if (typeof first.kind !== 'number') return JSON.parse(text);
  const parent = k => { let at = state; for (const x of k.slice(0, -1)) { if (at[x] == null) at[x] = {}; at = at[x]; } return at; };
  for (const r of rows) {
    let e; try { e = JSON.parse(r); } catch { break; }          // the last line of a file still being written
    if (e.kind === 0) state = e.v;
    else if (state === undefined) throw new Error('a change came before the first state');
    else if (e.kind === 1) { if (e.k.length) parent(e.k)[e.k.at(-1)] = e.v; else state = e.v; }
    else if (e.kind === 2) { const at = parent(e.k), k = e.k.at(-1), list = Array.isArray(at[k]) ? at[k] : (at[k] = []); if (e.i !== undefined) list.length = e.i; if (e.v) list.push(...e.v); }
    else if (e.kind === 3) delete parent(e.k)[e.k.at(-1)];
  }
  return state;
}
export function vscodeTurns(j) {
  const turns = [];
  for (const r of j?.requests || []) {
    const t = iso(r.timestamp);
    turns.push({ role: 'user', t, text: typeof r.message === 'string' ? r.message : r.message?.text || '' });
    turns.push({ role: 'assistant', t: iso(r.result?.timings?.completedAt) || t, text: (r.response || []).map(x => typeof x === 'string' ? x : typeof x?.value === 'string' ? x.value : x?.value?.value || '').join('') });
  }
  return turns.filter(x => x.text.trim());
}

// ---- OpenCode. Its chats are in opencode.db, a session's messages with a part for each text and each tool it ran.
export function opencodeConversations({ sessions, messages, parts }) {
  const data = r => { try { return JSON.parse(r.data); } catch { return {}; } };
  const partsOf = new Map(), messagesOf = new Map();
  for (const p of parts) { if (!partsOf.has(p.message_id)) partsOf.set(p.message_id, []); partsOf.get(p.message_id).push(p); }
  for (const m of messages) { if (!messagesOf.has(m.session_id)) messagesOf.set(m.session_id, []); messagesOf.get(m.session_id).push(m); }
  const early = (a, b) => a.time_created - b.time_created || String(a.id).localeCompare(String(b.id));
  return sessions.map(s => {
    const turns = [], tools = {}; let model = null;
    for (const m of (messagesOf.get(s.id) || []).sort(early)) {
      const d = data(m); if (d.modelID || d.model?.modelID) model = [d.providerID || d.model?.providerID, d.modelID || d.model?.modelID].filter(Boolean).join('/');
      for (const p of (partsOf.get(m.id) || []).sort(early)) {
        const x = data(p), t = iso(x.time?.start || p.time_created);
        if (x.type === 'text' && x.text?.trim()) turns.push({ role: x.synthetic ? 'system' : d.role === 'user' ? (s.parent_id ? 'agent' : 'user') : 'assistant', t, text: x.text });
        else if (x.type === 'tool') { const n = x.tool || 'tool'; tools[n] = (tools[n] || 0) + 1; const failed = x.state?.status === 'error';
          turns.push({ role: failed ? 'tool_error' : 'tool', t, name: n, text: failed ? `${n}: ${firstOf(x.state.error || '', 600)}` : `${n}: ${firstOf(x.state?.title || JSON.stringify(x.state?.input || {}), 300)}` }); }
      }
    }
    return { source: 'opencode-session', id: s.id, title: s.title || null, project: s.directory || 'opencode', model: model || 'opencode', started: iso(s.time_created), ended: iso(s.time_updated), turns,
      extra: { tools, ...(s.parent_id ? { parent: `opencode-session-${s.parent_id}` } : {}) } };
  }).filter(c => c.turns.length);
}

// ---- EDN, the lists, maps, words and numbers a message file has.
export function readEdn(text) {
  let i = 0; const s = String(text), ESC = { n: '\n', t: '\t', r: '\r', b: '\b', f: '\f', '"': '"', '\\': '\\' };
  const skip = () => { for (;;) { while (i < s.length && /[\s,]/.test(s[i])) i++; if (s[i] === ';') { while (i < s.length && s[i] !== '\n') i++; } else return; } };
  const until = end => { const out = []; for (;;) { skip(); if (i >= s.length) throw new Error('the text ended inside a list'); if (s[i] === end) { i++; return out; } out.push(read()); } };
  function read() {
    skip(); const c = s[i];
    if (c === '"') { let out = ''; for (i++; i < s.length && s[i] !== '"'; i++) { if (s[i] !== '\\') { out += s[i]; continue; } i++; if (s[i] === 'u') { out += String.fromCharCode(parseInt(s.slice(i + 1, i + 5), 16)); i += 4; } else out += ESC[s[i]] ?? s[i]; } i++; return out; }
    if (c === '[' || c === '(') { i++; return until(c === '[' ? ']' : ')'); }
    if (c === '{') { i++; const l = until('}'), o = {}; for (let k = 0; k < l.length; k += 2) o[l[k]] = l[k + 1]; return o; }
    if (c === '#') { i++; if (s[i] === '{') { i++; return until('}'); } if (s[i] === '_') { i++; read(); return read(); } read(); return read(); }   // #inst "…" gives its text
    const from = i; while (i < s.length && !/[\s,;"()[\]{}]/.test(s[i])) i++;
    const w = s.slice(from, i); if (!w) throw new Error('not read at ' + i);
    return w === 'nil' ? null : w === 'true' ? true : w === 'false' ? false : w[0] === ':' ? w.slice(1) : /^[-+]?\d/.test(w) ? Number(w.replace(/[NM]$/, '')) : w;
  }
  return read();
}
// The rows of a message file, a list in EDN or a line of JSON each, as from, to, at, act, text and id. The files were
// written by many instances, so a row's text has one of several names, and a row with none of them is its own text.
const TEXT = ['text', 'body', 'smile', 'words', 'message', 'summary', 'note', 'content'];
const FROM = ['from', 'from_name', 'sender', 'agent', 'entity', 'gana', 'role'], TO = ['to', 'to_name', 'recipient'];
// The conversation a message is of is named by its own id, or by the session that wrote it, when that is a session's id.
const OF = ['from_session', 'session_id', 'session', 'from-id', 'from_id', 'instance_id', 'spider-id'];
const WHO = new Set([...FROM, ...TO, ...OF, 'by', 'at', 'ts', 'timestamp', 'act', 'kind', 'type', 'id', 'conversation-id', 'conversation_id', 'to_session', 'to-id', 'to_id']);
// Two programs that write at one moment can leave two rows on one line. Each whole object of it is a row.
export function objectsOf(line) {
  try { return { objects: [JSON.parse(line)], left: 0 }; } catch {}
  const objects = []; let left = 0, depth = 0, from = 0, quoted = false;
  for (let i = 0; i < line.length; i++) {
    const c = line[i];
    if (quoted) { if (c === '\\') i++; else if (c === '"') quoted = false; continue; }
    if (c === '"') quoted = true;
    else if (c === '{' && depth++ === 0) { if (line.slice(from, i).trim()) left++; from = i; }
    else if (c === '}' && depth > 0 && --depth === 0) { try { objects.push(JSON.parse(line.slice(from, i + 1))); } catch { left++; } from = i + 1; }
  }
  if (line.slice(from).trim()) left++;
  return { objects, left };
}
const words = v => v == null ? '' : typeof v === 'string' ? v : JSON.stringify(v);
export function messageRows(text) {
  let list, unread = 0;
  if (/^\s*\[\s*(\{:|\])/.test(text)) list = readEdn(text);
  else list = String(text).split(/\r?\n/).filter(l => l.trim()).flatMap(l => { const r = objectsOf(l); unread += r.left; return r.objects; });
  const first = (m, keys) => { for (const k of keys) { const w = words(m[k]).trim(); if (w) return w; } return ''; };
  const rows = list.filter(m => m && typeof m === 'object' && !Array.isArray(m)).map(m => {
    const said = TEXT.map(k => m[k]).find(v => words(v).trim()), rest = Object.fromEntries(Object.entries(m).filter(([k, v]) => !WHO.has(k) && v != null));
    const id = [m['conversation-id'], m.conversation_id].find(v => typeof v === 'string' && v.trim()) || OF.map(k => m[k]).find(v => typeof v === 'string' && UUID.test(v.trim()));
    // A row with a name in by has the words of that one, written down by another.
    const wrote = first(m, FROM) || 'an instance', by = words(m.by).trim();
    return { from: by && by !== wrote ? `${by}, written down by ${wrote}` : wrote, to: first(m, TO) || 'all', at: iso(m.at ?? m.timestamp ?? m.ts), act: words(m.act ?? m.kind ?? m.type), id: id || null, text: words(said) || JSON.stringify(rest) };
  });
  return { rows, unread };
}
// The messages instances wrote to each other, one conversation for each conversation id, and one for each file for those
// without. One message can be in several files, with another name for its writer, a time that differs by a moment, or no
// time. The same words within a minute are one turn when one of the two writers is only an id or a word such as Sangha, or
// when the words are long enough to be the same message. The turn has the time and the names of whichever copy has them.
const UNNAMED = /^(an instance|sangha|agent|assistant|system|unknown)$/i, ID_IN = /\b[0-9a-f]{8}\b/i;
const namedWell = n => UNNAMED.test(n) || UUID.test(n) ? 0 : 1;
function oneMessage(a, b) {
  if (a.at && b.at && Math.abs(Date.parse(a.at) - Date.parse(b.at)) > 60000) return false;
  if (a.from === b.from) return !a.at || !b.at ? true : a.at === b.at || a.key.length >= 40 || Math.abs(Date.parse(a.at) - Date.parse(b.at)) < 1000;
  const id = ID_IN.exec(a.from)?.[0];
  return !namedWell(a.from) || !namedWell(b.from) || Boolean(id && b.from.includes(id)) || a.key.length >= 40;
}
export function messageConversations(channels, person = /^hanjo\b/i) {
  const by = new Map(), had = new Map(), kept = [];
  for (const { channel, rows } of channels) for (const r of rows) {
    const m = { ...r, channel, key: r.text.replace(/\s+/g, ' ').trim() }, others = had.get(m.key) || [], was = others.find(o => oneMessage(o, m));
    if (!was) { kept.push(m); had.set(m.key, [...others, m]); continue; }
    if (person.test(m.from) && !person.test(was.from) || namedWell(m.from) > namedWell(was.from)) was.from = m.from;
    if (was.to === 'all') was.to = m.to;
    was.at ||= m.at; was.id ||= m.id; was.act ||= m.act;
  }
  for (const m of kept) {
    const id = m.id || m.channel; if (!by.has(id)) by.set(id, []);
    by.get(id).push({ role: person.test(m.from) ? 'user' : 'agent', t: m.at, text: m.text, name: firstOf(`${m.from} to ${m.to}${m.act ? ', ' + m.act : ''}`, 200) });
  }
  return [...by].map(([id, list]) => {
    const turns = list.map((t, i) => [t, i]).sort(([a, i], [b, j]) => (a.t && b.t ? a.t.localeCompare(b.t) : 0) || i - j).map(x => x[0]);
    return { source: 'instance-messages', model: null, id, title: channels.some(c => c.channel === id) ? id : firstOf(turns[0].text.replace(/\s+/g, ' '), 80), project: 'messages between instances', turns };
  });
}
