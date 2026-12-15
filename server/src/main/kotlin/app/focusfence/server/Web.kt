package app.focusfence.server

import app.focusfence.dns.Digest
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * The partner's web pages: an invite's join page, and a private report page per partner (the link token is the
 * credential, like a magic link). /static/report.js does what needs the browser's own key: joining, opening the report.
 */
object Web {

    private val timeFmt = DateTimeFormatter.ofPattern("EEE MMM d, HH:mm").withZone(ZoneId.systemDefault())

    fun time(ms: Long): String = timeFmt.format(Instant.ofEpochMilli(ms))

    fun esc(x: String): String =
        x.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;").replace("'", "&#39;")

    /** [script] names a page for `/static/report.js` (D-023); pages without it carry no script. */
    fun page(title: String, body: String, script: String? = null): String = """<!doctype html>
<html><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">
<title>${esc(title)}</title>${if (script == "report") "<script src=\"/static/report-coverage.js\" defer></script><script src=\"/static/report-reader.js\" defer></script><script src=\"/static/report-model.js\" defer></script>" else ""}${if (script != null) "<script src=\"/static/report.js\" defer></script>" else ""}
<style>
:root{--bg:#f4f5f8;--card:#fff;--text:#17191e;--muted:#5d6370;--line:#e4e6eb;--soft:#eef0f4;--accent:#3b4cca;--on-accent:#fff;
--clear:#17803d;--clear-bg:#e3f4e8;--look:#9a5700;--look-bg:#fff1d6;--off:#c4291c;--off-bg:#fde6e3;--none:#8b919c;--none-bg:#eceef2;
--shadow:0 1px 2px rgba(20,24,40,.06),0 2px 8px rgba(20,24,40,.04)}
@media (prefers-color-scheme:dark){:root{--bg:#101114;--card:#1a1c21;--text:#e6e7ea;--muted:#a1a6b0;--line:#2b2e35;--soft:#23262c;--accent:#aab4ff;--on-accent:#111a5c;
--clear:#6fd38f;--clear-bg:#173323;--look:#ffc266;--look-bg:#3a2a10;--off:#ff9d92;--off-bg:#3d1a17;--none:#7d838d;--none-bg:#24272d;--shadow:none}}
*{box-sizing:border-box}
body{font:16px/1.5 system-ui,-apple-system,"Segoe UI",Roboto,sans-serif;max-width:640px;margin:0 auto;padding:16px 16px 40px;color:var(--text);background:var(--bg);-webkit-text-size-adjust:100%}
h1{font-size:1.5em;line-height:1.2;margin:.6em 0 .15em;letter-spacing:-.01em}h2{font-size:1.05em;margin:0}h3{font-size:.95em;margin:16px 0 6px}
p{margin:.5em 0}a{color:var(--accent)}
.muted{color:var(--muted);font-size:.9em}.ok{color:var(--clear)}.bad{color:var(--off);font-weight:600}
.card{background:var(--card);border:1px solid var(--line);border-radius:18px;padding:16px;margin:12px 0;box-shadow:var(--shadow)}
.card>h2:first-child{margin-bottom:8px}
input,select,button{font:inherit;border-radius:10px}
input,select{padding:9px 11px;margin:4px 0;border:1px solid var(--line);background:var(--card);color:inherit}
button{background:var(--accent);color:var(--on-accent);border:0;padding:10px 18px;font-weight:600;cursor:pointer}
button:disabled{opacity:.5}button.quiet{background:transparent;color:inherit;border:1px solid var(--line);font-weight:500}
button.danger{background:var(--off);color:#fff}
.link{background:none;border:0;padding:4px 0;color:var(--accent);font-weight:600}
label{display:block;margin-top:8px}table{border-collapse:collapse}td{padding:4px 12px 4px 0}
.head{display:flex;align-items:baseline;justify-content:space-between;gap:12px;margin-bottom:10px}
.count{background:var(--soft);border-radius:999px;padding:1px 10px;font-size:.85em;font-weight:600}
.lede{color:var(--muted);margin-top:0}
/* the headline */
.hero{display:flex;gap:14px;align-items:flex-start;border-radius:22px;padding:18px;margin:14px 0;background:var(--none-bg)}
.hero .ic{flex:none;width:44px;height:44px;border-radius:50%;display:grid;place-items:center;background:var(--none);color:#fff}
.hero .ic svg{width:24px;height:24px}.hero .ht{display:block;font-size:1.3em;line-height:1.25}
.hero .hd{margin:.3em 0 0}.hero .hm{margin:.4em 0 0;color:var(--muted);font-size:.88em}
.hero.clear{background:var(--clear-bg)}.hero.clear .ic{background:var(--clear)}
.hero.look,.hero.partial{background:var(--look-bg)}.hero.look .ic,.hero.partial .ic{background:var(--look)}
.hero.off,.hero.silent{background:var(--off-bg)}.hero.off .ic,.hero.silent .ic{background:var(--off)}
@media (prefers-color-scheme:dark){.hero .ic{color:var(--bg)}}
svg{fill:none;stroke:currentColor;stroke-width:2.2;stroke-linecap:round;stroke-linejoin:round}
/* the week */
.wk{display:grid;grid-template-columns:repeat(7,minmax(0,1fr));gap:4px}
.wd{background:none;color:inherit;border:0;padding:8px 0 6px;display:flex;flex-direction:column;align-items:center;gap:6px;border-radius:14px;font-weight:500}
.wd:hover{background:var(--soft)}.wd.sel{background:var(--soft);box-shadow:inset 0 0 0 2px var(--accent)}
.gb{display:flex;align-items:flex-end;height:64px;width:60%;max-width:28px}.gb i{display:block;width:100%;background:var(--accent);border-radius:6px 6px 3px 3px;min-height:0;opacity:.75}
.wd.sel .gb i{opacity:1}.gv{font-size:.7em;color:var(--muted);white-space:nowrap}.wd.sel .gv{color:var(--text);font-weight:600}
.wl{font-size:.75em;color:var(--muted)}.wd.today .wl{color:var(--text);font-weight:700}.wn{font-size:.8em;color:var(--muted)}
.sq{width:100%;max-width:38px;aspect-ratio:1;border-radius:11px;display:grid;place-items:center;background:var(--none-bg);color:var(--none)}
.sq svg{width:58%;height:58%}
.wd.clear .sq{background:var(--clear-bg);color:var(--clear)}.wd.look .sq{background:var(--look-bg);color:var(--look)}
.wd.off .sq{background:var(--off);color:#fff}
.legend{display:flex;flex-wrap:wrap;gap:6px 14px;margin-top:10px;font-size:.8em;color:var(--muted)}
.lg i{display:inline-block;width:9px;height:9px;border-radius:3px;margin-right:6px;background:var(--none)}
.lg.clear i{background:var(--clear)}.lg.look i{background:var(--look)}.lg.off i{background:var(--off)}
/* what happened */
.dayhead{margin:16px 0 2px;font-size:.8em;font-weight:700;text-transform:uppercase;letter-spacing:.04em;color:var(--muted)}
.it{display:grid;grid-template-columns:68px 1fr;gap:10px;padding:10px 0;border-top:1px solid var(--line)}
.dayhead+.it,.head+.it,.chip+.it{border-top:0}
.tm{font-size:.85em;color:var(--muted);font-variant-numeric:tabular-nums;padding-top:1px}
.tx{position:relative;padding-left:16px}.tx:before{content:"";position:absolute;left:0;top:.5em;width:8px;height:8px;border-radius:50%;background:var(--none)}
.it.look .tx:before,.it.silent .tx:before{background:var(--look)}.it.off .tx:before{background:var(--off)}.it.good .tx:before{background:var(--clear)}
.it.look .tx>span:first-child,.it.off .tx>span:first-child,.it.silent .tx>span:first-child{font-weight:600}
.it.info{color:var(--muted)}
.sub{display:block;font-size:.8em;color:var(--muted);margin-top:2px}
.chip{display:inline-block;border-radius:999px;padding:3px 12px;font-size:.85em;font-weight:600;margin:0 0 6px;background:var(--none-bg);color:var(--muted)}
.chip.clear{background:var(--clear-bg);color:var(--clear)}.chip.look{background:var(--look-bg);color:var(--look)}.chip.off{background:var(--off-bg);color:var(--off)}
.empty{color:var(--muted);padding:6px 0}.more{margin-top:6px}.foot{color:var(--muted);font-size:.8em;text-align:center;margin:18px 0}
/* goals: dots sit in the same 7 columns as the week above */
.goal{padding:12px 0;border-top:1px solid var(--line)}.head+.goal{border-top:0;padding-top:2px}
.gtop{display:flex;justify-content:space-between;align-items:baseline;gap:12px}.gt{overflow-wrap:anywhere}
.gp{flex:none;font-size:.85em;color:var(--muted)}.gp.met{color:var(--clear);font-weight:600}
.gs{display:block;font-size:.8em;color:var(--muted);margin-top:1px}
.gd{display:grid;grid-template-columns:repeat(7,minmax(0,1fr));gap:4px;margin-top:8px}
.dot{justify-self:center;width:24px;height:24px;border-radius:50%;background:var(--none-bg);display:grid;place-items:center;color:#fff}
.dot svg{width:15px;height:15px;stroke-width:3}.dot.on{background:var(--clear)}.dot.today{box-shadow:0 0 0 2px var(--clear)}
.dot.pre{opacity:.35}@media (prefers-color-scheme:dark){.dot{color:var(--bg)}}
.dot.miss{background:var(--off)}.dot.blank{background:transparent;border:2px dashed var(--none)}
.gc{display:grid;justify-items:center;gap:3px}.gl{font-size:.72em;color:var(--muted)}.gl.today{color:var(--fg,inherit);font-weight:700}
.gnav{display:flex;align-items:center;justify-content:space-between;margin:2px 0 4px}.gwk{font-weight:600;font-size:.9em}
.gnb{padding:4px 8px;min-width:44px;min-height:44px}.gnb svg{width:18px;height:18px;stroke-width:2.5}.gnb:disabled{opacity:.3}.flip{transform:scaleX(-1)}
.small{font-size:.82em}
.gsub{display:flex;justify-content:space-between;align-items:baseline;gap:12px;min-height:1.2em}
/* replies */
.reply{font-size:.85em;padding:2px 0;margin-top:4px}.tx .reply{display:block}.reply.sent{color:var(--clear);cursor:default}
.rp{margin-top:10px;padding:12px;border-radius:12px;background:var(--soft)}
.rk{display:flex;flex-wrap:wrap;gap:6px}.rc{border:1px solid var(--line);background:var(--card);color:inherit;font-weight:500;border-radius:999px;padding:6px 12px;font:inherit;font-size:.88em;cursor:pointer}
.rc.on{background:var(--accent);border-color:var(--accent);color:var(--on-accent)}
.rn{width:100%;box-sizing:border-box;margin-top:10px;border:1px solid var(--line);border-radius:10px;padding:8px 10px;font:inherit;background:var(--card);color:inherit;resize:vertical}
.rrow{display:flex;align-items:center;gap:8px;flex-wrap:wrap;margin-top:6px}
/* pictures */
.pics{display:grid;grid-auto-flow:column;grid-auto-columns:minmax(150px,46%);gap:10px;overflow-x:auto;padding-bottom:4px;scroll-snap-type:x mandatory}
.pic{margin:0;scroll-snap-align:start}.pic canvas{width:100%;aspect-ratio:auto;border-radius:12px;image-rendering:pixelated;background:var(--soft);display:block}
.pic figcaption{display:flex;flex-direction:column;gap:2px;margin-top:6px;font-size:.85em}.pic q{font-style:italic}
.tag{align-self:flex-start;border-radius:999px;padding:1px 9px;font-size:.78em;background:var(--soft)}.tag.look{background:var(--look-bg);color:var(--look)}
/* folded sections */
details>summary{cursor:pointer;list-style:none;font-weight:600;display:flex;justify-content:space-between;align-items:center}
details>summary::-webkit-details-marker{display:none}
details>summary:after{content:"";width:8px;height:8px;border-right:2px solid var(--muted);border-bottom:2px solid var(--muted);transform:rotate(45deg);margin:0 4px 4px}
details[open]>summary:after{transform:rotate(-135deg);margin-top:6px}
details.about{margin-top:8px}details.about>summary{font-weight:500;font-size:.9em;color:var(--muted)}
.gaps{background:var(--look-bg);border-color:transparent}.gaps ul{margin:10px 0 0;padding-left:20px}
.stats{display:grid;grid-template-columns:repeat(3,minmax(0,1fr));gap:8px;margin:12px 0}
.stat{background:var(--soft);border-radius:12px;padding:10px 12px}.stat b{display:block;font-size:1.25em}.stat span{font-size:.8em;color:var(--muted)}
.seg{display:flex;gap:4px;background:var(--soft);border-radius:12px;padding:4px;margin:8px 0}
.seg button{flex:1;background:transparent;color:inherit;padding:7px 10px;border-radius:9px;font-weight:500}
.seg button.on{background:var(--card);box-shadow:var(--shadow);font-weight:700}
.list h3{margin-top:14px}.filter{width:100%}
table.sort{width:100%}table.sort th{text-align:left;cursor:pointer;padding:6px 12px 6px 0;border-bottom:1px solid var(--line);white-space:nowrap;font-size:.85em;color:var(--muted)}
table.sort td{padding:7px 12px 7px 0;border-bottom:1px solid var(--line);overflow-wrap:anywhere;font-size:.92em}
table.sort td.n,table.sort th.n{text-align:right;font-variant-numeric:tabular-nums}
.bar{display:block;height:4px;border-radius:2px;background:var(--accent);opacity:.3;margin-top:4px}
.app{padding:8px 0;border-bottom:1px solid var(--line)}.app:last-of-type{border-bottom:0}.al{display:flex;justify-content:space-between;gap:8px}
.av{color:var(--muted);font-variant-numeric:tabular-nums}.app .bar{opacity:.55;height:6px;border-radius:3px}.ac{display:block;font-size:.82em;margin-top:3px}
.ac.up{color:var(--look)}.ac.down{color:var(--clear)}ul.new{margin:4px 0 0;padding-left:18px}ul.new li{padding:2px 0}
/* the ask, settings */
.ask{border-color:var(--accent);box-shadow:inset 0 0 0 1px var(--accent)}.actions{display:flex;gap:8px;flex-wrap:wrap;margin-top:10px}.actions form{margin:0}
.notice.bad h2{color:var(--off)}
#settings>summary{font-size:1em}#settings h2{margin:18px 0 6px}
.opt{display:flex;gap:10px;align-items:flex-start;padding:8px 0;margin:0}.opt input{margin-top:5px;flex:none}
.dev{display:flex;justify-content:space-between;align-items:center;gap:8px;padding:8px 0;border-top:1px solid var(--line)}
.privacy{color:var(--muted);font-size:.82em;text-align:center;margin:20px 8px}
.app .webonly{display:none}.app .hero{margin-top:4px}
</style></head><body${if (script != null) " data-page=\"$script\"" else ""}>$body</body></html>"""

