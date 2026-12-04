const assert = require('node:assert/strict');
const test = require('node:test');
const coverage = require('../../main/resources/static/report-coverage.js');

const hour = 3600 * 1000;
const start = 20 * hour;
const now = start + 3 * hour;
const healthy = { online: true, alertsAvailable: true, truncated: false };
const slice = (from, to, extra) => ({ from: start + from * hour, to: start + to * hour, ...extra });

test('contiguous summaries are available, even if some contain no records', () => {
  assert.equal(coverage([slice(1, 3), slice(-1, 1, { seq_first: -1 })], start, now, healthy).state, 'available');
});

test('a silent device stays silent when historical summaries are readable', () => {
  assert.equal(coverage([slice(0, 3)], start, now, { ...healthy, online: false }).state, 'silent');
});

test('missing and stale summaries, lost records, and failed alert loads surface separately', () => {
  const result = coverage([slice(0, 0.25, { seq_last: 4 }), slice(1, 1.5, { seq_first: 8, off_min: 1 })],
    start, now, { ...healthy, alertsAvailable: false });
  assert.equal(result.state, 'partial');
  assert.equal(result.reasons.length, 5);
});

test('a truncated alert feed and an empty set of summaries are incomplete', () => {
  assert.equal(coverage([], start, now, { ...healthy, truncated: true }).reasons.length, 2);
});

test('a skipped screen verifier is a coverage gap despite a recent digest', () => {
  const result = coverage([slice(0, 3, { events: "A flagged picture couldn't be double-checked, so partners weren't alerted" })],
    start, now, healthy);
  assert.equal(result.state, 'partial');
  assert.deepEqual(result.reasons, ['Some screen checks could not run.']);
});
