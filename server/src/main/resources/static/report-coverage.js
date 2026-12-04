/* Coverage is about available summaries and alerts. A digest can contain only the records the phone had. */
'use strict';
(function (root) {
  function reportCoverage(slices, start, now, status) {
    if (status.online === false) return { state: 'silent', reasons: ['The phone missed its check-in window. Recent activity may be missing.'] };
    var reasons = [];
    if ((status.unreadable || []).some(function (item) { return !Number.isFinite(item.to) || item.to >= start; })) {
      reasons.push('Some encrypted report items could not be opened.');
    }
    if (!status.alertsAvailable) reasons.push('Alerts are temporarily unavailable.');
    else if (status.truncated) reasons.push('Some older alerts are outside the server’s retained history.');

    var windows = slices.filter(function (slice) {
      return Number.isFinite(slice.from) && Number.isFinite(slice.to) && slice.to > start &&
        slice.from < now && slice.to >= slice.from;
    }).sort(function (a, b) { return a.from - b.from; });
    if (!windows.length) {
      reasons.push('No readable activity summary is available in this period.');
    } else {
      var end = start, gap = false, lastSeq = null, lost = false, off = false, checksUnavailable = false;
      windows.forEach(function (slice) {
        if (slice.from > end) gap = true;
        end = Math.max(end, slice.to);
        if (slice.missing > 0 || (lastSeq !== null && slice.seq_first > lastSeq + 1)) lost = true;
        if (slice.seq_last >= 0) lastSeq = Math.max(lastSeq === null ? 0 : lastSeq, slice.seq_last);
        if (slice.off_min > 0) off = true;
        if (/^(A flagged picture couldn't be double-checked|A risky screen couldn't be checked for nudity)/m.test(slice.events || '')) {
          checksUnavailable = true;
        }
      });
      if (gap) reasons.push('Activity summaries are missing for part of this period.');
      if (now - end > 60 * 60 * 1000) reasons.push('The latest activity summary ends more than an hour ago.');
      if (lost) reasons.push('There are gaps in the phone’s activity record.');
      if (checksUnavailable) reasons.push('Some screen checks could not run.');
      if (off) reasons.push('The website filter was off for part of this period.');
    }
    return { state: reasons.length ? 'partial' : 'available', reasons: reasons };
  }
  if (typeof module === 'object' && module.exports) module.exports = reportCoverage;
  else root.reportCoverage = reportCoverage;
})(typeof window === 'object' ? window : null);