    const val DEFAULT_PACKAGE = "com.flyboybyte.focusfence"

    private const val GET_APP = "https://github.com/flyboy-byte/focusfence/releases/latest"
    private const val RUN_SERVER = "https://github.com/flyboy-byte/focusfence/blob/main/server/README.md"
    private const val PRIVACY = "https://flyboy-byte.github.io/focusfence/privacy.html"

    /**
     * "/": nothing here is private to the server, so it needs no sign-in and lists nobody. The one list, reports this
     * browser has already joined, is built in the browser by report.js from its own storage (plan 19).
     */
    fun homePage(version: String): String = page("Focus Fence", buildString {
        append("<h1>Focus Fence</h1><p>This server passes accountability reports between a phone and the people its owner chose. ")
        append("Reports are sealed on the phone; the server can't read them.</p>")
        append("<div class='card' id='mine' hidden><h2>Reports in this browser</h2><div id='minelist'></div></div>")
        append("<div class='card'><h2>Have an invite or group code?</h2><form action='/c' method='get'>")
        append("<label>Your code<br><input name='code' maxlength='20' autocomplete='off' autocapitalize='characters' required></label>")
        append("<p><button>Continue</button></p></form>")
        append("<p class='muted'><b>Partner invite:</b> from one person, used once. Join here to see their report in this browser ")
        append("without alerts, or join in the app to get alerts too.<br><b>Group code:</b> shared by a group, joined in the app only.")
        append("<br>Both are 8 characters and last 24 hours. If a code isn't accepted, ask for a new one.</p></div>")
        append("<div class='card'><h2>Want someone to see your report?</h2><p>Add them from your phone: Focus Fence → Partners → ")
        append("<b>Add a partner</b>. They get a code, a QR code or an email. Partners can't be added from this page.</p></div>")
        append("<div class='card'><h2>Already a partner?</h2><p>Open the report from the Focus Fence app under Partners, ")
        append("or from the link in an alert email.</p></div>")
        append("<div class='card'><h2>This server</h2><p><b class='ok'>Running</b>, version ${esc(version)}.</p>")
        append("<p class='muted'>App connection version ${app.focusfence.dns.Protocol.LEVEL}; apps from version ")
        append("${app.focusfence.dns.Protocol.OLDEST} work with it. The app says under Partners if either side needs an update.</p></div>")
        append("<p class='muted'><a href='$GET_APP'>Get the Focus Fence app</a> (Android) · <a href='$PRIVACY'>How your data is handled</a> · ")
        append("<a href='$RUN_SERVER'>Run your own server</a></p>")
    }, "home")

