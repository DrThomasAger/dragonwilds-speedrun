// (: SMILE (PROMPT SYSTEM) SYNTAX :)
// The workspace folder and title Antigravity records for each of its conversations.
//
// Antigravity keeps one row per conversation in conversation_summaries.db beside its brain folder, with
// workspace_uris, a JSON list of file addresses such as "file:///c%3A/Users/hanjo/Claude/Projects/Ekadanta", and the
// title it gave the conversation. On 2026-12-08 304 of its 326 rows named a folder. Until then the ingest filed every
// Antigravity conversation under the project "antigravity", so Smile Client's Lifecycle and History views showed one
// bar of that name for conversations that ran in V1CT0R10U5, Ekadanta, Image And Video Generation and other folders.
//
// The table is read with node:sqlite, which Node has from 22.5 (the History sync runs Node v24.18.0, 25 ms for 326
// rows). Where Node has no node:sqlite, or the database is missing or cannot be opened, the reading is an empty map
// and the ingest keeps the surface name as the project.
import path from 'node:path';
import fs from 'node:fs';

// The folder a file address names, with its drive letter in capitals and no closing separator, or '' for an
// address that is not a file address or cannot be decoded.
export const folderOfUri = uri => {
  const s = String(uri || '').trim();
  if (!/^file:/i.test(s)) return '';
  let p; try { p = decodeURIComponent(s.replace(/^file:\/*/i, '')); } catch { return ''; }
  p = p.replace(/\//g, '\\').replace(/\\+$/, '');
  if (/^[A-Za-z]:/.test(p)) return p[0].toUpperCase() + p.slice(1);
  return p ? '\\\\' + p : '';
};

// A title kept when it has a word of three letters or more. One title was the command fragment /c'/ on 2026-12-08.
export const readableTitle = t => (/\p{L}{3,}/u.test(String(t || '')) ? String(t).trim() : '');

// One row of the table as { folder, title, depth }, the folder from the first file address in workspace_uris, and with
// parent when another conversation started this one.
export const fromRow = r => {
  let uris = []; try { uris = JSON.parse(r.workspace_uris || '[]'); } catch { uris = []; }
  const folder = (Array.isArray(uris) ? uris : []).map(folderOfUri).find(Boolean) || '';
  const parent = String(r.parent_conversation_id || '').trim();
  return { folder, title: readableTitle(r.title), depth: Number(r.nesting_depth) || 0, ...(parent ? { parent } : {}) };
};

// conversation id -> { folder, title, depth } for every row of <root>\conversation_summaries.db.
export const readWorkspaces = (root, sqlite = typeof process.getBuiltinModule === 'function' ? process.getBuiltinModule('node:sqlite') : null) => {
  const out = new Map();
  const db = path.join(root, 'conversation_summaries.db');
  if (!sqlite || !sqlite.DatabaseSync || !fs.existsSync(db)) return out;
  let conn = null;
  try {
    conn = new sqlite.DatabaseSync(db, { readOnly: true });
    for (const r of conn.prepare('select * from conversation_summaries').all()) {
      if (r.conversation_id) out.set(String(r.conversation_id), fromRow(r));
    }
  } catch { out.clear(); }
  finally { try { if (conn) conn.close(); } catch {} }
  return out;
};
