// The conversations of four programs, each read from the form that program writes. Every function here takes what was
// read and gives back a conversation or its turns, so each is tested without the program.
import fs from 'node:fs';
import path from 'node:path';
import zlib from 'node:zlib';

const iso = v => { const d = new Date(v); return v == null || Number.isNaN(+d) ? null : d.toISOString(); };
const textOf = c => typeof c === 'string' ? c : Array.isArray(c) ? c.map(p => typeof p === 'string' ? p : (p?.text || '')).join('\n') : JSON.stringify(c ?? '');
import { besideItsTurn } from './thinking.mjs';
import { THROUGH_A_PROGRAM, bridgesText } from './through-a-program.mjs';
import { firstOf } from './lib.mjs';
const short = v => firstOf(typeof v === 'string' ? v : JSON.stringify(v ?? {}), 300);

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

// ---- DeepSeek on the web, an export's messages in the order of their times, each a prompt, thinking, a search or a reply
export function deepseekConversation(c) {
  const turns = [], beside = besideItsTurn(turns); let model = null;
  for (const node of Object.values(c.mapping || {}).filter(x => x.message).sort((a, b) => String(a.message.inserted_at).localeCompare(String(b.message.inserted_at)))) {
    const m = node.message, t = iso(m.inserted_at); if (m.model) model = m.model;
    for (const p of m.fragments || []) {
      if (!p.content) continue;
      if (p.type === 'THINK') beside.thought(p.content, t, node.id);
      else if (p.type === 'RESPONSE') beside.said({ role: 'assistant', t, text: p.content }, node.id);
      else turns.push(p.type === 'REQUEST' ? { role: 'user', t, text: p.content } : { role: 'system', t, text: `[${p.type}] ${p.content}` });
    }
  }
  beside.end();
  return { turns, model };
}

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
  const turns = [], beside = besideItsTurn(turns);
  messages.forEach((m, n) => {
    const text = textOf(m.content), t = iso(m.timestamp);
    for (const x of m.thoughts || []) beside.thought([x.subject, x.description].filter(Boolean).join('\n'), iso(x.timestamp) || t, n);
    const role = m.type === 'user' ? (/^<session_context>/.test(text.trimStart()) ? 'system' : 'user') : GEMINI_ROLE[m.type] || 'assistant';
    for (const x of [{ role, t, text }, ...(m.toolCalls || []).map(c => ({ role: 'tool', t: iso(c.timestamp) || t, name: c.name, text: `${c.name}: ${short(c.args)}` }))]) if (x.text.trim()) beside.said(x, n);
  });
  beside.end();
  return turns;
}

// ---- Pi, a line for the session, one for each change of model and one for each message. The parts of a reply are in the order
// they were written, so its words, the line of each tool and the words after it are turns in that order. A text of the Pi
// bridge says that it came through a program, as it does in the Claude Code transcript of the same session.
export function piConversation(rows, { id, cwd, model }) {
  const turns = [], beside = besideItsTurn(turns); let n = 0;
  for (const r of rows) {
    if (r.type === 'session') { id = r.id || id; cwd = r.cwd || cwd; }
    else if (r.type === 'model_change' && r.modelId) model = r.provider ? `${r.provider}/${r.modelId}` : r.modelId;
    if (r.type !== 'message' || !r.message) continue;
    const m = r.message, t = iso(r.timestamp || m.timestamp), parts = typeof m.content === 'string' ? [{ type: 'text', text: m.content }] : Array.isArray(m.content) ? m.content : [];
    const words = list => list.map(p => typeof p === 'string' ? p : p?.text || '').join('\n').trim();
    if (m.role === 'user') { const text = words(parts); if (text) turns.push({ role: 'user', t, text, ...(bridgesText(text) ? { name: THROUGH_A_PROGRAM } : {}) }); }
    else if (m.role === 'toolResult' && m.isError) turns.push({ role: 'tool_error', t, text: firstOf(words(parts), 600) || '[tool error]' });
    if (m.role !== 'assistant') continue;
    n++; let said = []; const say = () => { const text = words(said); said = []; if (text) beside.said({ role: 'assistant', t, text }, n); };
    for (const p of parts) {
      if (p?.type === 'thinking') { say(); beside.thought(p.thinking, t, n); }
      else if (p?.type === 'toolCall') { say(); beside.said({ role: 'tool', t, name: p.name, text: `${p.name}: ${short(p.arguments)}` }, n); }
      else said.push(p);
    }
    say();
  }
  beside.end();
  return { id, cwd, model, turns };
}

// ---- LM Studio, a message's chosen version, whose parts are its content or, for a reply, its steps. A step can be thinking.
export function lmStudioTurns(messages) {
  const turns = [], beside = besideItsTurn(turns), words = list => (list || []).map(x => x.text || '').join('');
  messages.forEach((m, n) => {
    const v = m.versions?.[m.currentlySelected ?? 0] || m, steps = v.steps || [];
    for (const s of steps) if (s.style?.type === 'thinking') beside.thought(words(s.content), null, n);
    const text = words(v.content) || steps.filter(s => s.style?.type !== 'thinking').map(s => words(s.content)).filter(Boolean).join('\n');
    const turn = { role: v.role === 'user' ? 'user' : 'assistant', t: null, text };
    if (text.trim()) beside.said(turn, n);
  });
  beside.end();
  return turns;
}

// ---- Smile Chat receipts, the text sent to the model, in the turn markers of either of two chat templates. The thinking of an
// earlier reply is inside its text, between the marks of its template.
export function receiptTurns(raw) {
  const turns = []; let m;
  const im = /<\|im_start\|>(system|user|assistant)\r?\n([\s\S]*?)(?:<\|im_end\|>|$)/g;
  while ((m = im.exec(raw)) !== null) turns.push([m[1], m[2], /<think>([\s\S]*?)<\/think>\s*/g]);
  const turn = /<\|turn>(system|user|model)\r?\n([\s\S]*?)(?:<turn\|>|(?=<\|turn>)|$)/g;
  while ((m = turn.exec(raw)) !== null) turns.push([m[1] === 'model' ? 'assistant' : m[1], m[2], /<\|channel>(?:thought\s*\n)?([\s\S]*?)<channel\|>/g]);
  return turns.map(([role, text, marks]) => {
    const mind = role === 'assistant' ? [...text.matchAll(marks)].map(x => x[1].trim()).filter(Boolean).join('\n') : '';
    return { role, text: (role === 'assistant' ? text.replace(marks, '') : text).trim(), ...(mind ? { thinking: mind } : {}) };
  }).filter(t => t.text || t.thinking);
}
// A receipt's name has the time on this PC's clock. The file's own time says how many hours that clock was ahead then.
export function clockTime(stamp, writtenMs) {
  const as = Date.parse(`${stamp}Z`), hours = Math.round((as - writtenMs) / 3600000), at = as - hours * 3600000;
  return Math.abs(hours) <= 14 && Math.abs(at - writtenMs) <= 300000 ? new Date(at).toISOString() : iso(stamp);
}

// ---- the folders they are in
export const dshFiles = root => { const ls = d => { try { return fs.readdirSync(d); } catch { return []; } };
  return ls(root).flatMap(p => ls(path.join(root, p)).map(s => path.join(root, p, s, 'session.jsonl.zstd'))).filter(f => fs.existsSync(f)); };