    /**
     * Plan 13: what an invite opens, from the email (/j/, [link]) or the QR code (/c/, [code]). report.js makes this
     * browser's key pair and joins, or (on Android) offers the app with the invite in an intent. [owner] null: the invite
     * isn't valid (expired, used, or never was).
     */
    fun joinPage(owner: String?, link: String, code: String, pkg: String = DEFAULT_PACKAGE): String {
        if (owner == null) return page("Invite not valid", "<h1>This invite isn't valid</h1><p>It may have expired (invites last " +
            "24 hours) or been used already. If you joined with it, open the report from any alert email or from the app. " +
            "Otherwise ask for a new invite.</p>")
        return page("See ${owner}'s report", buildString {
            append("<h1>See ${esc(owner)}'s report</h1>")
            append("<div id='join' data-link='${esc(link)}' data-code='${esc(code)}' data-package='${esc(pkg)}'>")
            append("<p class='muted'>This browser becomes one of your devices. It makes its own key, so this server can't read the report.</p>")
            append("<label>Your name (${esc(owner)} sees this)<br><input id='jname' maxlength='60' autocomplete='name'></label>")
            append("<p><button type='button' id='jgo'>Join in this browser</button></p>")
            append("<p id='openapp'></p><p id='jmsg' class='muted'></p></div>")
            append("<noscript><p class='bad'>Joining needs JavaScript: this browser makes the key that opens the report.</p></noscript>")
            if (link.isEmpty()) append("<p class='muted'>Joined in a browser by code, you see the report but get no alerts. For alerts, join in the Focus Fence app.</p>")
        }, "join")
    }

