// (: SMILE (PROMPT SYSTEM) SYNTAX :)
// One session can have several entries in the store, its own transcript, the harvest made of it, the copy the harvest
// backup has of a Pi session, and the transcript a program leaves when it continues a chat of Smile Client. On
// 2026-12-22 that was 2,663 harvests, 69 Pi sessions and 6 continued chats. Each entry stays in the index with its
// file. The one with every turn is the session's entry, and the others name it under copyOf, so a list shows the
// session once and still says where its other copies are. Entries are compared by what was said in them, the prompts and
// the replies, since the lines of tools are counted by one reader and left by another. Of entries with the same number the
// program the chat was in comes first. A chat of Antigravity is always its own entry, since what the harvest backup has
// of it is a copy made for Claude Code, with more lines of tools and fewer prompts in 15 of the 109 of them.
const ORDER = ['antigravity', 'antigravity-cli', 'smile-client', 'pi-session', 'claude-code'];
const HARVEST = 'claude-code-harvest', AGENT = 'claude-code-subagent';
const said = r => r.roles ? (r.roles.user || 0) + (r.roles.agent || 0) + (r.roles.assistant || 0) : r.turns || 0;
const own = r => /^antigravity/.test(r.source) ? 0 : 1;
const fuller = (a, b) => own(a) - own(b) || said(b) - said(a) || (b.turns || 0) - (a.turns || 0) || ORDER.indexOf(a.source) - ORDER.indexOf(b.source) || String(a.file).localeCompare(String(b.file));

export function nameCopies(rows) {
  const sessions = new Map(), agents = new Map();
  const add = (m, k, r) => { if (m.has(k)) m.get(k).push(r); else m.set(k, [r]); };
  for (const r of rows) {
    delete r.copyOf; delete r.copies;
    if (ORDER.includes(r.source)) add(sessions, r.id, r);
    else if (r.source === AGENT) { const at = String(r.id).lastIndexOf('agent-'); if (at >= 0) add(agents, String(r.id).slice(at), r); }
  }
  const mark = (r, of) => { r.copyOf = of.file; (of.copies = of.copies || []).push({ source: r.source, file: r.file }); };
  for (const same of sessions.values()) {
    same.sort(fuller);
    for (const r of same.slice(1)) mark(r, same[0]);
  }
  // An agent is kept beside its session, and again beside a session that went on from that one.
  for (const same of agents.values()) { same.sort(fuller); for (const r of same.slice(1)) mark(r, same[0]); }

  // A harvest folder without its source.json is named by its project and the first eight characters of the id.
  const beginning = (m, start) => { const found = [...m.keys()].filter(k => String(k).startsWith(start)); return found.length === 1 ? m.get(found[0])[0] : null; };
  const sessionOf = id => {
    if (sessions.has(id)) return sessions.get(id)[0];
    if (agents.has(id)) return agents.get(id)[0];
    const short = /(?:^|\s)(agent\s)?([0-9a-f]{8})$/i.exec(id);
    return short ? (short[1] ? beginning(agents, `agent-${short[2]}`) : beginning(sessions, short[2])) : null;
  };
  for (const r of rows) {
    if (r.source !== HARVEST) continue;
    const of = sessionOf(String(r.id));
    // A harvest with more prompts and replies than its session has some the session lacks, and is listed beside it.
    if (of && said(r) <= said(of)) mark(r, of);
  }
  return rows.filter(r => r.copyOf).length;
}
