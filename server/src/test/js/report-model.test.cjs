process.env.TZ = 'UTC';
const assert = require('node:assert/strict');
const test = require('node:test');
globalThis.reportCoverage = require('../../main/resources/static/report-coverage.js');
const model = require('../../main/resources/static/report-model.js');

// Thursday 2026-12-10 15:00 UTC; the week starts Friday 2026-12-04 00:00.
const now = Date.UTC(2026, 11, 10, 15, 0);
const H = 3600e3;
const day = i => Date.UTC(2026, 11, 4 + i);
// One summary per hour from [from] to [to], made-up content only.
function summaries(from, to, extra = {}) {
  const out = [];
  for (let t = from; t < to; t += H) out.push({ kind: 'digest', from: t, to: t + H, blocked: 2, lookups: 10, missing: 0, seq_first: 0, seq_last: -1, ...extra });
  return out;
}
const online = { online: true, alertsAvailable: true, unreadable: [], lastSeen: now - 60e3 };
const build = (input) => model.build({ now, days: 7, status: online, ...input });
const states = m => m.days.map(d => d.state).join(' ');

test('a covered week with nothing in it is all clear', () => {
  const m = build({ digests: summaries(day(0), now), alerts: [] });
  assert.equal(states(m), 'clear clear clear clear clear clear clear');
  assert.equal(m.verdict.state, 'clear');
  assert.equal(m.verdict.title, 'All clear this week');
});

test('days before the first report have no data but are not gaps (a new phone or partner)', () => {
  const m = build({ digests: summaries(day(2), now), alerts: [] });
  assert.equal(states(m), 'none none clear clear clear clear clear');
  assert.equal(m.verdict.state, 'clear');
});

test('a day missing in the middle of the week is a gap', () => {
  const m = build({ digests: summaries(day(0), day(3)).concat(summaries(day(4), now)), alerts: [] });
  assert.equal(states(m), 'clear clear clear none clear clear clear');
  assert.equal(m.verdict.state, 'partial');
});

