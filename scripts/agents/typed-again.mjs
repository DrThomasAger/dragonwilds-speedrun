// (: SMILE (PROMPT SYSTEM) SYNTAX :)
// A prompt typed again later in a session is another turn of it, as /c-completecommand typed three times in one
// session is. A transcript can also have one typing in two records, and that is one turn. The second record of a
// typing has the uuid of the first, or its time, or is the delivered copy of a prompt that was queued.
// Until 2026-12-22 every later prompt with the text of an earlier one was left out. In 70 transcripts read that day
// 20 of 332 prompts were such, 19 of them typed more than a minute after the first.
const DELIVERED_WITHIN = 10 * 60000;
export function typedAgain() {
  const seen = new Map(); // a prompt's text, with every uuid and time it was met with and the last record without its pair
  // record is {t, uuid, queued}. The answer is true when it is a turn, false when it is the second record of one.
  return (text, { t = null, uuid = null, queued = false } = {}) => {
    const was = seen.get(text), ms = t ? Date.parse(t) : NaN;
    if (!was) { seen.set(text, { uuids: new Set(uuid ? [uuid] : []), times: new Set(t ? [t] : []), alone: { queued, ms } }); return true; }
    const same = (uuid && was.uuids.has(uuid)) || (t ? was.times.has(t) : true);
    const delivered = was.alone && was.alone.queued && !queued && Math.abs(ms - was.alone.ms) <= DELIVERED_WITHIN;
    if (uuid) was.uuids.add(uuid);
    if (t) was.times.add(t);
    if (same) return false;
    if (delivered) { was.alone = null; return false; }
    was.alone = { queued, ms };
    return true;
  };
}