    /** Plan 14: a group code's QR opens this. Groups are phones only (every member is watched), so no browser join. */
    fun groupJoinPage(name: String, members: List<String>, server: String, code: String, pkg: String = DEFAULT_PACKAGE): String =
        page("Join ${name}", buildString {
            append("<h1>Join ${esc(name)}</h1>")
            append("<p>${esc(members.joinToString(", "))}. Everyone in the group sees each other's report.</p>")
            append(openInApp("join", server, code, pkg))
            append("<p class='muted'>A group is joined from the app on your phone. No app yet? The link above gets it. Or type ")
            append("<b>${esc(code.chunked(4).joinToString("-"))}</b> under Partners → Join with a code.</p>")
        })

    /** "Open in the app": no server is built into the app, so the link carries this one. */
    private fun openInApp(host: String, server: String, code: String, pkg: String): String {
        val q = "server=" + java.net.URLEncoder.encode(server, "UTF-8") + "&code=" + java.net.URLEncoder.encode(code, "UTF-8")
        val fallback = java.net.URLEncoder.encode(GET_APP, "UTF-8")
        val link = "intent://$host?$q#Intent;scheme=focusfence;package=${pkg.filter { it.isLetterOrDigit() || it == '.' || it == '_' }};S.browser_fallback_url=$fallback;end"
        return "<p><b><a href='${esc(link)}'>Open in the Focus Fence app</a></b></p>"
    }

