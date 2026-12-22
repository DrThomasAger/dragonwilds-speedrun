// (: SMILE (PROMPT SYSTEM) SYNTAX :)
// A session can have two transcripts with turns the other lacks, when it began in one file and went on in another.
// Turns are the same when their role and time are the same, so a copy with shortened texts still counts as the same turn.
// A conversation with no times cannot be compared this way and stays as it is. A reply with thinking and no words is a
// turn too, and comes along.
const key = t => `${t.role} ${t.t}`;
export function withTurnsOf(conv, other) {
  if (!conv.turns.some(t => t.t)) return conv;
  const have = new Set(conv.turns.map(key)), more = other.turns.filter(t => t.t && (String(t.text ?? '').trim() || t.thinking) && !have.has(key(t)));
  if (!more.length) return conv;
  const turns = [...conv.turns, ...more].map((t, i) => [t, i]).sort(([a, i], [b, j]) => (a.t && b.t ? (a.t < b.t ? -1 : a.t > b.t ? 1 : 0) : 0) || i - j).map(([t]) => t);
  return { ...conv, started: null, ended: null, turns };
}
// A conversation file of the store as saveConversation takes it, with every other field of the file under extra.
export function asRead({ source, model, id, title, started, ended, project, turns, ...extra }) {
  return { source, model, id, title, started, ended, project, turns, extra };
}
