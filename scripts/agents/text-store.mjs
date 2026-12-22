// The search text of the store, the turn texts of every conversation in one JSON-lines file beside the index, so a word
// search reads one file in pieces instead of opening each conversation file.
//
//   turns-text.<id>.jsonl      a line {"f": file, "turns": [{r, t, x}]} for each conversation
//   turns-text.manifest.json   {id, end, index: [modified time, size], files: {file: [modified time, size, first byte of its line, bytes of its line]}}
//
// The manifest names the text it is of, and a line counts only where the manifest says it begins. A program that has read
// the manifest therefore has one whole state of the text, whatever another program adds or writes meanwhile.
//
// A conversation that changed gets a new line at the end, so an hour's changes are a few megabytes. Once the lines that no
// longer count are more than a quarter of the text, it is written whole under a new id. Windows refuses to put a file in
// the place of one that is open, so the new text has a name of its own and the earlier one is taken away after.
//
// The reader writes the conversation files first and index.json last. The manifest has the time and size of the index its
// text was set beside, and as long as index.json has the same, the text is the one of that index and no conversation file is
// looked at. Looking at 53,496 of them took 2 seconds in Node and 4 to 5 in Smile Client on 2026-12-22.
import fs from 'node:fs';
import path from 'node:path';
import { randomUUID } from 'node:crypto';
import { putInPlace } from './lib.mjs';

const MANIFEST = 'turns-text.manifest.json', TURN = 'turns-text.turn.tmp', PIECE = 8 << 20, TEN_MINUTES = 600000;
// The names of the form before 2026-12-22. A program that was started before then still writes them.
const EARLIER = ['search-text.jsonl', 'search-text.manifest.json'];

const textFile = (kb, id) => path.join(kb, `turns-text.${id}.jsonl`);
const statOrNull = p => { try { return fs.statSync(p); } catch { return null; } };
const takeAway = p => { try { fs.unlinkSync(p); } catch {} };

// The manifest and its text, opened for reading, or null when there is no manifest that can be parsed or its text is
// shorter than it says. A text whose name has just been taken away has a newer manifest, which is then read.
function openText(kb) {
  for (let i = 0; i < 3; i++) {
    let m, fd;
    try { m = JSON.parse(fs.readFileSync(path.join(kb, MANIFEST), 'utf8')); } catch { continue; }
    if (!m?.id || !m.files) return null;
    try { fd = fs.openSync(textFile(kb, m.id), 'r'); } catch { continue; }
    const size = fs.fstatSync(fd).size, last = Buffer.alloc(1);
    if (size >= m.end && (!m.end || (fs.readSync(fd, last, 0, 1, m.end - 1) === 1 && last[0] === 10))) return { ...m, fd, size };
    fs.closeSync(fd);
    return null;
  }
  return null;
}