    /** Plan 28: the old phone's QR code, opened with the new phone's camera. Says nothing about whether the code is good. */
    fun movePage(server: String, code: String, pkg: String): String = page("Moving to a new phone", "<h1>Moving to a new phone</h1>" +
        openInApp("move", server, code, pkg) + "<p class='muted'>Do this on the new phone. No app yet? The link gets it. Or choose " +
        "\u201cI'm moving from another phone\u201d in the app and type <b>${esc(code.chunked(4).joinToString("-"))}</b>.</p>")

    fun message(title: String, text: String): String =
        page(title, "<h1>${esc(title)}</h1><p>${esc(text)}</p>")

    fun partnerPage(
        partner: Store.Partner,
        owner: String,
        deviceOnline: Boolean,
        lastSeenMs: Long,
        notice: String?,
        ask: Store.UnlockRequest? = null,
        emailsAlerts: Boolean = false,
        filterOffMs: Long? = null,
        openSettings: Boolean = false,
    ): String = page("${owner}'s report", buildString {
        val t = partner.token
        // The app shows its own title, and there the link isn't something to keep (body.app, set by report.js).
        append("<h1 class='webonly'>${esc(owner)}'s report</h1>")
        append("<p class='lede webonly'>For ${esc(partner.name)} · keep this link private, it's your login.</p>")
        if (notice != null) append("<div class='card'>${esc(notice)}</div>")
        // Plan 12 §3: an open "ask a partner" request, answerable without the key or JavaScript.
        val askAction = ask?.let { app.focusfence.dns.GuardPolicy.Action.fromKey(it.action) }
        if (ask != null && askAction != null) append(
            "<section class='card ask'><h2>${esc(owner)} asks for your OK to ${esc(app.focusfence.dns.UnlockAsk.what(askAction))}.</h2>" +
                "<p class='muted'>Asked ${time(ask.askedMs)}; it lapses ${time(ask.askedMs + app.focusfence.dns.UnlockAsk.LAPSE_MS)}. " +
                "Approving lets them do only this, for ${app.focusfence.dns.UnlockAsk.GRANT_MS / 60_000} minutes. Without an answer they can still wait it out.</p>" +
                "<div class='actions'><form method='post' action='/p/$t/unlock/${esc(ask.id)}'><input type='hidden' name='d' value='approve'><button>Approve</button></form>" +
                "<form method='post' action='/p/$t/unlock/${esc(ask.id)}'><input type='hidden' name='d' value='deny'><button class='quiet'>Say no</button></form></div></section>"
        )
        // The first thing a partner wants to know, readable without the key or JavaScript. report.js redraws it from the
        // opened report (plan 22) and reads the check-in and filter-off times from these attributes.
        val attrs = "id='hero' data-online='${if (deviceOnline) 1 else 0}' data-seen='$lastSeenMs'" + (filterOffMs?.let { " data-off='$it'" } ?: "")
        val seen = if (deviceOnline) "<span id='seen' data-online='1' data-t='$lastSeenMs'>Last check-in ${time(lastSeenMs)}</span>"
        else "<span id='seen' data-online='0' data-t='$lastSeenMs'>Silent since ${time(lastSeenMs)}</span>"
        append(
            if (filterOffMs != null) "<div class='hero off' $attrs><span class='ic'>${icon(OFF_ICON)}</span><div><b class='ht'>Website filter is off</b>" +
                "<p class='hd'>Reported ${time(filterOffMs)}. Websites aren't being filtered.</p><p class='hm'>$seen</p></div></div>"
            else if (deviceOnline) "<div class='hero clear' $attrs><span class='ic'>${icon(CLEAR_ICON)}</span><div><b class='ht'>Checking in normally</b>" +
                "<p class='hm'>$seen. The phone checks in about every 15 minutes.</p></div></div>"
            else "<div class='hero silent' $attrs><span class='ic'>${icon(SILENT_ICON)}</span><div><b class='ht'>$seen</b>" +
                "<p class='hd'>Protection may be off, the phone may be off or out of signal, or the app may have been removed.</p></div></div>"
        )
        // D-023: the report is sealed on the phone; /static/report.js opens it with this browser's own key.
        append("<div id='report' data-owner='${esc(owner)}'><p class='muted'>Opening the encrypted report…</p></div>")
        append("<noscript><p class='bad'>The report is end-to-end encrypted and opens with JavaScript in this browser.</p></noscript>")
        // Plan 12 §5: how alerts reach them. The time zone comes from their browser (report.js fills #tz).
        append("<details class='card' id='settings'${if (openSettings) " open" else ""}><summary>Alert settings and devices</summary>")
        append("<h2>How alerts reach you</h2>")
        append("<p class='muted'>" + when {
            partner.devices.any { it.kind == Store.KIND_APP } && !emailsAlerts -> "As notifications in the Focus Fence app." +
                (if (partner.email.isNotEmpty() && !partner.emailFallback) " Email backup is off: if the app can't show them, nothing else will." else "")
            emailsAlerts -> "By email to ${esc(mask(partner.email))}."
            else -> "They don't: you joined in a browser by code. Join in the Focus Fence app to get alerts."
        } + "</p>")
        val lvl = app.focusfence.dns.AlertPrefs.Level.fromKey(partner.alertLevel)
        fun radio(l: app.focusfence.dns.AlertPrefs.Level, label: String) =
            "<label class='opt'><input type='radio' name='level' value='${l.key}'${if (l == lvl) " checked" else ""}><span>$label</span></label>"
        append("<form method='post' action='/p/$t/prefs'>")
        append(radio(app.focusfence.dns.AlertPrefs.Level.ALL, "Every alert, as it happens"))
        append(radio(app.focusfence.dns.AlertPrefs.Level.DAILY, "Important ones as they happen; the rest in one message a day, when quiet hours end (7 am without them)"))
        append(radio(app.focusfence.dns.AlertPrefs.Level.IMPORTANT, "Important ones only; the rest stay in this report"))
        fun hours(name: String, sel: Int) = "<select name='$name'>" + (0..23).joinToString("") { h ->
            "<option value='$h'${if (h == sel) " selected" else ""}>${app.focusfence.dns.AlertPrefs.hourLabel(h)}</option>"
        } + "</select>"
        append("<label class='opt'><input type='checkbox' name='quiet'${if (partner.quiet) " checked" else ""}><span>Quiet hours: nothing from " +
            hours("from", partner.quietFrom) + " to " + hours("to", partner.quietTo) + "; what came in meanwhile arrives together when they end</span></label>")
        append("<input type='hidden' name='tz' id='tz' value=''><p class='muted'>Your time zone: <span id='tzname'>${esc(partner.zone)}</span>. Important: the phone going silent, protection turned off, flagged screenshots, requests for your OK, and anything loosened.</p>")
        if (partner.email.isNotEmpty() && partner.devices.any { it.kind == Store.KIND_APP }) {
            append("<input type='hidden' name='fb_shown' value='1'><label class='opt'><input type='checkbox' name='fallback'${if (partner.emailFallback) " checked" else ""}><span>" +
                "Email me if the app can't show alerts or stops checking for ${Store.APP_QUIET_MS / 86_400_000} days</span></label>")
        }
        append("<button>Save</button></form>")
        // Plan 13: every device that opens this report. The owner sees the same list.
        append("<h2>Your devices</h2>")
        for (d in partner.devices) append("<div class='dev'><span>${esc(d.label)}<span class='sub'>${if (d.kind == Store.KIND_APP) "app" else "browser"} · added ${time(d.addedMs)}" +
            (if (d.sealed == null) " · waiting for the key" else "") + "</span></span>" +
            (if (partner.devices.size > 1) "<form method='post' action='/p/$t/devices/${esc(d.id)}/remove'><button class='quiet'>Remove</button></form>" else "") +
            "</div>")
        append("<p class='muted'>To read on another device, open this page there: it offers to add that browser.</p>")
        // Plan 28: their old phone is gone. report.js shows it in a browser that can prove it holds its key.
        append("<div id='newphone' hidden><h2>${esc(owner)} has a new phone</h2><p class='muted'>Only if their old phone is gone. " +
            "Ask ${esc(owner)} for the code on the new one, by voice or in person.</p>" +
            "<label for='mcode'>Code</label> <input id='mcode' autocomplete='off' autocapitalize='characters' maxlength='12'> <button type='button' id='mgo'>Continue</button>" +
            "<p id='mmsg' role='status'></p><div id='mconfirm' hidden><button type='button' id='myes'>Approve this phone</button></div></div>")
        append("<h2>Leave</h2><form method='post' action='/p/$t/leave'><button class='danger'>Stop being their partner</button></form>")
        append("</details>")
        append("<p class='privacy'>${esc(owner)} can see when you last opened this report, not what you looked at. " +
            "End-to-end encrypted: this server stores the report but cannot read it.</p>")
    }, "report")

    // The same line icons report.js draws (its PATHS), for the headline before the report opens.
    private const val CLEAR_ICON = "M5 12.5l4.5 4.5L19 7.5"
    private const val OFF_ICON = "M12 3l7.5 3v5.5c0 4.6-3.1 8.2-7.5 9.5-4.4-1.3-7.5-4.9-7.5-9.5V6zM4 4l16 16"
    private const val SILENT_ICON = "M9.2 9.5a2.8 2.8 0 1 1 3.9 2.6c-.7.3-1.1.9-1.1 1.6v.6M12 17.5v.01"
    private fun icon(d: String) = "<svg viewBox='0 0 24 24' aria-hidden='true'><path d='$d'/></svg>"

    fun mask(phoneOrEmail: String): String = when {
        '@' in phoneOrEmail -> phoneOrEmail.substringBefore('@').take(2) + "…@" + phoneOrEmail.substringAfter('@')
        phoneOrEmail.length > 4 -> "••" + phoneOrEmail.takeLast(4)
        else -> "••"
    }
}
