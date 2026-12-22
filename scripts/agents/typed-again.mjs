// (: SMILE (PROMPT SYSTEM) SYNTAX :)
// A prompt typed again later in a session is another turn of it, as /c-completecommand typed three times in one
// session is. A transcript can also have one typing in two records, and that is one turn. The second record of a
// typing has the uuid of the first, or is the delivered copy of a prompt that was queued. A queued record names the uuid
// its delivery will have in source_uuid. Where it names none, as in the versions of Claude Code from 2.1.218 to 2.1.226,
// a delivery is known by its words within ten minutes. Two records at one time are one typing only when one of them has
// no uuid, since prompts queued one after another are delivered at one time, each with its own.
// Until 2026-12-22 every later prompt with the text of an earlier one was left out. In 1,036 transcripts read that day
// 3,823 prompts were such.
const DELIVERED_WITHIN = 10 * 60000;
export function typedAgain() {
  // a prompt's text, with each uuid and time it was met with, the queued records whose delivery is still to come, and the
  // deliveries whose queued record was not met
  const seen = new Map();
  // record is {t, uuid, source, queued}. The answer is true when it is a turn, false when it is the second record of one.
  return (text, { t = null, uuid = null, source = null, queued = false } = {}) => {
    const first = !seen.has(text), ms = t ? Date.parse(t) : NaN;
    if (first) seen.set(text, { uuids: new Set(), times: new Map(), waiting: [], given: [] });
    const was = seen.get(text);
    const same = !first && ((uuid && was.uuids.has(uuid)) || (source && was.uuids.has(source)) || (t ? was.times.has(t) && (!uuid || was.times.get(t)) : !uuid));
    if (uuid) was.uuids.add(uuid);
    if (source) was.uuids.add(source);
    if (t) was.times.set(t, was.times.get(t) || !uuid); // true when a record at this time has no uuid
    if (same) return false;
    if (source) return true;
    // the first of the other kind within ten minutes is its pair, a delivery at any side of it in time, and a queued record
    // written below its delivery at a time before it. A record without a time pairs with the next one of the other kind
    const pairs = queued ? was.given : was.waiting, i = pairs.findIndex(x => !(Math.abs(ms - x) > DELIVERED_WITHIN) && !(queued && x < ms));
    if (i >= 0) { pairs.splice(i, 1); return false; }
    (queued ? was.waiting : was.given).push(ms);
    return true;
  };
}
// Words sent again before any reply to them, after an error, a stop or a second press of Enter, are a turn that says so in
// again, so a count of what was typed can leave it out. The answer of again(text, parent) is true for such a turn.
export function sentAgain() {
  const last = new Map(); let replies = 0;
  return { reply() { replies++; }, again(text, parent = null) { const was = last.get(text); last.set(text, { replies, parent }); return Boolean(was && (was.replies === replies || (parent && was.parent === parent))); } };
}