// The name of the conversation file a line begins with.
const nameOf = line => { const m = /^\{"f":("(?:[^"\\]|\\.)*")/.exec(line.toString('utf8', 0, Math.min(line.length, 2000))); return m && JSON.parse(m[1]); };

// Gives fn the conversation file and the bytes of each line that counts. Answers false when there is no text to read.
export function eachTextLine(kb, fn) {
  const text = openText(kb);
  if (!text) return false;
  const buf = Buffer.alloc(PIECE);
  let carry = [], begins = 0, place = 0;
  const give = line => { const file = nameOf(line), row = file && text.files[file]; if (row && row[3] && row[2] === begins) fn(file, line); };
  try {
    let n;
    while (place < text.end && (n = fs.readSync(text.fd, buf, 0, Math.min(buf.length, text.end - place), place)) > 0) {
      let at = 0, end;
      while ((end = buf.indexOf(10, at)) !== -1 && end < n) {
        give(carry.length ? Buffer.concat([...carry, buf.subarray(at, end)]) : buf.subarray(at, end));
        carry = []; at = end + 1; begins = place + at;
      }
      if (at < n) carry.push(Buffer.from(buf.subarray(at, n)));
      place += n;
    }
  } finally { fs.closeSync(text.fd); }
  return true;
}

// The time and size of the index, read before the index itself, so an index written in between is one not looked at yet.
export const indexStamp = kb => { const st = statOrNull(path.join(kb, 'index.json')); return st ? [st.mtimeMs, st.size] : null; };
const isOfIndex = (text, index) => !!text && text.size === text.end && !!index && text.index?.[0] === index[0] && text.index[1] === index[1];

// Whether each conversation file has the time and size its line was written from, and each line its conversation file.
const isCurrent = (kb, files, text) => !!text && text.size === text.end && files.every(file => {
  const st = statOrNull(path.join(kb, 'conversations', file)), row = text.files[file];
  return st ? row && row[0] === st.mtimeMs && row[1] === st.size : !row;
});

// One program at a time writes the text. It makes a file with a mark of its own for as long as it writes, and another
// program meanwhile reads the text there is. The file of a program that has not written for ten minutes is taken away,
// and that program, should it go on, reads that the turn is no longer its own and leaves the text as it is.
function takeTurn(kb) {
  const f = path.join(kb, TURN), mark = `${process.pid} ${randomUUID()}`;
  if (Date.now() - (statOrNull(f)?.mtimeMs ?? Date.now()) > TEN_MINUTES) takeAway(f);
  let fd; try { fd = fs.openSync(f, 'wx'); } catch { return null; }
  try { fs.writeSync(fd, mark); } catch (e) { fs.closeSync(fd); fd = null; takeAway(f); throw e; } finally { if (fd !== null) fs.closeSync(fd); }
  const mine = () => { try { return fs.readFileSync(f, 'utf8') === mark; } catch { return false; } };
  return { mine, still: () => { if (!mine()) return false; const now = new Date(); try { fs.utimesSync(f, now, now); } catch {} return true; }, end: () => { if (mine()) takeAway(f); } };
}
const TAKEN = new Error('another program has the turn');

// The line of a conversation, or why there is none. A file that cannot be parsed is being written at this moment, or was
// cut, and one that cannot be read is open in another program in a way that leaves no reading.
function lineOf(convDir, file) {
  let s; try { s = fs.readFileSync(path.join(convDir, file), 'utf8'); } catch { return { unread: true }; }
  let conv; try { conv = JSON.parse(s); } catch { return { cut: true }; }
  return { line: Buffer.from(JSON.stringify({ f: file, turns: (conv?.turns || []).map(t => ({ r: t.role, t: t.t, x: String(t.text || '') })) }) + '\n') };
}

function putManifest(kb, turn, m) {
  const tmp = path.join(kb, `turns-text.manifest.${process.pid}.tmp`);
  try { fs.writeFileSync(tmp, JSON.stringify(m)); if (!turn.still()) throw TAKEN; putInPlace(tmp, path.join(kb, MANIFEST)); } catch (e) { takeAway(tmp); throw e; }
}

function write(kb, files, turn, spare, index) {
  const convDir = path.join(kb, 'conversations'), text = openText(kb), rows = text?.files ?? {}, now = {}, changed = [];
  let out, unread = false, counts = 0, newFile = null;
  try {
    for (const file of files) {
      const st = statOrNull(path.join(convDir, file)), row = rows[file];
      if (!st) continue;
      if (row && row[0] === st.mtimeMs && row[1] === st.size) { now[file] = row; counts += row[3]; } else changed.push([file, [st.mtimeMs, st.size]]);
    }
    const whole = !text || text.end - counts > Math.max(text.end / 4, spare), kept = Object.keys(now).length;
    const id = whole ? `${Date.now().toString(36)}-${process.pid.toString(36)}` : text.id, file = textFile(kb, id);
    // what a stopped program added after the last line the manifest has is taken away
    if (!whole && text.size > text.end) fs.truncateSync(file, text.end);
    out = fs.openSync(file, whole ? 'wx' : 'r+'); if (whole) newFile = file;
    let place = whole ? 0 : text.end, pending = [], waits = 0;
    const flush = () => {
      if (!turn.still()) throw TAKEN;
      const all = Buffer.concat(pending), from = place - waits;
      for (let n = 0; n < all.length;) n += fs.writeSync(out, all, n, all.length - n, from + n);
      pending = []; waits = 0;
    };
    const put = (name, stamp, line) => { now[name] = [stamp[0], stamp[1], place, line.length]; pending.push(line); place += line.length; waits += line.length; if (waits > PIECE) flush(); };
    // the bytes of an earlier line, when they are that conversation's line from its beginning to its end
    const earlier = (name, row) => { if (!row?.[3]) return null; const b = Buffer.alloc(row[3]); return fs.readSync(text.fd, b, 0, b.length, row[2]) === b.length && b[b.length - 1] === 10 && nameOf(b) === name ? b : null; };
    if (whole) for (const [name, row] of Object.entries(now).filter(([, row]) => row[3]).sort((a, b) => a[1][2] - b[1][2])) {
      const line = earlier(name, row);
      if (line) put(name, row, line); else { delete now[name]; changed.push([name, row]); }
    }
    for (const [name, stamp] of changed) {
      const { line, cut } = lineOf(convDir, name), row = rows[name]; if (!line && !cut) unread = true;
      if (line) { put(name, stamp, line); continue; }
      // It keeps its earlier line. One that is cut is read again once it changes, one that was not read the next time.
      const as = cut ? stamp : row, was = whole ? earlier(name, row) : null;
      if (!as) continue;
      if (was) put(name, as, was); else now[name] = [as[0], as[1], !whole && row ? row[2] : 0, !whole && row ? row[3] : 0];
    }
    if (waits) flush();
    fs.fsyncSync(out); fs.closeSync(out); out = undefined;
    // with a file that was not read, the files are looked at again the next time
    putManifest(kb, turn, { id, end: place, index: unread ? null : index, files: now }); newFile = null;
    for (const n of fs.readdirSync(kb)) {
      const p = path.join(kb, n);
      if ((/^turns-text\.[\w-]+\.jsonl$/.test(n) && p !== file) || EARLIER.includes(n)) takeAway(p);
      else if (n.endsWith('.tmp') && /^(turns-text|search-text|writing)\./.test(n) && n !== TURN && Date.now() - (statOrNull(p)?.mtimeMs ?? Date.now()) > TEN_MINUTES) takeAway(p);
    }
    return { built: true, files: Object.keys(now).length, kept, bytes: whole ? place : place - text.end, whole };
  } finally {
    if (out !== undefined) fs.closeSync(out);
    if (text) fs.closeSync(text.fd);
    if (newFile) takeAway(newFile);
  }
}

// Brings the text up to the given conversation files. Lines that no longer count stay until they are more than a quarter
// of the text and more than spare bytes.
export function bringTextUp(kb, files, spare = 1 << 20, index = indexStamp(kb)) {
  const text = openText(kb); if (text) fs.closeSync(text.fd);
  if (isOfIndex(text, index)) return { built: false, files: files.length };
  const current = isCurrent(kb, files, text); if (current && !index) return { built: false, files: files.length };
  const beingWritten = { built: false, files: files.length, beingWritten: true }, turn = takeTurn(kb);
  if (!turn) return beingWritten;
  try {
    if (!current) return write(kb, files, turn, spare, index);
    // the text is that of the files, and is now known to be the one of this index
    const { id, end, files: rows } = text; if (JSON.parse(fs.readFileSync(path.join(kb, MANIFEST), 'utf8')).id === id) putManifest(kb, turn, { id, end, index, files: rows });
    return { built: false, files: files.length, looked: true };
  } catch (e) { if (e === TAKEN) return beingWritten; throw e; } finally { turn.end(); }
}
