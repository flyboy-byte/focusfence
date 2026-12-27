/*
 * What the partner report says, worked out from the opened report slices and the server's alert lines (plan 22).
 * No page access here, so the rules are tested in node (server/src/test/js/report-model.test.cjs).
 *
 * Every day of the week gets one of four states, and the week one headline:
 *   off    the website filter was off (or is now)
 *   look   something a partner should read: explicit words, a flagged picture, a loosened setting, a silent phone
 *   clear  the phone reported and nothing above happened
 *   none   no report covers that day
 */
'use strict';
(function (root) {
  var DAY = 864e5;

  // The words are the phone's and the server's own (dns/Digest.alertText, server Alerts): change both together.
  var OFF = /^(Website filter stopped|Website filter is still off|New phone: website filter off|Filter turned off|Filter VPN revoked|Filter failed to start|vpn changed: running → stopped)/;
  var SILENT = /^The phone hasn't checked in/;
  var GOOD = /^(Website filter running again|New phone: website filter on|The phone is checking in again|vpn changed: stopped → running|Strict mode turned on|Strict mode: wait lengthened|Uninstall protection turned on|A new goal was set|A goal was made harder|A goal reached \d+ (days?|weeks?) in a row)|: (off|Report) → (on|Block)$/;
  var LOOK = new RegExp('^(' + [
    'Switched to another user', 'Explicit words on screen', 'A screenshot was flagged', 'Shared a blurred screenshot', 'Tried to open blocked',
    'Uninstall protection (is being )?turned off', 'Strict mode: (unlocked|a protected setting|changed)', 'Strict mode turned off',
    'Activity log cleared', 'Recording setting changed', 'A partner was removed', 'This phone is leaving the server',
    'Apps screen checks watch:', 'Managed mode', 'A goal was (removed|made easier|reworded)', '(Opened|Looked up) an? .* site while blocking was paused',
  ].join('|') + ')|blocked screenshots \\(usually|, which gets around the website filter$|→ (off|Report|unavailable)$|\\(less strict\\)$');
  var NETWORK = /^Filter problem: (degraded|upstream_down)$/;

  /** 'off', 'silent', 'good', 'look' or 'info'. Server alerts were sent because they mattered, so unknown ones are 'look'. */
  function kind(text, fromServer) {
    if (OFF.test(text)) return 'off';
    if (SILENT.test(text)) return 'silent';
    if (GOOD.test(text)) return 'good';
    if (LOOK.test(text)) return 'look';
    if (/^(Paused blocking|Removed a block rule|Stopped blocking an app|Back from another user|A new partner|A partner added|App updated|Possibly suggestive|A picture the checks|A flagged picture couldn|A risky screen couldn|Screen checks couldn|A screenshot was queued|A queued screenshot|The phone's owner asks|.* (approved:|said no to:)|.* stopped being an accountability partner)/.test(text)) return 'info';
    return fromServer ? 'look' : 'info';
  }

  function dayStart(t) { var d = new Date(t); d.setHours(0, 0, 0, 0); return d.getTime(); }

  /** "key\tcount" lines, summed into [acc]. */
  function addPairs(acc, s) {
    String(s || '').split('\n').forEach(function (line) {
      var i = line.lastIndexOf('\t');
      if (i <= 0) return;
      var n = parseInt(line.slice(i + 1), 10);
      if (!isNaN(n)) acc[line.slice(0, i)] = (acc[line.slice(0, i)] || 0) + n;
    });
    return acc;
  }

  /** The detail lists and totals of [digests]: what "More detail" shows for the week or one day. */
  function details(digests) {
    var out = { apps: {}, sites: {}, cats: {}, catSites: {}, topBlocked: {}, blocked: 0, lookups: 0, net: 0 };
    digests.forEach(function (d) {
      addPairs(out.apps, d.apps_min); addPairs(out.sites, d.sites); addPairs(out.cats, d.cats);
      addPairs(out.catSites, d.cat_hosts); addPairs(out.topBlocked, d.top_blocked);
      out.blocked += +d.blocked || 0; out.lookups += +d.lookups || 0; out.net += +d.net_trouble || 0;
    });
    return out;
  }

  /**
   * [input]: digests and shots (opened slices), alerts ({t, text} from the server), now, days (7), and status:
   * online, lastSeen, filterOffSince (ms or null), plus what report-coverage needs.
   */
  function build(input) {
    var now = input.now, n = input.days || 7;
    var start = dayStart(now) - (n - 1) * DAY;
    var digests = (input.digests || []).filter(function (d) { return (+d.to || 0) >= start; })
      .sort(function (a, b) { return (+a.from || 0) - (+b.from || 0); });
    var alerts = (input.alerts || []).filter(function (a) { return a.t >= start; });
    var shots = (input.shots || []).map(function (s) { return { t: +s.shot_t || +s.t || 0, s: s }; })
      .filter(function (x) { return x.t >= start; }).sort(function (a, b) { return b.t - a.t; });

    // Summary lines carry the slice they came in, not a time; one that repeats a server alert is shown once, as the alert.
    var net = 0, lines = [];
    digests.forEach(function (d) {
      String(d.events || '').split('\n').forEach(function (text) {
        text = text.trim();
        if (!text) return;
        if (NETWORK.test(text)) { net++; return; }
        var from = +d.from || 0, to = +d.to || 0;
        if (alerts.some(function (a) { return a.text === text && a.t >= from - 60e3 && a.t <= to + 60e3; })) return;
        lines.push({ t: to, from: from, text: text, exact: false, kind: kind(text, false) });
      });
    });
    var items = alerts.filter(function (a) { return !NETWORK.test(a.text); })
      .map(function (a) { return { t: a.t, text: a.text, exact: true, kind: kind(a.text, true) }; })
      .concat(lines);
    shots.forEach(function (x) {
      var s = x.s;
      items.push({ t: x.t, exact: true, kind: s.auto ? 'look' : 'info', picture: s,
        text: (s.auto ? 'Flagged picture' : 'Shared picture') + (s.app ? ' in ' + s.app : '') });
    });
    items.sort(function (a, b) { return a.t - b.t; });

    // "Running again" says how long the filter was off.
    var offAt = 0;
    items.forEach(function (it) {
      if (it.kind === 'off' && !/^Website filter is still off/.test(it.text)) offAt = offAt || it.t;
      else if (/^Moved to a new phone/.test(it.text)) offAt = 0;
      else if (/^Website filter running again|^New phone: website filter on|^vpn changed: stopped → running/.test(it.text) && offAt) {
        it.offMin = Math.max(1, Math.round((it.t - offAt) / 60000));
        offAt = 0;
      }
    });

    // The same news again on one day is one line with a count ("still off after 4 h" and "after 8 h" are the same news).
    var grouped = [];
    items.forEach(function (it) {
      var key = it.text.replace(/ after \d+ (min|h)$/, '');
      var prev = grouped[grouped.length - 1];
      if (prev && !it.picture && !prev.picture && prev.key === key && prev.kind === it.kind && dayStart(prev.t) === dayStart(it.t)) {
        prev.n++; prev.t = it.t; prev.text = it.text;
      } else grouped.push({ t: it.t, first: it.t, key: key, text: it.text, kind: it.kind, exact: it.exact, n: 1,
        picture: it.picture, offMin: it.offMin });
    });

    var days = [];
    for (var i = 0; i < n; i++) {
      var ds = start + i * DAY, de = ds + DAY;
      var dd = digests.filter(function (d) { return (+d.to || 0) > ds && (+d.from || 0) < de; });
      var mine = grouped.filter(function (g) { return g.t >= ds && g.t < de; });
      var offMin = digests.filter(function (d) { return (+d.to || 0) >= ds && (+d.to || 0) < de; })
        .reduce(function (a, d) { return a + (+d.off_min || 0); }, 0);
      var flagged = digests.filter(function (d) { return (+d.to || 0) >= ds && (+d.to || 0) < de; })
        .reduce(function (a, d) { return a + (+d.flagged_shots || 0); }, 0);
      var state = offMin > 0 || mine.some(function (g) { return g.kind === 'off'; }) ? 'off'
        : mine.some(function (g) { return g.kind === 'look' || g.kind === 'silent'; }) || flagged > 0 ? 'look'
        : dd.length ? 'clear' : 'none';
      var appMin = 0, apps = details(dd).apps;
      for (var k in apps) appMin += +apps[k] || 0;
      days.push({ start: ds, end: de, today: i === n - 1, state: state, offMin: offMin, flagged: flagged, appMin: Math.round(appMin),
        items: mine, digests: dd, blocked: dd.reduce(function (a, d) { return a + (+d.blocked || 0); }, 0) });
    }

    var status = input.status || {};
    // Days before the first summary are a new phone or a new partner, shown as "no data" but not counted as a gap:
    // a phone that went quiet later in the week has a silence alert and a gap after its first summary.
    var covered = digests.length ? Math.max(start, +digests[0].from || start) : start;
    var coverage = root.reportCoverage ? root.reportCoverage(digests, covered, now, status)
      : { state: 'available', reasons: [] };
    // The week strip and headline already say the filter was off; it isn't missing data.
    coverage.reasons = coverage.reasons.filter(function (r) { return !/^The website filter was off/.test(r); });
    if (coverage.state === 'partial' && !coverage.reasons.length) coverage.state = 'available';
    var needs = grouped.filter(function (g) { return g.kind === 'look' || g.kind === 'off' || g.kind === 'silent'; });
    var offWeek = days.reduce(function (a, d) { return a + d.offMin; }, 0);
    var flaggedWeek = days.reduce(function (a, d) { return a + d.flagged; }, 0);
    var verdict;
    if (status.filterOffSince) {
      verdict = { state: 'off', title: 'Website filter is off', since: status.filterOffSince,
        detail: 'Websites aren’t being filtered.' };
    } else if (status.online === false) {
      verdict = { state: 'silent', title: 'Phone is silent', since: status.lastSeen,
        detail: 'Protection may be off, the phone may be off or out of signal, or the app may have been removed.' };
    } else if (needs.length || offWeek > 0 || flaggedWeek > 0) {
      var looks = needs.filter(function (g) { return g.kind !== 'off'; });
      if (!looks.length && !flaggedWeek) {
        var offs = needs.length;
        verdict = { state: 'off', title: 'Protection was off this week',
          detail: (offWeek > 0 ? 'For ' + duration(offWeek) + ' in total.' : 'Turned off ' + (offs === 1 ? 'once.' : offs + ' times.')) +
            ' It\u2019s on again now.' };
      } else {
        var count = needs.length + (flaggedWeek && !shots.length ? 1 : 0), last = looks[looks.length - 1];
        verdict = { state: 'look', title: count === 1 ? '1 thing to look at' : count + ' things to look at',
          detail: last ? 'Latest: ' + last.text.replace(/\.$/, '') + (last.n > 1 ? ' (' + last.n + ' times)' : '') + '.'
            : flaggedWeek + ' flagged picture' + (flaggedWeek === 1 ? '' : 's') + ', none shared with you.',
          latest: last };
      }
    } else if (!digests.length) {
      verdict = { state: 'none', title: 'No report yet', detail: 'The phone sends a summary about every 15 minutes.' };
    } else if (coverage.state === 'partial') {
      verdict = { state: 'partial', title: 'Nothing found, with gaps', detail: coverage.reasons[0] };
    } else {
      var since = covered > start + 864e5 ? new Date(covered).toLocaleDateString(undefined, { weekday: 'long' }) : null;
      verdict = { state: 'clear', title: since ? 'All clear since ' + since : 'All clear this week',
        detail: 'Protection stayed on and nothing needed a look.' };
    }

    var latest = digests.reduce(function (a, d) { return Math.max(a, +d.to || 0); }, 0);
    return { start: start, days: days, items: grouped, verdict: verdict, coverage: coverage, net: net,
      latest: latest || null, digests: digests, pictures: shots.map(function (x) { return x.s; }), goals: goals(digests), checks: checks(digests), apps: appWeek(digests, days) };
  }

  /**
   * 4.3: apps by readable name ("app_names" from any summary, newest wins), the week's biggest, today against the
   * owner's usual day (the mean of earlier days that have any app time), and apps installed this week ("new_apps",
   * newest summary; absent from older apps, so null there and the page says nothing).
   */
  function appWeek(digests, days) {
    var names = {};
    digests.forEach(function (d) {
      String(d.app_names || '').split('\n').forEach(function (line) {
        var i = line.indexOf('\t');
        if (i > 0 && line.slice(i + 1)) names[line.slice(0, i)] = line.slice(i + 1);
      });
    });
    function name(pkg) { return names[pkg] || pkg; }
    var week = details(digests).apps, total = 0;
    var top = Object.keys(week).map(function (k) { total += +week[k] || 0; return { pkg: k, name: name(k), min: Math.round(+week[k] || 0) }; })
      .filter(function (a) { return a.min > 0; }).sort(function (a, b) { return b.min - a.min; }).slice(0, 5);
    var today = days.length ? days[days.length - 1] : null;
    var before = days.slice(0, -1).filter(function (d) { return d.appMin > 0; });
    var todayApps = today ? details(today.digests).apps : {};
    top.forEach(function (a) {
      a.today = Math.round(+todayApps[a.pkg] || 0);
      if (!before.length) return;
      var sum = before.reduce(function (acc, d) { return acc + (+details(d.digests).apps[a.pkg] || 0); }, 0);
      a.usual = Math.round(sum / before.length);
      var diff = a.today - a.usual;
      if (Math.abs(diff) >= 10 && today && today.appMin > 0) a.change = diff;
    });
    var last = digests[digests.length - 1], installed = null;
    if (last && typeof last.new_apps === 'string') {
      installed = [];
      last.new_apps.split('\n').forEach(function (line) {
        var i = line.lastIndexOf('\t');
        var t = i > 0 ? parseInt(line.slice(i + 1), 10) : NaN;
        if (!isNaN(t)) installed.push({ pkg: line.slice(0, i), name: name(line.slice(0, i)), t: t });
      });
      installed = installed.slice(0, 20);
    }
    return { top: top, totalMin: Math.round(total), installed: installed, name: name };
  }

  /**
   * The owner's goals (plan 23) from the newest summary: "title\tperWeek\tstreak\tweekCount\tcreatedDay\tday,day\tid\tmissed,missed"
   * per line (the id, since replies, lets a partner cheer one; the 8th field, red days, is absent from apps before 4.1),
   * days as local epoch days on the phone. A newest summary without the field means no goals.
   */
  function goals(digests) {
    var last = digests[digests.length - 1];
    if (!last || typeof last.goals !== 'string') return [];
    return last.goals.split('\n').map(function (line) {
      var p = line.split('\t');
      if (p.length < 6 || !p[0]) return null;
      var done = {};
      p[5].split(',').forEach(function (x) { var n = parseInt(x, 10); if (!isNaN(n)) done[n] = true; });
      var missed = {};
      (p[7] || '').split(',').forEach(function (x) { var n = parseInt(x, 10); if (!isNaN(n) && !done[n]) missed[n] = true; });
      var per = Math.min(7, Math.max(1, parseInt(p[1], 10) || 7));
      return { title: p[0], perWeek: per, daily: per >= 7, streak: parseInt(p[2], 10) || 0, week: parseInt(p[3], 10) || 0,
        created: parseInt(p[4], 10) || 0, done: done, missed: missed, id: /^[A-Za-z0-9-]{1,16}$/.test(p[6] || '') ? p[6] : null };
    }).filter(Boolean).slice(0, 20);
  }

  /**
   * Plan 24: what the phone checks, from the newest summary's `checks` ("filter,shots,words"). Null from apps before
   * 3.7, so the page says nothing rather than guess.
   */
  function checks(digests) {
    var last = digests[digests.length - 1];
    if (!last || typeof last.checks !== 'string') return null;
    var on = {};
    last.checks.split(',').forEach(function (x) { on[x] = true; });
    var parts = [];
    if (on.shots && on.words) parts.push('Screenshots and words on screen are checked');
    else if (on.words) parts.push('Words on screen are checked. No screenshots: they chose words only');
    else if (on.shots) parts.push('Screenshots are checked');
    else parts.push('Screen checks are off');
    return { shots: !!on.shots, words: !!on.words, text: parts.join('') + '.' };
  }

  /** The epoch day (as the phone counts them) of the local calendar day starting at [t]. */
  /**
   * The weeks a goal row can page through (plan 25): Monday-based like the phone, newest first, as far back as the
   * report carries days (REPORT_DAYS = 28) and the goal existed. Each day is "done", "missed", "blank", "before" (the goal
   * had not begun) or "future". [today] is a local epoch day.
   */
  var REPORT_DAYS = 28;
  function goalWeeks(g, today) {
    var monday = function (d) { return d - (((d + 3) % 7) + 7) % 7; };
    var oldest = Math.max(today - REPORT_DAYS + 1, 0);
    var weeks = [];
    for (var ws = monday(today); ws + 6 >= oldest; ws -= 7) {
      var days = [];
      for (var i = 0; i < 7; i++) {
        var d = ws + i;
        days.push({ ed: d, mark: d > today ? 'future' : d < g.created ? 'before' : g.done[d] ? 'done' : g.missed && g.missed[d] ? 'missed' : 'blank',
          today: d === today });
      }
      weeks.push({ start: ws, days: days });
    }
    return weeks;
  }

  function epochDay(t) { var d = new Date(t); return Math.round(Date.UTC(d.getFullYear(), d.getMonth(), d.getDate()) / DAY); }

  function duration(min) { return min < 120 ? min + ' min' : Math.round(min / 60) + ' h'; }

  var api = { build: build, kind: kind, details: details, duration: duration, epochDay: epochDay, goalWeeks: goalWeeks };
  if (typeof module === 'object' && module.exports) module.exports = api;
  else root.reportModel = api;
})(typeof window === 'object' ? window : (typeof globalThis === 'object' ? globalThis : null));
