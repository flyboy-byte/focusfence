'use strict';
(function (root) {
  function decode(value) {
    var padded = value.replace(/-/g, '+').replace(/_/g, '/');
    return Uint8Array.from(atob(padded), function (ch) { return ch.charCodeAt(0); });
  }

  // Try the most recently successful key first, then the other keys held by this browser.
  // A rotated key or malformed slice must not hide later slices.
  async function readReport(subtle, keys, deviceId, reports) {
    var aad = new TextEncoder().encode('ff-report|' + deviceId);
    var imported = [], raws = [];
    for (var key of keys) {
      try { imported.push(await subtle.importKey('raw', decode(key), 'AES-GCM', false, ['decrypt'])); raws.push(key); }
      catch (e) {}
    }
    // The key that opened the newest slice: replies are sealed with it, so the owner's phone, which holds it, opens them.
    var newest = -1, replyKey = null;

    var preferred = null, items = [], unreadable = [];
    for (var report of reports) {
      var data = null;
      try {
        var raw = decode(report.blob);
        var params = { name: 'AES-GCM', iv: raw.slice(0, 12), additionalData: aad };
        var ciphertext = raw.slice(12);
        var candidates = preferred ? [preferred].concat(imported.filter(function (key) { return key !== preferred; })) : imported;
        for (var candidate of candidates) {
          var plain;
          try { plain = await subtle.decrypt(params, candidate, ciphertext); }
          catch (e) { continue; }
          // Authenticated data can still be incompatible. No other key can decode this plaintext.
          preferred = candidate;
          if ((+report.to || 0) > newest) { newest = +report.to || 0; replyKey = raws[imported.indexOf(candidate)]; }
          var decoded = JSON.parse(new TextDecoder().decode(plain));
          if (decoded && (decoded.kind === 'digest' || decoded.kind === 'shot')) data = decoded;
          break;
        }
      } catch (e) {}
      if (data) items.push(data);
      else unreadable.push({ to: report && report.to });
    }
    return { items: items, unreadable: unreadable, key: replyKey };
  }
  if (typeof module === 'object' && module.exports) module.exports = readReport;
  else root.readReport = readReport;
})(typeof window === 'object' ? window : null);
