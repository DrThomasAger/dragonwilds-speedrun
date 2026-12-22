// (: SMILE (PROMPT SYSTEM) SYNTAX :)
// Since 2026-12-21 the store keeps each turn whole. Before that it kept the first 4,000 characters of a turn,
// which left 592,998,700 characters of 65,305 turns only in their transcripts. A transcript that has not
// changed is otherwise left unread, so its store copy would stay cut. This decides, for each such transcript,
// whether this run reads it again. A run reads again up to a number of bytes and for up to a number of seconds,
// whichever comes first, so the earlier copies become whole over several hourly runs, no single run is long,
// and a run on a loaded PC does little. The first one of a run is always read, so a transcript larger than the
// whole allowance is still read. An allowance of 0 reads none again. A transcript read since turns are whole is
// marked and left. The mark is the number of the way of reading, so when the reader learns to read something it left
// out before, its number goes up and every transcript is read once more in the same small parts. Until 2026-12-22 the
// mark was the word whole, which is the first way.
export function readAgainWhole(allowanceBytes, seconds = Infinity, clock = Date.now, reading = 1) {
  const counts = { read: 0, bytes: 0, left: 0 };
  let began = null;
  // was is what the last run kept of the transcript, {size, mtime, id, reading}. size is its bytes now.
  const now = (was, size) => {
    if (!was || (was.reading ?? (was.whole ? 1 : 0)) >= reading) return false;
    if (!(allowanceBytes > 0)) { counts.left++; return false; }
    if (counts.read > 0 && (counts.bytes + size > allowanceBytes || (clock() - began) / 1000 >= seconds)) { counts.left++; return false; }
    if (began === null) began = clock();
    counts.read++; counts.bytes += size; return true;
  };
  return { now, counts };
}