test('the four day states: explicit words need a look, filter off wins, silence needs a look', () => {
  const digests = summaries(day(0), now);
  digests.find(d => d.from === day(2) + 5 * H).off_min = 25;
  const m = build({
    digests,
    alerts: [
      { t: day(1) + 20 * H, text: 'Explicit words on screen in Example Browser' },
      { t: day(3) + 2 * H, text: "The phone hasn't checked in for 4 h. Protection may be off." },
      { t: day(4) + 9 * H, text: 'App updated (3.6.1 → 3.6.2)' },
    ],
  });
  assert.equal(states(m), 'clear look off look clear clear clear');
  assert.equal(m.verdict.state, 'look');
  assert.equal(m.verdict.title, '2 things to look at');
  assert.match(m.verdict.detail, /^Latest: The phone hasn't checked in/);
});

test('protection off now, or a silent phone, is the headline whatever else happened', () => {
  const off = build({ digests: summaries(day(0), now), alerts: [], status: { ...online, filterOffSince: now - H } });
  assert.equal(off.verdict.state, 'off');
  const silent = build({ digests: summaries(day(0), now - 5 * H), alerts: [], status: { ...online, online: false } });
  assert.equal(silent.verdict.state, 'silent');
});

test('a filter that was off and came back says for how long', () => {
  const m = build({
    digests: summaries(day(0), now),
    alerts: [
      { t: day(5) + 10 * H, text: 'Website filter stopped' },
      { t: day(5) + 10 * H + 12 * 60e3, text: 'Website filter running again' },
    ],
  });
  assert.equal(m.days[5].state, 'off');
  assert.equal(m.verdict.state, 'off');
  assert.equal(m.verdict.title, 'Protection was off this week');
  assert.equal(m.items.find(i => i.kind === 'good').offMin, 12);
});

test('words are classified the way partners should read them', () => {
  assert.equal(model.kind('Website filter is still off after 4 h', true), 'off');
  assert.equal(model.kind('Adult sites list: Block → Report', false), 'look');
  assert.equal(model.kind('Adult sites list: Report → Block', false), 'good');
  assert.equal(model.kind('Picture double-check: ok → unavailable', true), 'look');
  assert.equal(model.kind('Uninstall protection turned off', true), 'look');
  assert.equal(model.kind('A new partner joined (Sam)', true), 'info');
  assert.equal(model.kind('Something new from a later app', true), 'look');
  assert.equal(model.kind('Something new from a later app', false), 'info');
});

test('the same news on one day is one line with a count, and a summary line repeating an alert is dropped', () => {
  const t = day(6) + 9 * H;
  const m = build({
    digests: summaries(day(6), now, {}).map((d, i) => i === 9 ? { ...d, events: 'Explicit words on screen in Example Browser' } : d),
    alerts: [0, 1, 2].map(i => ({ t: t + i * 600e3, text: 'Explicit words on screen in Example Browser' })),
  });
  const words = m.items.filter(i => /^Explicit/.test(i.text));
  assert.equal(words.length, 1);
  assert.equal(words[0].n, 3);
});

test('network trouble is counted, never a thing to look at', () => {
  const m = build({ digests: summaries(day(0), now).map((d, i) => i === 3 ? { ...d, events: 'Filter problem: degraded' } : d), alerts: [] });
  assert.equal(m.net, 1);
  assert.equal(m.verdict.state, 'clear');
});

test('flagged pictures make their day need a look; detail lists add up per day', () => {
  const m = build({
    digests: summaries(day(0), now).map(d => ({ ...d, apps_min: 'Example Browser\t3' })),
    alerts: [],
    shots: [{ kind: 'shot', auto: true, app: 'Example Browser', shot_t: day(2) + 3 * H, w: 1, h: 1, rgb: 'AAAA' }],
  });
  assert.equal(m.days[2].state, 'look');
  assert.equal(m.verdict.state, 'look');
  assert.equal(model.details(m.days[2].digests).apps['Example Browser'], 72);
});

test('goals come from the newest summary only, and an epoch day matches the phone', () => {
  const e = model.epochDay(day(6));
  const line = (title) => `${title}\t5\t2\t3\t${e - 30}\t${e - 2},${e - 1},${e}`;
  const digests = summaries(day(0), now);
  digests[0] = { ...digests[0], goals: line('Old goal') };
  digests[digests.length - 1] = { ...digests[digests.length - 1], goals: line('Walk after dinner') + '\nbroken line' };
  const m = build({ digests, alerts: [] });
  assert.equal(e, Date.UTC(2026, 11, 10) / 864e5);
  assert.equal(m.goals.length, 1);
  assert.deepEqual({ ...m.goals[0], done: Object.keys(m.goals[0].done).map(Number), missed: Object.keys(m.goals[0].missed).map(Number) },
    { title: 'Walk after dinner', perWeek: 5, daily: false, streak: 2, week: 3, created: e - 30, done: [e - 2, e - 1, e], missed: [], id: null });
  const withId = build({ digests: [{ ...digests[digests.length - 1], goals: line('Walk') + '\tab12-cd' + '\n' + line('Read') + '\t<b>' }], alerts: [] });
  assert.deepEqual(withId.goals.map(g => g.id), ['ab12-cd', null], 'an id is only letters, digits and dashes');
  const gone = build({ digests: summaries(day(0), now).map((d, i) => i === 0 ? { ...d, goals: line('Old goal') } : d), alerts: [] });
  assert.equal(gone.goals.length, 0, 'removed since');
});

test('goal changes read the way partners should take them', () => {
  assert.equal(model.kind('A goal was removed', true), 'look');
  assert.equal(model.kind('A goal was made easier (every day → 5 days a week)', true), 'look');
  assert.equal(model.kind('A goal was reworded', true), 'look');
  assert.equal(model.kind('A new goal was set', false), 'good');
  assert.equal(model.kind('A goal was made harder (3 days a week → every day)', false), 'good');
  assert.equal(model.kind('A goal reached 7 days in a row', true), 'good');
  assert.equal(model.kind('A goal reached 4 weeks in a row', true), 'good');
});

test('the report says what the phone checks, and nothing for older apps', () => {
  const base = summaries(day(0), now);
  const at = (c) => build({ digests: base.map((d, i) => i === base.length - 1 ? { ...d, checks: c } : d), alerts: [] }).checks;
  assert.equal(build({ digests: base, alerts: [] }).checks, null);
  assert.match(at('filter,words').text, /words only/);
  assert.equal(at('filter,shots,words').shots, true);
  assert.match(at('filter').text, /off/);
});

test('red days come from the 8th field, are absent from older phones, and a done day wins', () => {
  const e = model.epochDay(day(6));
  const digests = summaries(day(0), now);
  const last = (goals) => [{ ...digests[digests.length - 1], goals }];
  const withRed = build({ digests: last(`Walk\t7\t2\t2\t${e - 30}\t${e},${e - 1}\tab12\t${e - 3},${e - 2},${e}`), alerts: [] });
  assert.deepEqual(Object.keys(withRed.goals[0].missed).map(Number), [e - 3, e - 2], 'a day both done and missed is done');
  const old = build({ digests: last(`Walk\t7\t2\t2\t${e - 30}\t${e},${e - 1}\tab12`), alerts: [] });
  assert.deepEqual(old.goals[0].missed, {});
});

test('goal weeks page Monday to Sunday as far back as the report and the goal reach', () => {
  const e = model.epochDay(day(6)); // Thursday 2026-12-10
  const g = { created: e - 10, done: { [e]: true, [e - 4]: true }, missed: { [e - 1]: true } };
  const weeks = model.goalWeeks(g, e);
  const monday = Date.UTC(2026, 11, 7) / 864e5;
  assert.equal(weeks[0].start, monday);
  assert.equal(weeks[1].start, monday - 7);
  assert.deepEqual(weeks[0].days.map(d => d.mark), ['blank', 'blank', 'missed', 'done', 'future', 'future', 'future']);
  assert.equal(weeks[0].days[3].today, true);
  assert.deepEqual(weeks[1].days.map(d => d.mark), ['blank', 'blank', 'blank', 'blank', 'blank', 'blank', 'done'], 'the goal began the Monday before');
  assert.equal(weeks.length, 5, 'four weeks of days reach five calendar weeks at most');
  assert.ok(weeks.every(w => w.days.length === 7));
  const fresh = model.goalWeeks({ created: e, done: {}, missed: {} }, e);
  assert.equal(fresh[0].days.filter(d => d.mark === 'before').length, 3, 'Mon-Wed were before the goal');
});

test('apps by name, today against the usual day, and installs this week', () => {
  // 30 min of app A on each earlier day (one summary per day), 90 min today; B only today, 5 min.
  const ds = [];
  for (let i = 0; i < 6; i++) ds.push({ kind: 'digest', from: day(i) + H, to: day(i) + 2 * H, apps_min: 'com.a\t30' });
  ds.push({ kind: 'digest', from: day(6) + H, to: day(6) + 2 * H, apps_min: 'com.a\t90\ncom.b\t5',
    app_names: 'com.a\tApp A', new_apps: 'com.b\t' + (day(5) + H) });
  const m = build({ digests: ds, alerts: [] });
  assert.deepEqual(m.apps.top.map(a => a.name), ['App A', 'com.b']);
  assert.equal(m.apps.top[0].min, 270);
  assert.equal(m.apps.top[0].usual, 30);
  assert.equal(m.apps.top[0].change, 60);
  assert.equal(m.apps.top[1].change, undefined, 'under 10 minutes is no change');
  assert.deepEqual(m.apps.installed.map(a => a.pkg), ['com.b']);
  const old = build({ digests: summaries(day(0), now), alerts: [] });
  assert.equal(old.apps.installed, null, 'older apps send no install list: say nothing');
});

test('alert lines mean the same here as in the app (dns/AlertKind)', () => {
  for (const [text, kind] of require('./alert-kinds.json')) assert.equal(model.kind(text, true), kind, text);
});
