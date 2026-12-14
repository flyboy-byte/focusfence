package app.focusfence.ui

import android.content.Intent
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.fragment.app.Fragment
import app.focusfence.dns.GuardPolicy
import app.focusfence.DomainDetailActivity
import app.focusfence.R
import app.focusfence.UiUtil
import app.focusfence.data.BlockedAppsStore
import app.focusfence.data.BlocklistStore
import app.focusfence.data.UsageStore
import app.focusfence.databinding.FragmentBlocklistBinding
import app.focusfence.dns.BlockRule
import app.focusfence.dns.BlockHistory
import app.focusfence.dns.BlockingSummary
import app.focusfence.dns.Blocklist
import java.time.LocalDate
import java.util.Locale

class BlocklistFragment : Fragment() {

    companion object {
        private const val SECTION_SITES = "sites"
        private const val SECTION_APPS = "apps"

        /** Collapse state survives tab switches for the life of the process. */
        private val collapsedGroups = mutableSetOf<String>()
    }

    private var _binding: FragmentBlocklistBinding? = null
    private val binding get() = _binding!!
    private lateinit var adapter: GroupedBlocklistAdapter

    /** Read off the main thread (the log, UsageStats) and kept a minute, so the tab opens at once and never polls. */
    private var history: List<BlockHistory.Entry>? = null
    private var usage: List<Pair<String, Long>>? = null
    /** Each app's usual day over the week before today ([app.focusfence.dns.AppWeek.usual]); null without data. */
    private var usual: Map<String, Long>? = null
    private var installs: List<app.focusfence.dns.AppWeek.Install> = emptyList()
    private var loadedAt = 0L
    /** The app bar tapped in today's usage graph; its Limit button shows. */
    private var selectedApp: String? = null
    private val worker = java.util.concurrent.Executors.newSingleThreadExecutor()

    override fun onCreateView(
        inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?,
    ): View {
        _binding = FragmentBlocklistBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        adapter = GroupedBlocklistAdapter(
            onSectionAdd = { key ->
                if (key == SECTION_APPS) UiUtil.chooseBlockedApps(requireContext()) { refresh() }
                else startActivity(Intent(requireContext(), DomainDetailActivity::class.java))
            },
            onLinkClick = { key ->
                when (key) {
                    "usage_access" -> runCatching { startActivity(Intent(android.provider.Settings.ACTION_USAGE_ACCESS_SETTINGS)) }
                    "left" -> {}
                    "stats" -> startActivity(Intent(requireContext(), app.focusfence.StatsActivity::class.java))
                    else -> startActivity(Intent(requireContext(),
                        if (key == "history" || key == "today") app.focusfence.BlockHistoryActivity::class.java else app.focusfence.CategoriesActivity::class.java))
                }
            },
            onQuickAddSite = { text, result -> quickAdd(text, result) },
            onQuickAddApps = { UiUtil.chooseBlockedApps(requireContext()) { refresh() } },
            onLimitApp = { pkg -> UiUtil.editAppRule(requireActivity(), pkg) { refresh() } },
            onSelectApp = { pkg -> selectedApp = if (selectedApp == pkg) null else pkg; refresh() },
            onHeaderClick = { key ->
                if (!collapsedGroups.remove(key)) collapsedGroups.add(key)
                refresh()
            },
            onDomainClick = { rule ->
                startActivity(DomainDetailActivity.intent(requireContext(), rule.domain))
            },
            onDomainDelete = { rule ->
                UiUtil.guard(requireContext(), GuardPolicy.Action.REMOVE_BLOCK_RULE) {
                    BlocklistStore.remove(requireContext(), rule.domain)
                    refresh()
                }
            },
            onAppClick = { pkg -> UiUtil.editAppRule(requireActivity(), pkg) { refresh() } },
            onAppRemove = { pkg ->
                val context = requireContext()
                UiUtil.guard(context, GuardPolicy.Action.UNBLOCK_APP) {
                    BlockedAppsStore.set(context, BlockedAppsStore.get(context) - pkg)
                    refresh()
                }
            },
        )
        binding.blockList.adapter = adapter
    }

    override fun onResume() {
        super.onResume()
        refresh()
        load()
    }

