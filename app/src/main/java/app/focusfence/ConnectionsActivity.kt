package app.focusfence

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.text.format.DateUtils
import android.view.View
import android.widget.LinearLayout
import androidx.appcompat.app.AppCompatActivity
import app.focusfence.data.ConnectionLog
import app.focusfence.data.DnsUpstreamStore
import app.focusfence.data.ListDownloads
import app.focusfence.data.ListRefresh
import app.focusfence.databinding.ActivityConnectionsBinding
import app.focusfence.databinding.RowPrefBinding
import app.focusfence.dns.Connections
import app.focusfence.dns.Connections.Kind
import app.focusfence.dns.Connections.State
import app.focusfence.dns.Upstreams
import app.focusfence.sync.SyncStore
import app.focusfence.ui.Tiles
import app.focusfence.update.Updates
import app.focusfence.vpn.DnsVpnService

/** Every connection the app can make ([Connections]): whether it's on, where it goes and when it last happened. */
class ConnectionsActivity : AppCompatActivity() {
    private lateinit var b: ActivityConnectionsBinding

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        b = ActivityConnectionsBinding.inflate(layoutInflater)
        setContentView(b.root)
        setSupportActionBar(b.toolbar)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        b.toolbar.setNavigationOnClickListener { finish() }
        b.connectionsPage.setOnClickListener {
            runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(getString(R.string.conn_page_url)))) }
        }
    }

    override fun onResume() {
        super.onResume()
        val resolver = Upstreams.chosen(DnsUpstreamStore.load(this))
        val servers = (SyncStore.seen(this).map { it.server } + SyncStore.serverUrl(this))
            .mapNotNull { Uri.parse(it).host }.distinct()
        val phone = Connections.Phone(
            filterRunning = DnsVpnService.isRunning, ownResolver = resolver != null,
            lists = ListDownloads.isOn(this), updates = Updates.isEnabled(this), partners = servers.isNotEmpty(),
        )
        val own = Connections.ownNow(phone)
        b.connectionsNow.text = when {
            own.isNotEmpty() -> getString(R.string.conn_now_some, own.joinToString(", ") { getString(title(it)) })
            phone.filterRunning -> getString(R.string.conn_now_lookups)
            else -> getString(R.string.conn_now_none)
        }
        b.connectionsAuto.removeAllViews()
        b.connectionsTap.removeAllViews()
        val chosenHost = resolver?.entries?.filterIsInstance<Upstreams.Entry.Doh>()?.firstOrNull()?.let { Uri.parse(it.url).host }
        for (kind in Kind.values()) {
            val hosts = if (kind == Kind.PARTNERS) servers else Connections.hosts(kind, chosenHost)
            addRow(if (kind.onTapOnly) b.connectionsTap else b.connectionsAuto, kind, Connections.state(kind, phone), hosts)
        }
        Tiles.group(b.connectionsAuto)
        Tiles.group(b.connectionsTap)
    }

    private fun addRow(into: LinearLayout, kind: Kind, state: State, hosts: List<String>) {
        val row = RowPrefBinding.inflate(layoutInflater, into, true)
        row.prefTitle.setText(title(kind))
        row.prefSummary.text = listOfNotNull(
            getString(about(kind)),
            hosts.takeIf { it.isNotEmpty() }?.let { getString(R.string.conn_to, it.joinToString(", ")) },
            last(kind),
        ).joinToString("\n")
        row.prefSummary.visibility = View.VISIBLE
        row.prefValue.setText(
            when (state) {
                State.ON -> R.string.home_on
                State.OFF -> R.string.home_off
                State.IF_NEEDED -> R.string.conn_if_needed
                State.ON_TAP -> R.string.conn_on_tap
                State.NOT_SET_UP -> R.string.conn_not_set_up
            },
        )
        row.prefValue.visibility = View.VISIBLE
        // Where it is turned on or off; nothing to open for the ones that only answer a tap.
        val open = when (kind) {
            Kind.LOOKUPS -> MainActivity.tabIntent(this, R.id.nav_home)
            Kind.BACKUP, Kind.LISTS, Kind.UPDATE_CHECK -> MainActivity.tabIntent(this, R.id.nav_settings)
            Kind.PARTNERS -> Intent(this, AccountabilityActivity::class.java)
            Kind.CHECK, Kind.UPDATE_DOWNLOAD, Kind.WEB -> null
        }
        if (open == null) row.prefChevron.visibility = View.GONE else row.root.setOnClickListener { startActivity(open) }
    }

    /** Lists and update checks kept their own times before this screen existed. Web links open in the browser: no time. */
    private fun last(kind: Kind): String? {
        if (kind == Kind.WEB) return null
        val at = maxOf(ConnectionLog.lastAt(kind), when (kind) {
            Kind.LISTS -> ListRefresh.lastDownload(this) ?: 0
            Kind.UPDATE_CHECK -> Updates.lastCheck(this)
            else -> 0
        })
        if (at == 0L) return getString(R.string.conn_never)
        if (System.currentTimeMillis() - at < DateUtils.MINUTE_IN_MILLIS) return getString(R.string.conn_last, getString(R.string.conn_just_now))
        return getString(R.string.conn_last, DateUtils.getRelativeTimeSpanString(at, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS))
    }

    private fun title(kind: Kind) = when (kind) {
        Kind.LOOKUPS -> R.string.conn_lookups
        Kind.BACKUP -> R.string.conn_backup
        Kind.LISTS -> R.string.conn_lists
        Kind.UPDATE_CHECK -> R.string.conn_update_check
        Kind.PARTNERS -> R.string.conn_partners
        Kind.CHECK -> R.string.conn_check
        Kind.UPDATE_DOWNLOAD -> R.string.conn_update_download
        Kind.WEB -> R.string.conn_web
    }

    private fun about(kind: Kind) = when (kind) {
        Kind.LOOKUPS -> R.string.conn_lookups_about
        Kind.BACKUP -> R.string.conn_backup_about
        Kind.LISTS -> R.string.conn_lists_about
        Kind.UPDATE_CHECK -> R.string.conn_update_check_about
        Kind.PARTNERS -> R.string.conn_partners_about
        Kind.CHECK -> R.string.conn_check_about
        Kind.UPDATE_DOWNLOAD -> R.string.conn_update_download_about
        Kind.WEB -> R.string.conn_web_about
    }
}
