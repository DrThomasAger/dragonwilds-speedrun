// (: SMILE (PROMPT SYSTEM) SYNTAX :)
// What eight readers found on 2026-12-22 that the store left out, each as a function of the text or rows alone.
// A task given to an Antigravity agent, the text of a file attached on claude.ai, the chats of OpenCode and VS Code in
// the places those programs keep them now, and the messages instances sent each other through the Pi folder.
const iso = t => { if (t == null || t === '') return null; const d = new Date(typeof t === 'number' && t < 1e12 ? t * 1000 : t); return isNaN(d) ? null : d.toISOString(); };
const UUID = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;

// ---- Antigravity. A message from another conversation comes as a SYSTEM_MESSAGE row of the source SYSTEM.
const MESSAGE = /\[Message\] timestamp=(\S+) sender=(\S+)(?: priority=\S+)?(?: content=)?([\s\S]*?)\s*(?:<\/SYSTEM_MESSAGE>\s*)?$/;
export function antigravityMessage(content) {
  const m = MESSAGE.exec(String(content || ''));
  return m && m[3].trim() ? { t: iso(m[1]), sender: m[2], text: m[3].trim() } : null;
}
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
const FILE_TOOLS = new Set(['artifacts', 'create_file']);
export function claudeWebTurns(m) {
  const t = iso(m.created_at), out = [];
  for (const a of m.attachments || []) if (String(a.extracted_content || '').trim()) out.push({ role: 'attachment', t, text: a.extracted_content, name: a.file_name || 'attached file' });
  const text = m.text || (Array.isArray(m.content) ? m.content.map(p => p.text || '').join('\n') : '');
  if (String(text).trim()) out.push({ role: m.sender === 'human' ? 'user' : 'assistant', t, text });
  for (const p of Array.isArray(m.content) ? m.content : []) {
    if (p.type !== 'tool_use') continue;
    const i = p.input || {}, whole = FILE_TOOLS.has(p.name) && (i.content ?? i.file_text ?? i.new_str);
    const what = i.title || i.description || i.query || i.command || i.path || i.url || '';
    out.push({ role: 'tool', t, name: p.name, text: whole ? `${p.name}: ${what}\n${whole}` : `${p.name}: ${String(what || JSON.stringify(i)).slice(0, 300)}` });
  }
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
          turns.push({ role: failed ? 'tool_error' : 'tool', t, name: n, text: failed ? `${n}: ${String(x.state.error || '').slice(0, 600)}` : `${n}: ${String(x.state?.title || JSON.stringify(x.state?.input || {})).slice(0, 300)}` }); }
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
const TEXT = ['text', 'body', 'smile', 'words', 'message', 'summary'], WHO = new Set(['from', 'to', 'at', 'ts', 'timestamp', 'act', 'kind', 'type', 'id', 'conversation-id', 'conversation_id']);
const words = v => v == null ? '' : typeof v === 'string' ? v : JSON.stringify(v);
export function messageRows(text) {
  let list, unread = 0;
  if (/^\s*\[\s*(\{:|\])/.test(text)) list = readEdn(text);
  else list = String(text).split(/\r?\n/).filter(l => l.trim()).map(l => { try { return JSON.parse(l); } catch { unread++; return null; } });
  const rows = list.filter(m => m && typeof m === 'object' && !Array.isArray(m)).map(m => {
    const said = TEXT.map(k => m[k]).find(v => words(v).trim()), rest = Object.fromEntries(Object.entries(m).filter(([k, v]) => !WHO.has(k) && v != null));
    const id = [m['conversation-id'], m.conversation_id].find(v => typeof v === 'string' && v.trim());
    return { from: words(m.from) || words(m.role) || 'an instance', to: words(m.to) || 'all', at: iso(m.at ?? m.timestamp ?? m.ts), act: words(m.act ?? m.kind ?? m.type), id: id || null, text: words(said) || JSON.stringify(rest) };
  });
  return { rows, unread };
}
// The messages instances wrote to each other, one conversation for each conversation id, and one for each file for those
// without. The same words of the same writer in two files are one turn.
export function messageConversations(channels, person = /^hanjo\b/i) {
  const by = new Map(), had = new Set();
  for (const { channel, rows } of channels) for (const m of rows) {
    const same = JSON.stringify([m.from, m.at, m.text]); if (had.has(same)) continue; had.add(same);
    const id = m.id || channel; if (!by.has(id)) by.set(id, []);
    by.get(id).push({ role: person.test(m.from) ? 'user' : 'agent', t: m.at, text: m.text, name: `${m.from} to ${m.to}${m.act ? ', ' + m.act : ''}`.slice(0, 200) });
  }
  return [...by].map(([id, list]) => {
    const turns = list.map((t, i) => [t, i]).sort(([a, i], [b, j]) => (a.t && b.t ? a.t.localeCompare(b.t) : 0) || i - j).map(x => x[0]);
    return { source: 'instance-messages', model: null, id, title: channels.some(c => c.channel === id) ? id : turns[0].text.replace(/\s+/g, ' ').slice(0, 80), project: 'messages between instances', turns };
  });
}