    /** Adding a block is tightening, so it is never behind strict mode. [result] gets an error string or null. */
    private fun quickAdd(text: String, result: (Int?) -> Unit) {
        val ctx = requireContext()
        val domain = Blocklist.normalize(text)
        when {
            domain == null -> result(R.string.quick_add_bad)
            BlocklistStore.rules(ctx).any { it.domain == domain } -> result(R.string.quick_add_have)
            else -> {
                BlocklistStore.upsert(ctx, BlockRule(domain))
                android.widget.Toast.makeText(ctx, getString(R.string.quick_add_done, domain), android.widget.Toast.LENGTH_SHORT).show()
                result(null)
                refresh()
            }
        }
    }

    private fun load() {
        if (System.currentTimeMillis() - loadedAt < 60_000 && history != null) return
        val ctx = requireContext().applicationContext
        worker.execute {
            val h = runCatching {
                app.focusfence.data.EventLog.init(ctx)
                app.focusfence.data.EventLog.flushAsync()
                val records = ArrayList<Map<String, Any?>>()
                app.focusfence.data.EventLog.forEachLine(app.focusfence.data.EventLog.Channel.ACTIVITY, "\"blocked\"") { line ->
                    app.focusfence.dns.LogJson.decode(line)?.let(records::add)
                }
                BlockHistory.entries(records.asSequence())
            }.getOrNull()
            val week = if (app.focusfence.monitor.UsageCollector.hasAccess(ctx)) runCatching { weekUsage(ctx) }.getOrNull() else null
            val n = runCatching { app.focusfence.monitor.AppInstalls.recent(ctx) }.getOrDefault(emptyList())
            view?.post {
                if (_binding == null) return@post
                history = h; usage = week?.first; usual = week?.second; installs = n; loadedAt = System.currentTimeMillis()
                refresh()
            }
        }
    }

