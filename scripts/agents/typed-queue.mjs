// (: SMILE (PROMPT SYSTEM) SYNTAX :)
// The queue of prompts typed while a session is at work, as its transcript writes it, a queue-operation line when a prompt
// is put in (enqueue), when the next one is given to the session (dequeue, without its words) and when one is taken out
// (remove and popAll, with its words). A prompt given to the session has a row of its own as well. Two things are read
// from the queue alone. Prompts given together are one row, their words joined by a line feed, with the uuids of all but
// the last in mergedSendUuids. And a prompt given to a session that was stopped or closed before it was read has no row,
// where one sent again after that has the row of its second sending.
// The same as the queue of typed.clj in Smile Alpha's data folder, which the open instances are counted with.
const TAG = /<pasted_content id="([^"]*)">\n?([\s\S]*?)\n?<\/pasted_content id="\1">/g;
// The desktop app puts what was pasted between two tags of its own. The words inside are the person's.
export const withoutPasteTags = s => s.includes('</pasted_content id=') ? s.replace(TAG, '$2').trim() : s;
const flat = s => withoutPasteTags(s).replace(/\[Image #\d+\]/g, ' ').replace(/\s+/g, ' ').trim().replace(/^<bash-input>(.*)<\/bash-input>$/, '$1');
export function typedQueue() {
  let waiting = [];
  const take = words => { const i = waiting.findIndex(w => w.words === words); if (i >= 0) waiting.splice(i, 1); return i >= 0; };
  return {
    line(e, t = null) {
      const text = typeof e.content === 'string' ? e.content : '', words = flat(text);
      if (e.operation === 'enqueue') { if (words) waiting.push({ text: withoutPasteTags(text).trim(), words, t }); }
      else if (e.operation === 'remove') { if (words) take(words); }
      else if (e.operation === 'popAll' && !take(words)) waiting = [];
    },
    // the words of each prompt of a row that has several, or null for a row of one
    parts(text, others) {
      const n = Array.isArray(others) ? others.length + 1 : 1; if (n < 2) return null;
      for (let i = 0; i + n <= waiting.length; i++) { const some = waiting.slice(i, i + n); if (flat(some.map(w => w.text).join('\n')) === flat(text)) return some.map(w => w.text); }
      return null;
    },
    // The same words still waiting are of the typing that was sent again, and so are the ones a later row begins with.
    given(text) {
      if (!waiting.length) return; const words = flat(text); if (!words) return; take(words);
      for (const w of waiting) if (w.words === words || (w.words.length >= 22 && words.replace(/^Another Claude session sent a message: /, '').startsWith(w.words))) w.sentAgain = true;
    },
    // what is still in the queue at the transcript's end, and was not sent again. A command is left out, since a mistyped
    // one is put in the queue and answered by the program, and so is a text that begins with a tag or is a notice.
    left() { return waiting.filter(w => !w.sentAgain && !/^(?:[/!#<]|\[Cross-session [a-z]+ notice\])/.test(w.words)); }
  };
}
