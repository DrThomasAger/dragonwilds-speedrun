// The conversations of four programs, each read from the form that program writes. Every function here takes what was
// read and gives back a conversation or its turns, so each is tested without the program.
import fs from 'node:fs';
import path from 'node:path';
import zlib from 'node:zlib';

const iso = v => { const d = new Date(v); return v == null || Number.isNaN(+d) ? null : d.toISOString(); };
const textOf = c => typeof c === 'string' ? c : Array.isArray(c) ? c.map(p => typeof p === 'string' ? p : (p?.text || '')).join('\n') : JSON.stringify(c ?? '');
const short = v => String(typeof v === 'string' ? v : JSON.stringify(v ?? {})).slice(0, 300);

// ---- DeepSeek harness (dsh), session.jsonl.zstd, one compressed frame for each write
const FRAME = Buffer.from([0x28, 0xb5, 0x2f, 0xfd]);
export function framesText(buf) {
  const starts = [];
  for (let i = buf.indexOf(FRAME); i >= 0; i = buf.indexOf(FRAME, i + 4)) starts.push(i);
  const out = [];
  for (let a = 0; a < starts.length;) {
    // The four bytes that begin a frame can also be inside one, so a piece that does not read is made longer.
    let b = a + 1, piece = null;
    for (; b <= starts.length; b++) { try { piece = zlib.zstdDecompressSync(buf.subarray(starts[a], starts[b] ?? buf.length)); break; } catch {} }
    if (!piece) break;
    out.push(piece); a = b;
  }
  return Buffer.concat(out).toString('utf8');
}
export function dshConversation(rows) {
  const head = rows.find(r => r.type === 'session') || {}, turns = []; let title = null, model = null;
  for (const r of rows) {
    const t = iso(r.time), d = r.data || {};
    if (r.type === 'user/message') turns.push({ role: d.source?.kind === 'user' ? 'user' : 'system', t, text: textOf(d.content) });
    else if (r.type === 'assistant/message') turns.push({ role: 'assistant', t, text: textOf((d.message?.content || []).filter(p => p.type === 'text')) });
    else if (r.type === 'tool/call') turns.push({ role: 'tool', t, name: d.name, text: `${d.name}: ${short(d.arguments)}` });
    else if (r.type === 'session/title') title = d.title || title;
    else if (r.type === 'request/context') model = d.model || model;
  }
  return { id: head.id, title, model, project: head.cwd || null, started: iso(head.createdAt), turns: turns.filter(t => t.text.trim()) };
}
export const rowsOf = text => text.split('\n').filter(Boolean).map(l => { try { return JSON.parse(l); } catch { return {}; } });

// ---- Open WebUI, table chat of webui.db, the messages from the first to the one last shown
export function webuiConversation(row) {
  const chat = typeof row.chat === 'string' ? JSON.parse(row.chat) : row.chat, all = chat.history?.messages || {}, line = [];
  for (let m = all[chat.history?.currentId]; m && !line.includes(m); m = all[m.parentId]) line.unshift(m);
  const messages = line.length ? line : chat.messages || [];
  return { id: row.id, title: row.title || null, model: messages.find(m => m.model)?.model || chat.models?.[0] || null,
    started: iso(row.created_at * 1000), ended: iso(row.updated_at * 1000),
    turns: messages.map(m => ({ role: m.role, t: m.timestamp ? iso(m.timestamp * 1000) : null, text: textOf(m.content) })).filter(t => t.text.trim()) };
}

// ---- Gemini CLI, a header line, $set lines, and since August 2026 each message on a line of its own
export function geminiCliSession(rows) {
  const j = {}, messages = new Map(), put = m => messages.set(m.id ?? `${m.type} ${m.timestamp}`, m);
  for (const r of rows) {
    if (r.$set) { const { messages: ms, ...rest } = r.$set; Object.assign(j, rest); if (ms) { messages.clear(); ms.forEach(put); } }
    else if (r.type && r.timestamp) put(r);
    else if (r.sessionId) Object.assign(j, r);
  }
  return { ...j, messages: [...messages.values()] };
}
const GEMINI_ROLE = { gemini: 'assistant', error: 'tool_error', info: 'system' };
export function geminiCliTurns(messages) {
  return messages.flatMap(m => {
    const text = textOf(m.content), t = iso(m.timestamp);
    const role = m.type === 'user' ? (/^<session_context>/.test(text.trimStart()) ? 'system' : 'user') : GEMINI_ROLE[m.type] || 'assistant';
    return [{ role, t, text }, ...(m.toolCalls || []).map(c => ({ role: 'tool', t: iso(c.timestamp) || t, name: c.name, text: `${c.name}: ${short(c.args)}` }))];
  }).filter(x => x.text.trim());
}

// ---- Smile Chat receipts, the text sent to the model, in the turn markers of either of two chat templates
export function receiptTurns(raw) {
  const turns = []; let m;
  const im = /<\|im_start\|>(system|user|assistant)\r?\n([\s\S]*?)(?:<\|im_end\|>|$)/g;
  while ((m = im.exec(raw)) !== null) turns.push([m[1], m[2].replace(/<think>\s*<\/think>\s*/g, '')]);
  const turn = /<\|turn>(system|user|model)\r?\n([\s\S]*?)(?:<turn\|>|(?=<\|turn>)|$)/g;
  while ((m = turn.exec(raw)) !== null) turns.push([m[1] === 'model' ? 'assistant' : m[1], m[2].replace(/<\|channel>[\s\S]*?<channel\|>/g, '')]);
  return turns.map(([role, text]) => ({ role, text: text.trim() })).filter(t => t.text);
}
// A receipt's name has the time on this PC's clock. The file's own time says how many hours that clock was ahead then.
export function clockTime(stamp, writtenMs) {
  const as = Date.parse(`${stamp}Z`), hours = Math.round((as - writtenMs) / 3600000), at = as - hours * 3600000;
  return Math.abs(hours) <= 14 && Math.abs(at - writtenMs) <= 300000 ? new Date(at).toISOString() : iso(stamp);
}

// ---- the folders they are in
export const dshFiles = root => { const ls = d => { try { return fs.readdirSync(d); } catch { return []; } };
  return ls(root).flatMap(p => ls(path.join(root, p)).map(s => path.join(root, p, s, 'session.jsonl.zstd'))).filter(f => fs.existsSync(f)); };