    /**
     * Foreground time per app since midnight, the same way "This week" counts it ([app.focusfence.dns.AppTime]), and
     * each app's usual day over the 7 days before.
     */
    private fun weekUsage(ctx: android.content.Context): Pair<List<Pair<String, Long>>, Map<String, Long>?> {
        val zone = java.time.ZoneId.systemDefault()
        val today = LocalDate.now(zone)
        val from = today.minusDays(7).atStartOfDay(zone).toInstant().toEpochMilli()
        val now = System.currentTimeMillis()
        val pm = ctx.packageManager
        val home = pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), 0)
            .map { it.activityInfo.packageName }.toSet()
        val time = app.focusfence.dns.AppTime(zone, ignoredPackages = app.focusfence.monitor.AppCatalog.overlays(ctx), hiddenPackages = home)
        val usm = ctx.getSystemService(android.app.usage.UsageStatsManager::class.java)
        usm?.queryEvents(from, now)?.let { events ->
            val e = android.app.usage.UsageEvents.Event()
            while (events.hasNextEvent()) { events.getNextEvent(e); time.feed(e.timeStamp, e.eventType, e.packageName) }
        }
        time.finish(now)
        val before = (1L..7L).map { today.minusDays(it) }.map { d -> time.apps(d).toMap() }
        return time.apps(today) to app.focusfence.dns.AppWeek.usual(before)
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }

    override fun onDestroy() {
        super.onDestroy()
        worker.shutdown()
    }

    private fun refresh() {
        // A row's corners depend on its neighbours, so reshape every row once the list has changed.
        adapter.submitList(buildRows()) { adapter.notifyItemRangeChanged(0, adapter.itemCount) }
    }

    private fun buildRows(): List<Row> {
        val context = requireContext()
        val rules = BlocklistStore.rules(context)
        val dayKey = LocalDate.now().toString()

        val groups = listOf(
            Triple("always", R.string.group_always) { r: BlockRule ->
                !r.isScheduled && !r.hasBudget && !r.hasPathExceptions
            },
            Triple("window", R.string.group_window) { r: BlockRule -> r.isScheduled },
            Triple("budget", R.string.group_budget) { r: BlockRule -> r.hasBudget },
            Triple("paths", R.string.group_paths) { r: BlockRule -> r.hasPathExceptions },
        )

        val rows = mutableListOf<Row>()
        val on = app.focusfence.dns.Categories.BUNDLES.count {
            app.focusfence.data.CategoryStore.policy(context, it.id) != app.focusfence.dns.Categories.Policy.OFF
        }
        topRows(context, rows, rules, dayKey)

        // Block lists next: they do most of the blocking.
        rows.add(Row.Section("lists", getString(R.string.blocking_lists), addLabel = null))
        rows.add(
            Row.Link(
                "categories", getString(R.string.categories_title),
                getString(R.string.blocking_lists_value, app.focusfence.data.CategoryStore.baseTier(context).label.substringBefore(" —"), on),
            )
        )

        rows.add(Row.Section(SECTION_SITES, getString(R.string.blocking_sites), getString(R.string.blocking_add_site)))
        if (rules.isEmpty()) rows.add(Row.Hint(getString(R.string.blocking_sites_empty), "sites_empty"))
        // Group headings only help when there's more than one kind of rule.
        val kinds = groups.count { (_, _, p) -> rules.any(p) }

        for ((key, titleRes, predicate) in groups) {
            val members = rules.filter(predicate)
            if (members.isEmpty()) continue
            if (kinds == 1) {
                members.forEach { rows.add(Row.Domain(it, summaryFor(it, dayKey))) }
                continue
            }
            val expanded = key !in collapsedGroups
            rows.add(
                Row.Header(
                    key,
                    getString(R.string.group_title_fmt, getString(titleRes), members.size),
                    expanded,
                )
            )
            if (expanded) {
                members.forEach { rows.add(Row.Domain(it, summaryFor(it, dayKey))) }
            }
        }

        val apps = BlockedAppsStore.rules(context)
        rows.add(Row.Section(SECTION_APPS, getString(R.string.blocking_apps), getString(R.string.blocking_add_app)))
        run {
            if (apps.isEmpty()) {
                rows.add(Row.Hint(getString(R.string.blocking_apps_empty), "apps_empty"))
            } else {
                apps.forEach {
                    rows.add(
                        Row.App(
                            it.domain,
                            UiUtil.appLabel(context, it.domain),
                            UiUtil.appRuleSummary(context, it),
                        )
                    )
                }
            }
        }
        activityRows(context, rows)
        // Obvious on purpose (maintainer's call, 2026-11-25): what got blocked, sites and trackers.
        rows.add(rows.indexOfFirst { it is Row.Section && it.key == "usage" }, Row.Action("history", getString(R.string.history_open)))
        return rows
    }

    /**
     * The first screen (plan 25 item 7): what is blocked, a field to block more and what is left today. [BlockingSummary] decides every number; this only words and orders them.
     */
    private fun topRows(context: android.content.Context, rows: MutableList<Row>, rules: List<BlockRule>, dayKey: String) {
        // The core lists (adult, bypass) are always on; any other list that is on is a "more list".
        val more = app.focusfence.dns.Categories.BUNDLES.count {
            !it.core && app.focusfence.data.CategoryStore.policy(context, it.id) != app.focusfence.dns.Categories.Policy.OFF
        }
        val g = BlockingSummary.glance(more, rules.size, BlockedAppsStore.rules(context).size)
        val parts = listOf(
            getString(R.string.blocking_glance_lists, getString(R.string.blocking_glance_core)),
            if (g.extraLists > 0) getString(R.string.blocking_glance_more_lists, g.extraLists) else null,
            getString(R.string.blocking_glance_sites, g.sites),
            getString(R.string.blocking_glance_apps, g.apps),
        ).filterNotNull()
        rows.add(Row.Card("categories", getString(R.string.blocking_glance_title), parts.joinToString(" · ")))
        rows.add(Row.QuickAdd)

        val zone = java.time.ZoneId.systemDefault()
        val now = java.time.LocalTime.now(zone)
        val left = BlockingSummary.timeLeft(
            rules,
            { d -> (UsageStore.usedMillisOn(context, d, dayKey) / 60_000L).toInt() },
            now.hour * 60 + now.minute, System.currentTimeMillis(),
        )
        if (left.isNotEmpty()) {
            val lines = left.take(6).map { l ->
                when (l) {
                    is BlockingSummary.Left.Budget ->
                        if (l.exhausted) getString(R.string.left_budget_out, l.domain, l.used) else getString(R.string.left_budget, l.domain, l.remaining, l.total)
                    is BlockingSummary.Left.Window ->
                        getString(if (l.blockedNow) R.string.left_window_blocked else R.string.left_window_open, l.domain, formatMinute(l.changeAtMinute))
                    is BlockingSummary.Left.Until ->
                        getString(R.string.left_until, l.domain,
                            android.text.format.DateUtils.formatDateTime(context, l.untilMs, android.text.format.DateUtils.FORMAT_SHOW_TIME or android.text.format.DateUtils.FORMAT_ABBREV_ALL))
                }
            }
            rows.add(Row.Card("left", getString(R.string.left_title), lines.joinToString("\n")))
        }
    }

    /** What got blocked and where the time went: below the rules, which are what this tab is for. */
    private fun activityRows(context: android.content.Context, rows: MutableList<Row>) {
        val zone = java.time.ZoneId.systemDefault()
        history?.let { h ->
            val today = java.time.LocalDate.now(zone)
            val t = BlockingSummary.blockedToday(h, today.atStartOfDay(zone).toInstant().toEpochMilli(), today.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli())
            val body = if (t.count == 0) getString(R.string.today_none)
            else getString(R.string.today_count, t.count) + "\n" + getString(R.string.today_top, t.top.joinToString(", ") { it.first })
            rows.add(Row.Card("today", getString(R.string.today_title), body))
        }

        rows.add(Row.Section("usage", getString(R.string.use_title), addLabel = null))
        val u = usage
        if (!app.focusfence.monitor.UsageCollector.hasAccess(context)) {
            rows.add(Row.Card("usage_access", getString(R.string.use_need_title), getString(R.string.use_need_access)))
        } else if (u != null) {
            val mine = setOf(context.packageName)
            val top = BlockingSummary.topApps(u, mine)
            if (top.isEmpty()) rows.add(Row.Hint(getString(R.string.use_none), "use_none"))
            val biggest = (top.maxOfOrNull { it.second } ?: 1L).coerceAtLeast(1L)
            top.forEach { (pkg, ms) ->
                val delta = app.focusfence.dns.AppWeek.change(ms, usual, pkg)
                val change = delta?.let { d ->
                    getString(if (d > 0) R.string.use_more else R.string.use_less, app.focusfence.dns.AppTime.format(kotlin.math.abs(d)))
                }
                rows.add(Row.AppUse(pkg, UiUtil.appLabel(context, pkg), app.focusfence.dns.AppTime.format(ms), ms.toFloat() / biggest, pkg == selectedApp, change, (delta ?: 0) > 0))
            }
        }
        // Apps first installed this week: a new app is often how a habit moves somewhere the rules don't reach yet.
        if (installs.isNotEmpty()) {
            val now = System.currentTimeMillis()
            rows.add(Row.Card("installed", resources.getQuantityString(R.plurals.use_installed_title, installs.size, installs.size),
                installs.joinToString("\n") { getString(R.string.use_installed_line, it.label,
                    android.text.format.DateUtils.getRelativeTimeSpanString(it.firstInstallMs, now, android.text.format.DateUtils.DAY_IN_MILLIS)) }))
        }
    }

    private fun summaryFor(rule: BlockRule, dayKey: String): String {
        val context = requireContext()
        return when {
            rule.hasPathExceptions ->
                getString(R.string.rule_paths, rule.allowPaths.joinToString(", "))
            rule.hasBudget -> {
                val usedMinutes =
                    (UsageStore.usedMillisOn(context, rule.domain, dayKey) / 60_000L).toInt()
                if (usedMinutes >= rule.budgetMinutes) {
                    getString(R.string.rule_budget_exhausted, rule.budgetMinutes)
                } else {
                    getString(R.string.rule_budget, rule.budgetMinutes, usedMinutes)
                }
            }
            rule.isScheduled -> getString(
                R.string.rule_window,
                formatMinute(rule.startMinute),
                formatMinute(rule.endMinute),
            )
            else -> getString(R.string.rule_always)
        }
    }

    private fun formatMinute(m: Int): String =
        String.format(Locale.ROOT, "%02d:%02d", m / 60, m % 60)
}
