// (: SMILE (PROMPT SYSTEM) SYNTAX :)
// Cases for typed-again.mjs, run with node scripts/agents/typed-again.test.mjs.
import { typedAgain, sentAgain } from './typed-again.mjs';
let pass = 0, fail = 0;
const check = (name, got, want) => { const ok = JSON.stringify(got) === JSON.stringify(want); ok ? pass++ : fail++; console.log(ok ? 'PASS' : 'FAIL', name, ok ? '' : `| got ${JSON.stringify(got)} want ${JSON.stringify(want)}`); };
const at = s => new Date(Date.UTC(2026, 11, 22, 7, 0, 0) + s * 1000).toISOString();
const run = records => { const f = typedAgain(); return records.map(([text, r]) => f(text, r)); };

check('a first prompt is a turn', run([['bloom', { t: at(0), uuid: 'a' }]]), [true]);
check('the same words typed twenty minutes later are another turn', run([['bloom', { t: at(0), uuid: 'a' }], ['bloom', { t: at(1212), uuid: 'b' }]]), [true, true]);
check('the same words typed three times are three turns', run([['bloom', { t: at(0), uuid: 'a' }], ['bloom', { t: at(600), uuid: 'b' }], ['bloom', { t: at(1200), uuid: 'c' }]]), [true, true, true]);
check('a record with the same uuid is the same typing', run([['bloom', { t: at(0), uuid: 'a' }], ['bloom', { t: at(55), uuid: 'a' }]]), [true, false]);
check('a record with the same time is the same typing when one of the two has no uuid', [run([['bloom', { t: at(0), uuid: 'a' }], ['bloom', { t: at(0) }]]), run([['bloom', { t: at(0) }], ['bloom', { t: at(0), uuid: 'b' }]])], [[true, false], [true, false]]);
check('two prompts delivered at one time, each with its own uuid, are two turns', run([['the', { t: at(0), uuid: 'a' }], ['the', { t: at(0), uuid: 'b' }]]), [true, true]);
check('a queued prompt that names its delivery is one turn with it, whenever that comes', run([['bloom', { t: at(0), uuid: 'q', source: 'd', queued: true }], ['bloom', { t: at(5555), uuid: 'd' }]]), [true, false]);
check('words typed again soon after a queued prompt that names its delivery are another turn', run([['bloom', { t: at(0), uuid: 'q', source: 'd', queued: true }], ['bloom', { t: at(15), uuid: 'e' }]]), [true, true]);
check('a delivery met before its queued record is one turn with it', run([['bloom', { t: at(5), uuid: 'd' }], ['bloom', { t: at(0), uuid: 'd', source: 'd', queued: true }]]), [true, false]);
check('a record with a uuid and no time is its own', run([['bloom', { uuid: 'a' }], ['bloom', { uuid: 'b' }], ['bloom', { uuid: 'a' }]]), [true, true, false]);
check('a copy of an earlier typing met after a later one is known by its time', run([['bloom', { t: at(0) }], ['bloom', { t: at(900) }], ['bloom', { t: at(0) }]]), [true, true, false]);
check('a queued prompt and its delivery are one turn', run([['bloom', { t: at(0), queued: true }], ['bloom', { t: at(44), uuid: 'b' }]]), [true, false]);
check('a queued prompt, its delivery, and the words typed again are two turns', run([['bloom', { t: at(0), queued: true }], ['bloom', { t: at(44) }], ['bloom', { t: at(66) }]]), [true, false, true]);
check('words typed eleven minutes after they were queued are another turn', run([['bloom', { t: at(0), queued: true }], ['bloom', { t: at(660) }]]), [true, true]);
check('exactly ten minutes after is still the delivery', run([['bloom', { t: at(0), queued: true }], ['bloom', { t: at(600) }]]), [true, false]);
check('words queued after they were typed are another turn', run([['bloom', { t: at(0) }], ['bloom', { t: at(44), queued: true }]]), [true, true]);
check('words queued twice are two turns', run([['bloom', { t: at(0), queued: true }], ['bloom', { t: at(44), queued: true }]]), [true, true]);
check('the same words queued twice and delivered twice are two turns', run([['bloom', { t: at(0), uuid: 'a', queued: true }], ['bloom', { t: at(11), uuid: 'b', queued: true }], ['bloom', { t: at(60), uuid: 'c' }], ['bloom', { t: at(71), uuid: 'd' }], ['bloom', { t: at(99), uuid: 'e' }]]), [true, true, false, false, true]);
check('a queued record below its delivery is one turn with it, by the uuid it names or by its words and time', [run([['bloom', { t: at(60), uuid: 'd' }], ['bloom', { t: at(0), uuid: 'q', source: 'd', queued: true }]]), run([['bloom', { t: at(60), uuid: 'd' }], ['bloom', { t: at(0), uuid: 'q', queued: true }]])], [[true, false], [true, false]]);
check('one queued record written twice is one turn, and so is its delivery with it', run([['bloom', { t: at(0), uuid: 'q', queued: true }], ['bloom', { t: at(0), uuid: 'q', queued: true }], ['bloom', { t: at(44), uuid: 'd' }]]), [true, false, false]);
check('eleven prompts queued and then all delivered are eleven turns', run([...Array(11).keys()].flatMap(i => [['flower ' + i, { t: at(i), uuid: 'q' + i, queued: true }]]).concat([...Array(11).keys()].map(i => ['flower ' + i, { t: at(111 + i), uuid: 'd' + i }]))).filter(Boolean).length, 11);
check('a queued record without a time is one turn with the delivery after it', run([['bloom', { uuid: 'q', queued: true }], ['bloom', { t: at(44), uuid: 'd' }], ['bloom', { t: at(55), uuid: 'e' }]]), [true, false, true]);
check('without a time the second record is the same typing', run([['bloom', {}], ['bloom', {}]]), [true, false]);
check('other words are their own turns', run([['bloom', { t: at(0) }], ['meadow', { t: at(0) }]]), [true, true]);
{ const s = sentAgain(), got = [s.again('bloom', 'p1'), s.again('bloom', 'p2'), s.again('meadow', 'p3')]; s.reply(); got.push(s.again('bloom', 'p4'), s.again('meadow', 'p3'), s.again('meadow', 'p9'), s.again('lotus'));
  check('words sent again before a reply, or from the same place, say so, and after a reply they are typed again', got, [false, true, false, false, true, true, false]); }
{ const f = typedAgain(), t0 = Date.now(); let n = 0; for (let i = 0; i < 111111; i++) if (f('lotus ' + (i % 1111), { t: at(i), uuid: 'u' + i })) n++;
  check('111,111 records are read within a second', [n, Date.now() - t0 < 1000], [111111, true]); }
console.log(`${pass} pass, ${fail} FAIL`);
process.exit(fail ? 1 : 0);
