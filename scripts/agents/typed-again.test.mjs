// (: SMILE (PROMPT SYSTEM) SYNTAX :)
// Cases for typed-again.mjs, run with node scripts/agents/typed-again.test.mjs.
import { typedAgain } from './typed-again.mjs';
let pass = 0, fail = 0;
const check = (name, got, want) => { const ok = JSON.stringify(got) === JSON.stringify(want); ok ? pass++ : fail++; console.log(ok ? 'PASS' : 'FAIL', name, ok ? '' : `| got ${JSON.stringify(got)} want ${JSON.stringify(want)}`); };
const at = s => new Date(Date.UTC(2026, 11, 22, 7, 0, 0) + s * 1000).toISOString();
const run = records => { const f = typedAgain(); return records.map(([text, r]) => f(text, r)); };

check('a first prompt is a turn', run([['bloom', { t: at(0), uuid: 'a' }]]), [true]);
check('the same words typed twenty minutes later are another turn', run([['bloom', { t: at(0), uuid: 'a' }], ['bloom', { t: at(1212), uuid: 'b' }]]), [true, true]);
check('the same words typed three times are three turns', run([['bloom', { t: at(0), uuid: 'a' }], ['bloom', { t: at(600), uuid: 'b' }], ['bloom', { t: at(1200), uuid: 'c' }]]), [true, true, true]);
check('a record with the same uuid is the same typing', run([['bloom', { t: at(0), uuid: 'a' }], ['bloom', { t: at(55), uuid: 'a' }]]), [true, false]);
check('a record with the same time is the same typing', run([['bloom', { t: at(0), uuid: 'a' }], ['bloom', { t: at(0), uuid: 'b' }]]), [true, false]);
check('a copy of an earlier typing met after a later one is known by its time', run([['bloom', { t: at(0) }], ['bloom', { t: at(900) }], ['bloom', { t: at(0) }]]), [true, true, false]);
check('a queued prompt and its delivery are one turn', run([['bloom', { t: at(0), queued: true }], ['bloom', { t: at(44), uuid: 'b' }]]), [true, false]);
check('a queued prompt, its delivery, and the words typed again are two turns', run([['bloom', { t: at(0), queued: true }], ['bloom', { t: at(44) }], ['bloom', { t: at(66) }]]), [true, false, true]);
check('words typed eleven minutes after they were queued are another turn', run([['bloom', { t: at(0), queued: true }], ['bloom', { t: at(660) }]]), [true, true]);
check('exactly ten minutes after is still the delivery', run([['bloom', { t: at(0), queued: true }], ['bloom', { t: at(600) }]]), [true, false]);
check('words queued after they were typed are another turn', run([['bloom', { t: at(0) }], ['bloom', { t: at(44), queued: true }]]), [true, true]);
check('words queued twice are two turns', run([['bloom', { t: at(0), queued: true }], ['bloom', { t: at(44), queued: true }]]), [true, true]);
check('without a time the second record is the same typing', run([['bloom', {}], ['bloom', {}]]), [true, false]);
check('other words are their own turns', run([['bloom', { t: at(0) }], ['meadow', { t: at(0) }]]), [true, true]);
{ const f = typedAgain(), t0 = Date.now(); let n = 0; for (let i = 0; i < 111111; i++) if (f('lotus ' + (i % 1111), { t: at(i), uuid: 'u' + i })) n++;
  check('111,111 records are read within a second', [n, Date.now() - t0 < 1000], [111111, true]); }
console.log(`${pass} pass, ${fail} FAIL`);
process.exit(fail ? 1 : 0);
