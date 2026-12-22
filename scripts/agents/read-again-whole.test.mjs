// (: SMILE (PROMPT SYSTEM) SYNTAX :)
// Cases for read-again-whole.mjs, run with node scripts/agents/read-again-whole.test.mjs.
import { readAgainWhole } from './read-again-whole.mjs';

let pass = 0, fail = 0;
const check = (name, ok, got) => { if (ok) { pass++; console.log('PASS', name); } else { fail++; console.log('FAIL', name, '| got', JSON.stringify(got)); } };
const MB = 1048576;

{ const a = readAgainWhole(100 * MB);
  check('a transcript already kept whole is left', a.now({ size: 5, mtime: 1, id: 'lotus', whole: true }, 5) === false && a.counts.read === 0 && a.counts.left === 0, a.counts);
  check('a transcript the last run did not keep is not for this decision', a.now(undefined, 5) === false && a.now(null, 5) === false && a.counts.read === 0, a.counts); }

{ const a = readAgainWhole(100 * MB);
  const first = a.now({ id: 'amber' }, 40 * MB), second = a.now({ id: 'cedar' }, 60 * MB), third = a.now({ id: 'jasmine' }, 1);
  check('transcripts are read again while they fit, and one that fills the allowance exactly is read', first && second && a.counts.read === 2 && a.counts.bytes === 100 * MB, a.counts);
  check('the next one after the allowance is left for a later run and counted', third === false && a.counts.left === 1, a.counts); }

{ const a = readAgainWhole(100 * MB);
  check('the first of a run is read even when it is larger than the whole allowance', a.now({ id: 'willow' }, 5000 * MB) === true && a.counts.read === 1, a.counts);
  check('nothing more is read after it', a.now({ id: 'meadow' }, 1) === false && a.counts.left === 1, a.counts); }

{ const a = readAgainWhole(0);
  check('an allowance of 0 reads none again and counts each as left', a.now({ id: 'sunbeam' }, 7) === false && a.now({ id: 'brook' }, 7) === false && a.counts.read === 0 && a.counts.left === 2, a.counts); }

{ let t = 1000; const a = readAgainWhole(100 * MB, 60, () => t);
  const first = a.now({ id: 'dawn' }, MB); t += 59000; const second = a.now({ id: 'dew' }, MB); t += 1000; const third = a.now({ id: 'fern' }, MB);
  check('reading again goes on within the seconds allowed and is left once they have gone by', first && second && third === false && a.counts.read === 2 && a.counts.left === 1, a.counts); }

{ let t = 0; const a = readAgainWhole(100 * MB, 0, () => t);
  check('with no seconds allowed the first of a run is still read and the next is left', a.now({ id: 'moss' }, MB) === true && a.now({ id: 'reed' }, MB) === false, a.counts); }

{ const a = readAgainWhole(10 * MB);
  const sizes = [4, 4, 4, 4, 1].map(x => x * MB), said = sizes.map(s => a.now({ id: 'garden' }, s));
  check('two that did not fit are left and counted, and a small one after them that still fits is read', JSON.stringify(said) === JSON.stringify([true, true, false, false, true]) && a.counts.left === 2, { said, counts: a.counts }); }

{ const a = readAgainWhole(3 * MB); let runs = 0, kept = Array.from({ length: 10 }, (_, i) => ({ id: 'orchard-' + i }));
  // over several runs every transcript is read again once, each marked whole as the reader marks it
  while (kept.some(k => !k.whole) && runs < 20) { runs++; const b = readAgainWhole(3 * MB); for (const k of kept) if (b.now(k, MB)) k.whole = true; }
  check('ten transcripts of 1 MB with an allowance of 3 MB are all whole after four runs', runs === 4 && kept.every(k => k.whole), { runs }); }

{ const a = readAgainWhole(100 * MB, 60, Date.now, 2);
  check('one marked whole was read in the first way and is read again in the second', a.now({ id: 'lotus', whole: true }, 5) === true && a.now({ id: 'amber', reading: 1 }, 5) === true, a.counts);
  check('one read in the present way is left, and so is one of a later way', a.now({ id: 'cedar', reading: 2 }, 5) === false && a.now({ id: 'dawn', reading: 3 }, 5) === false && a.counts.read === 2 && a.counts.left === 0, a.counts); }

console.log(`${pass} of ${pass + fail} pass`);
process.exitCode = fail ? 1 : 0;
