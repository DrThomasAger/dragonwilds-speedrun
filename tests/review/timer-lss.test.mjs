import test from 'node:test';
import assert from 'node:assert/strict';
import { toLssTime, fromLssTime } from '../../js/lib/lss.js';
import { SplitTimer, recordAttempt, segmentsOf, sumOfBest } from '../../js/lib/timer.js';

test('toLssTime rolls over cleanly at minute/hour boundaries without emitting 60 seconds', () => {
  assert.equal(toLssTime(59.99999999), '00:01:00.0000000');
  assert.equal(toLssTime(3599.99999999), '01:00:00.0000000');
  assert.equal(toLssTime(0), '00:00:00.0000000');
  assert.equal(toLssTime(-1), null);
  assert.equal(fromLssTime(toLssTime(410.25)), 410.25);
});

test('SplitTimer.pause ignores idle/done states without emitting spurious events', () => {
  const events = [];
  const t = new SplitTimer(2, { onChange: type => events.push(type) });
  t.pause();
  assert.deepEqual(events, []);
  t.start();
  t.pause();
  t.pause();
  assert.deepEqual(events, ['start', 'pause', 'pause']);
});

test('recordAttempt does not overwrite an existing PB with a null final split', () => {
  const rec = { pb: { splits: [10, 25], time: 25, at: 1 }, best: [10, 15], attempts: [], runs: 1, resets: 0 };
  const res = recordAttempt(rec, [9, null], { done: true, at: 2 });
  assert.equal(res.isPB, false);
  assert.equal(rec.pb.time, 25);
  assert.deepEqual(res.golds, [0]);
  assert.deepEqual(segmentsOf([10, null, 30]), [10, null, null]);
  assert.equal(sumOfBest([9, 15]), 24);
});
