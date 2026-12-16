package app.focusfence.monitor

import android.accessibilityservice.AccessibilityService
import android.graphics.Bitmap
import android.hardware.HardwareBuffer
import android.os.Build
import android.util.Log
import android.view.Display
import androidx.annotation.RequiresApi
import app.focusfence.data.EventLog
import app.focusfence.data.MonitorSettings
import app.focusfence.dns.CapturePolicy
import app.focusfence.dns.Classification
import app.focusfence.dns.LogEvents
import app.focusfence.dns.WatchScope
import app.focusfence.dns.VerifierInput
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Takes sparse accountability screenshots of watched apps and classifies them on
 * device. A clear picture is kept only as the owner's own review copy
 * ([app.focusfence.data.ReviewStore]); partners get a blurred thumbnail of a flag.
 *
 * Capture only ever happens when the owner has enabled it, only inside apps the
 * owner chose to watch, and only while the [CaptureIndicator] notification is
 * showing. `takeScreenshot` needs API 30+; on older devices screenshot capture
 * is simply unavailable (text capture still works).
 *
 * Timing is the pure [CapturePolicy]; all image work runs on a background
 * executor, never the main or accessibility thread.
 */
object ScreenCapture {

    private const val TAG = "FocusFenceCapture"

    private val worker = Executors.newSingleThreadExecutor { r ->
        Thread(r, "focusfence-capture").apply { isDaemon = true }
    }
    private val inFlight = AtomicBoolean(false)
    private val captureGeneration = AtomicLong()
    @Volatile private var alwaysSkip: Set<String> = emptySet()

    @Volatile private var nextDueAt = 0L
    @Volatile private var lastForeground: String? = null

    @Volatile private var classifier: Classifier = NullClassifier
    @Volatile private var classifierLoadedFor: String? = null

    val available: Boolean get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R

    /** Reload the classifier (model may have been added/removed). Call on settings change. */
    fun refresh(context: android.content.Context) {
        alwaysSkip = AppCatalog.alwaysSkip(context)
        captureGeneration.incrementAndGet()
        worker.execute {
            classifier.close()
            classifier = Classifiers.load(context)
            classifierLoadedFor = classifier.modelName
            if (MonitorSettings.screenshotsEnabled(context) && MonitorSettings.aiEnabled(context)) Verifier.check(context)
        }
    }

    private val main = android.os.Handler(android.os.Looper.getMainLooper())
    @Volatile private var foregroundWatched = false
    /** Unchanged captures in a row in this app (CapturePolicy.backoff); written on main and the capture worker. */
    @Volatile private var sameStreak = 0
    @Volatile private var service: AccessibilityService? = null

    /**
     * Captures run on a timer while a watched app is in front and the screen is
     * on — not only when the screen changes. A page sitting still sends no
     * accessibility events, so event-only triggering never captured a static
     * screen (seen on the owner's phone). The timer exists only in that state:
     * no watched app in front, or screen off, means nothing is scheduled.
     */
    private val tick = Runnable { if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) onTimer() }

    /** Screen back on: resume the timer if a watched app is still in front. */
    fun onScreenOn() {
        if (foregroundWatched && service != null) main.post { schedule() }
    }

    /**
     * The accessibility service reports which app is in front (window-state
     * events, keyboard and status bar already filtered out) and whether capture
     * watches it.
     */
    @RequiresApi(Build.VERSION_CODES.R)
    fun onForeground(service: AccessibilityService, pkg: String, watched: Boolean) {
        this.service = service
        val changed = pkg != lastForeground
        if (changed) captureGeneration.incrementAndGet()
        lastForeground = pkg
        foregroundWatched = watched && MonitorSettings.screenshotsEnabled(service)
        if (!foregroundWatched) {
            main.removeCallbacks(tick)
            return
        }
        if (changed) {
            frontSince = System.currentTimeMillis()
            sameStreak = 0
            // Arm from now, so entering an app doesn't instantly snapshot it.
            nextDueAt = CapturePolicy.nextDueAt(System.currentTimeMillis(), MonitorSettings.level(service), Math.random(), group = group(service, pkg), filterOff = filterOff(service))
        }
        schedule()
    }

    /**
     * Plan 20: the browser's last address, for its shot's tier ([app.focusfence.dns.SiteTier.browserSite]). Set from the
     * accessibility service's address reads and read again just before each browser shot.
     */
    @Volatile private var addrPkg: String? = null
    @Volatile private var addrHost: String? = null
    @Volatile private var addrAt = 0L
    /** When the app in front last changed: an address read before that names a page that was left. */
    @Volatile private var frontSince = 0L

    fun onAddress(pkg: String, host: String) {
        addrPkg = pkg; addrHost = host; addrAt = System.currentTimeMillis()
    }

    /** Which [app.focusfence.dns.WatchScope.Group] each app is in, for its tier. Browsers win, as in WatchScope. */
    private val groups = java.util.concurrent.ConcurrentHashMap<String, app.focusfence.dns.WatchScope.Group>()
    @Volatile private var browsers: Set<String>? = null

    private fun group(context: android.content.Context, pkg: String): app.focusfence.dns.WatchScope.Group = groups.getOrPut(pkg) {
        val b = browsers ?: runCatching { AppCatalog.browsers(context) }.getOrDefault(emptySet()).also { browsers = it }
        val category = runCatching { context.packageManager.getApplicationInfo(pkg, 0).category }.getOrDefault(-1)
        app.focusfence.dns.WatchScope.group(pkg, category, pkg in b)
    }

    /** The last named screen seen, with its app. Only recorded with a picture ([app.focusfence.dns.ShotContext]). */
    @Volatile private var front: Pair<String, String>? = null

    fun onWindow(pkg: String, className: CharSequence?) {
        captureGeneration.incrementAndGet()
        app.focusfence.dns.ShotContext.window(className?.toString())?.let { front = pkg to it }
    }

    private fun audio(context: android.content.Context): String? = runCatching {
        val am = context.getSystemService(android.media.AudioManager::class.java) ?: return null
        app.focusfence.dns.ShotContext.audio(am.mode, am.isMusicActive)
    }.getOrNull()

    /** The accessibility service is going away: stop the timer and let go of it, so a dead service isn't kept or used. */
    fun onServiceGone() {
        captureGeneration.incrementAndGet()
        main.removeCallbacks(tick)
        foregroundWatched = false
        service = null
    }

    /** A watched app's window changed (scrolling, new content): capture now if due. */
    @RequiresApi(Build.VERSION_CODES.R)
    fun onWatchedWindow(service: AccessibilityService, pkg: String) {
        if (pkg != lastForeground || !foregroundWatched) return
        if (!MonitorSettings.screenshotsEnabled(service)) return
        // A new window in the watched app is a new screen: drop any back-off and come back to the normal pace.
        if (sameStreak > 0) {
            sameStreak = 0
            nextDueAt = minOf(nextDueAt, System.currentTimeMillis() + MonitorSettings.level(service).min(filterOff(service)))
        }
        if (!CapturePolicy.shouldCapture(true, true, System.currentTimeMillis(), nextDueAt)) return
        capture(service, pkg, "event")
    }

    /**
     * Plan 17: adult words were just read on screen in [pkg]. Check the same screen with the image models now instead
     * of at the next random time, so a picture next to the words isn't scrolled away first. Only where screenshots
     * already run for that app, and not more than once per [TEXT_SHOT_GAP_MS].
     */
    @RequiresApi(Build.VERSION_CODES.R)
    fun onRiskyText(service: AccessibilityService, pkg: String) {
        if (pkg != lastForeground || !foregroundWatched) return
        if (!MonitorSettings.screenshotsEnabled(service)) return
        val now = System.currentTimeMillis()
        if (now - lastTextShotAt < TEXT_SHOT_GAP_MS) return
        lastTextShotAt = now
        Monitor.perf.count("shot_text")
        capture(service, pkg, "text")
    }
    private var lastTextShotAt = 0L

    private fun captureScope(svc: AccessibilityService, pkg: String): CapturePolicy.Window? {
        val generation = captureGeneration.get()
        if (service !== svc || !foregroundWatched || lastForeground != pkg || !MonitorSettings.screenshotsEnabled(svc)) return null
        if (!WatchScope.watches(pkg, MonitorSettings.watchMode(svc), MonitorSettings.watchedApps(svc),
                MonitorSettings.excludedApps(svc), alwaysSkip)) return null
        if (svc.getSystemService(android.os.PowerManager::class.java)?.isInteractive != true) return null
        val window = runCatching {
            val root = svc.rootInActiveWindow ?: return null
            CapturePolicy.window(pkg, root.packageName?.toString(), root.windowId, generation)
        }.getOrNull()
        return window?.takeIf { captureGeneration.get() == generation }
    }

    /** The recheck belongs to the window and capture settings that produced the held finding. */
    private fun recheck(pkg: String, scope: CapturePolicy.Window) {
        val svc = service ?: return
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return
        if (captureScope(svc, pkg) != scope) {
            Monitor.perf.count("shot_recheck_gone")
            return
        }
        Monitor.perf.count("shot_recheck")
        capture(svc, pkg, RECHECK_TRIGGER, scope)
    }
    private const val RECHECK_TRIGGER = "recheck"
    private const val TEXT_SHOT_GAP_MS = 15_000L

    @RequiresApi(Build.VERSION_CODES.R)
    private fun onTimer() {
        val svc = service ?: return
        val pkg = lastForeground ?: return
        if (!foregroundWatched || !MonitorSettings.screenshotsEnabled(svc)) return
        val pm = svc.getSystemService(android.os.PowerManager::class.java)
        if (pm != null && !pm.isInteractive) return // screen off: stop until the app is in front again
        if (Monitor.dreaming) return // screensaver: resumed when it stops
        // Not due yet: only a VPN protect re-check (below), no window lookup.
        if (System.currentTimeMillis() < nextDueAt) { schedule(); return }
        // Window events may not reach us for every app (chosen-apps mode filters
        // them), so confirm what's actually in front before a timed capture.
        val active = runCatching { svc.rootInActiveWindow?.packageName?.toString() }.getOrNull()
        if (active != null && active != pkg && active != "com.android.systemui") {
            foregroundWatched = false
            Monitor.perf.count("shot_timer_left_app")
            return
        }
        if (CapturePolicy.shouldCapture(true, true, System.currentTimeMillis(), nextDueAt)) {
            Monitor.perf.count("shot_timer")
            capture(svc, pkg, "timer")
        }
        schedule()
    }

    /**
     * Plan 17: while [pkg] is hot (adult words or a risky picture in the last [TextCapture.HOT_MS]), a screenshot
     * every [HOT_SHOT_MS] instead of the level's 1-2 minutes, so what comes next on that page is seen too.
     */
    private fun hotCap(pkg: String?, due: Long): Long =
        if (pkg != null && TextCapture.isHot(pkg)) minOf(due, System.currentTimeMillis() + HOT_SHOT_MS) else due
    private const val HOT_SHOT_MS = 10_000L
    private const val VPN_RECHECK_MS = 10_000L

    private fun schedule() {
        nextDueAt = hotCap(lastForeground, nextDueAt)
        val now = System.currentTimeMillis()
        val level = service?.let { MonitorSettings.level(it) }
        // VPN protect: the moment the filter is found off, the faster range applies to the shot already waiting.
        if (level != null && level.fasterWhenOff && service?.let { filterOff(it) } == true) {
            nextDueAt = minOf(nextDueAt, now + level.offMaxMs)
        }
        main.removeCallbacks(tick)
        var delay = (nextDueAt - now).coerceAtLeast(1_000L)
        // ...and to notice it going off, look again every 10 s at most (a timer post, no capture).
        if (level != null && level.fasterWhenOff) delay = minOf(delay, VPN_RECHECK_MS)
        main.postDelayed(tick, delay)
    }

    @RequiresApi(Build.VERSION_CODES.R)
    private fun capture(service: AccessibilityService, pkg: String, trigger: String, expected: CapturePolicy.Window? = null) {
        val scope = captureScope(service, pkg)
        if (scope == null || (expected != null && expected != scope)) {
            Monitor.perf.count("shot_scope_skipped")
            // With another window over a watched app (System UI is let through onTimer), a timed capture is refused
            // here; retrying every second wasted battery for as long as it stayed there.
            if (trigger == "timer") nextDueAt = CapturePolicy.retryTimerAt(System.currentTimeMillis())
            return
        }
        if (!inFlight.compareAndSet(false, true)) {
            Monitor.perf.count("shot_busy")
            if (trigger == "timer") nextDueAt = CapturePolicy.retryTimerAt(System.currentTimeMillis())
            return
        }
        nextDueAt = hotCap(pkg, CapturePolicy.nextDueAt(System.currentTimeMillis(), MonitorSettings.level(service), Math.random(), sameStreak, group(service, pkg), filterOff(service)))
        Monitor.perf.count("shot_req")
        val boxes = runCatching { pictureBoxes(service) }.getOrDefault(emptyList())
        // Plan 20: a browser's site decides its tier; read the address bar now, it may be gone by the next poll.
        if (group(service, pkg) == app.focusfence.dns.WatchScope.Group.BROWSERS) {
            (service as? app.focusfence.accessibility.UrlFilterService)?.addressHostNow(pkg)?.let { onAddress(pkg, it) }
        }
        if (captureScope(service, pkg) != scope) {
            Monitor.perf.count("shot_scope_skipped")
            inFlight.set(false)
            return
        }
        requestScreenshot(service, pkg, trigger, boxes, scope)
    }

    /**
     * Plan 17 piece 5: where the pictures and videos are on screen, from the accessibility tree, so each can be checked
     * on its own ([app.focusfence.dns.ImageRegions]). A bounded walk, like text capture's; on the main thread, before
     * the screenshot, so the bounds match what it shows.
     */
    private fun pictureBoxes(service: AccessibilityService): List<app.focusfence.dns.ImageRegions.Box> {
        val root = service.rootInActiveWindow ?: return emptyList()
        val out = ArrayList<app.focusfence.dns.ImageRegions.Box>()
        val r = android.graphics.Rect()
        var visited = 0
        // Words inside the part of the screen BlankShot looks at: they say a flat picture hides something.
        val height = service.resources.displayMetrics.heightPixels
        var words = 0
        fun walk(n: android.view.accessibility.AccessibilityNodeInfo?) {
            if (n == null || visited >= MAX_PICTURE_NODES || out.size >= 30) return
            visited++
            if (n.isVisibleToUser && app.focusfence.dns.ImageRegions.isPictureClass(n.className)) {
                n.getBoundsInScreen(r)
                out += app.focusfence.dns.ImageRegions.Box(r.left, r.top, r.right, r.bottom)
            }
            if (n.isVisibleToUser && (!n.text.isNullOrBlank() || !n.contentDescription.isNullOrBlank())) {
                n.getBoundsInScreen(r)
                if (r.centerY() > height * app.focusfence.dns.BlankShot.TOP && r.centerY() < height * app.focusfence.dns.BlankShot.BOTTOM) words++
            }
            for (i in 0 until n.childCount) walk(n.getChild(i))
        }
        walk(root)
        wordsInView = words
        Monitor.perf.count("region_nodes", visited.toLong())
        return out
    }
    private const val MAX_PICTURE_NODES = 400
    // Set just before each screenshot; capture is serialized (inFlight).
    @Volatile private var wordsInView = 0
    private val blankStreak = app.focusfence.dns.BlankShot.Streak()
    private val lastBlind = HashMap<String, Long>()

    private fun looksFlat(bitmap: Bitmap): Boolean {
        val w = bitmap.width
        val row = IntArray(w)
        val luma = ArrayList<Int>()
        var y = (bitmap.height * app.focusfence.dns.BlankShot.TOP).toInt()
        while (y < (bitmap.height * app.focusfence.dns.BlankShot.BOTTOM).toInt()) {
            bitmap.getPixels(row, 0, w, 0, y, w, 1)
            for (x in 0 until w step BLANK_STEP) luma += app.focusfence.dns.ImageHash.luma(row[x])
            y += BLANK_STEP
        }
        return app.focusfence.dns.BlankShot.flat(luma.toIntArray())
    }
    private const val BLANK_STEP = 6

    /** True when the picture is blank because [pkg] blocks screenshots: not scored, and not counted as a check. */
    private fun blank(context: android.content.Context, pkg: String, bitmap: Bitmap): Boolean {
        val blank = wordsInView >= app.focusfence.dns.BlankShot.MIN_TEXT && runCatching { looksFlat(bitmap) }.getOrDefault(false)
        val confirmed = blankStreak.confirmed(pkg, blank)
        if (!blank) return false
        Monitor.perf.count("shot_blank")
        val now = System.currentTimeMillis()
        if (!confirmed) {
            // Look again soon rather than in a minute or two.
            nextDueAt = CapturePolicy.retryTimerAt(now)
            main.post { if (foregroundWatched && lastForeground == pkg) schedule() }
            return true
        }
        app.focusfence.data.CaptureStats.recordBlind(context, now, pkg)
        // In a browser this is a private tab: partners hear at once, and its words are read often, being all that's left.
        // Elsewhere (a banking app) it's a line in the report.
        val browser = app.focusfence.dns.BypassApps.isOne(pkg) || group(context, pkg) == app.focusfence.dns.WatchScope.Group.BROWSERS
        if (browser) TextCapture.markHot(pkg, now)
        if (now - (lastBlind[pkg] ?: 0L) >= UNCHECKED_EVERY_MS) {
            lastBlind[pkg] = now
            val label = app.focusfence.UiUtil.appLabel(context, pkg)
            if (browser) app.focusfence.data.StrictStore.noteComponent(context, "monitor", "blind_browser", label)
            else EventLog.activity(LogEvents.service(now, "monitor", "blind", label))
        }
        return true
    }

    @Suppress("DEPRECATION")
    private fun onPicture(context: android.content.Context, boxes: List<app.focusfence.dns.ImageRegions.Box>, shot: Bitmap): List<app.focusfence.dns.ImageRegions.Box> {
        val screen = android.graphics.Point()
        context.getSystemService(android.hardware.display.DisplayManager::class.java)
            ?.getDisplay(Display.DEFAULT_DISPLAY)?.getRealSize(screen)
        if (screen.x > 0 && (screen.x != shot.width || screen.y != shot.height)) Monitor.perf.count("region_scaled")
        return app.focusfence.dns.ImageRegions.fit(boxes, screen.x, screen.y, shot.width, shot.height)
    }

    /** Which raw hits become partner flags; text capture feeds it adult-word sightings. */
    internal val flagPolicy = app.focusfence.dns.FlagPolicy()
    private val lastSuggestive = HashMap<String, Long>()
    private const val OUTSIDE_SHARE = 0.02
    private const val SUGGESTIVE_EVERY_MS = 10 * 60_000L

    // Last scored screen, for skipping unchanged ones. Capture is serialized
    // (inFlight), so plain fields are safe here.
    private var lastHash: Long? = null
    private var lastHashPkg: String? = null
    private var lastHashAt = 0L
    private var lastLabel: String? = null
    private var lastScore: Double? = null
    /** The capture a held finding was seen on, to tell whether the second look saw the same picture. */
    private var heldHash: Long? = null
    /** One continuing scene is told once; and when each app last got a "not sure" report line. */
    private val incidents = app.focusfence.dns.Incident()
    private val lastUncertain = HashMap<String, Long>()
    private var lastUnchecked = 0L
    private var lastUnverified = 0L
    private const val UNCHECKED_EVERY_MS = 60 * 60_000L

    private fun fingerprint(bitmap: Bitmap): Long {
        val small = Bitmap.createScaledBitmap(bitmap, app.focusfence.dns.ImageHash.W, app.focusfence.dns.ImageHash.H, true)
        val px = IntArray(app.focusfence.dns.ImageHash.W * app.focusfence.dns.ImageHash.H)
        small.getPixels(px, 0, app.focusfence.dns.ImageHash.W, 0, 0, app.focusfence.dns.ImageHash.W, app.focusfence.dns.ImageHash.H)
        if (small !== bitmap) small.recycle()
        return app.focusfence.dns.ImageHash.dHash(IntArray(px.size) { app.focusfence.dns.ImageHash.luma(px[it]) })
    }

    @RequiresApi(Build.VERSION_CODES.R)
    private fun requestScreenshot(service: AccessibilityService, pkg: String, trigger: String, boxes: List<app.focusfence.dns.ImageRegions.Box>, scope: CapturePolicy.Window) {
        try {
            service.takeScreenshot(Display.DEFAULT_DISPLAY, worker, object : AccessibilityService.TakeScreenshotCallback {
                override fun onSuccess(result: AccessibilityService.ScreenshotResult) {
                    try {
                        if (captureScope(service, pkg) == scope) {
                            process(service, pkg, result, trigger, boxes, scope)
                        } else {
                            result.hardwareBuffer.close()
                            Monitor.perf.count("shot_scope_discarded")
                        }
                    } finally {
                        inFlight.set(false)
                    }
                }

                override fun onFailure(errorCode: Int) {
                    // Codes: 1 internal, 2 no accessibility access (missing
                    // canTakeScreenshot), 3 interval too short, 4 invalid display,
                    // 5 invalid window, 6 secure window (app blocks screenshots).
                    Monitor.perf.count("shot_fail")
                    // Per-code counts: "secure window" (6) by app tells which apps block capture.
                    Monitor.perf.count("shot_fail_c$errorCode")
                    EventLog.diag(LogEvents.error(System.currentTimeMillis(), "capture", "shot_fail", "code=$errorCode pkg=$pkg"))
                    app.focusfence.data.CaptureStats.recordFailure(service)
                    inFlight.set(false)
                }
            })
        } catch (e: RuntimeException) {
            // A refusal can arrive as an exception instead of onFailure; it must
            // still show up as a failure, never as silence.
            Log.w(TAG, "takeScreenshot", e)
            Monitor.perf.count("shot_fail")
            EventLog.diag(LogEvents.error(System.currentTimeMillis(), "capture", "shot_exception", "${e.javaClass.simpleName}: ${e.message}"))
            app.focusfence.data.CaptureStats.recordFailure(service)
            inFlight.set(false)
        }
    }

    /** Runs on the capture worker. */
    @RequiresApi(Build.VERSION_CODES.R)
    private fun process(context: AccessibilityService, pkg: String, result: AccessibilityService.ScreenshotResult, trigger: String, boxes: List<app.focusfence.dns.ImageRegions.Box>, scope: CapturePolicy.Window) {
        // CPU attribution: this whole pipeline (copy, scale, AI, encrypt) runs on
        // the capture worker thread, so thread CPU time is exactly its cost.
        val cpu0 = android.os.Debug.threadCpuTimeNanos()
        try {
            processInner(context, pkg, result, trigger, boxes, scope)
        } finally {
            Monitor.perf.count("shot_cpu_us", (android.os.Debug.threadCpuTimeNanos() - cpu0) / 1000)
        }
    }

    @RequiresApi(Build.VERSION_CODES.R)
    private fun processInner(context: AccessibilityService, pkg: String, result: AccessibilityService.ScreenshotResult, trigger: String, boxes: List<app.focusfence.dns.ImageRegions.Box>, scope: CapturePolicy.Window) {
        val bitmap = hardwareToSoftware(result) ?: run {
            Monitor.perf.count("shot_decode_fail")
            return
        }
        if (blank(context, pkg, bitmap)) {
            bitmap.recycle()
            return
        }
        Monitor.perf.count("shot")

        // Same screen as last time (same app, recent)? Skip the model and reuse
        // its verdict: a 9x8 fingerprint is ~1000x cheaper than an inference.
        val hash = runCatching { fingerprint(bitmap) }.getOrNull()
        val now = System.currentTimeMillis()
        // A second look always runs the models: a picture still on screen is exactly what it is checking for. So does any
        // capture while a finding is held, in case the recheck capture itself was lost.
        if (trigger != RECHECK_TRIGGER && !flagPolicy.holding(pkg, now) && hash != null && app.focusfence.dns.ImageHash.unchanged(lastHash, lastHashPkg, lastHashAt, hash, pkg, now)) {
            Monitor.perf.count("shot_same")
            // Same screen again: wait longer before the next one (up to 4x), until something changes.
            sameStreak++
            nextDueAt = CapturePolicy.nextDueAt(now, MonitorSettings.level(context), Math.random(), sameStreak, group(context, pkg), filterOff(context))
            EventLog.activity(
                LogEvents.shot(now, pkg, lastScore, lastLabel, kept = false, shotId = null, model = classifier.modelName, trigger = trigger, same = true)
            )
            app.focusfence.data.CaptureStats.recordShot(context, now, pkg, lastLabel, lastScore, flagged = false)
            bitmap.recycle()
            return
        }

        ensureClassifier(context)
        // Battery: the AI is the expensive part of capture, so its volume and time are logged.
        val clfStart = android.os.SystemClock.elapsedRealtime()
        val clfCpu0 = android.os.Debug.threadCpuTimeNanos()
        val scores = classifier.classify(bitmap)
        val clfMs = android.os.SystemClock.elapsedRealtime() - clfStart
        val wholeVerdict = scores?.let { Classification.riskVerdict(it, MonitorSettings.threshold(context)) }
        // Plan 17 piece 5: each picture on screen (or three squares) on its own, so a small one is seen at full detail.
        // Plan 17: right after alert-level words in this app, pictures face lower bars (FlagPolicy.inContext).
        val inContext = flagPolicy.inContext(pkg, now)
        val bodyFrom = if (inContext) app.focusfence.dns.FlagPolicy.CONTEXT_CHECK_FROM else app.focusfence.dns.BodyCheck.CHECK_FROM
        val regions = if (scores != null) checkRegions(context, bitmap, onPicture(context, boxes, bitmap), wholeVerdict?.score ?: 0.0, bodyFrom) else null
        val partVerdict = regions?.best?.takeIf { it.score > (wholeVerdict?.score ?: 0.0) }
        val verdict = partVerdict ?: wholeVerdict
        sameStreak = 0
        if (scores != null && hash != null) {
            lastHash = hash
            lastHashPkg = pkg
            lastHashAt = now
            lastLabel = verdict?.label
            lastScore = verdict?.score
        }
        if (scores != null) {
            Monitor.perf.count("clf")
            Monitor.perf.count("clf_ms", clfMs)
            Monitor.perf.count("clf_cpu_us", (android.os.Debug.threadCpuTimeNanos() - clfCpu0) / 1000)
            // Detection tuning: which label wins, and how risky scores are spread.
            scores.maxByOrNull { it.value }?.let { Monitor.perf.count("clf_top_${it.key}") }
            verdict?.let { Monitor.perf.count("clf_risk_b${app.focusfence.dns.Signals.bucket(it.score)}") }
        }
        // D-038: a risky screenshot gets a second look from NudeNet, which finds exposed body parts instead of judging
        // the whole picture (faces and skin fooled the first model). A partner flag, and so an automatic send, needs it
        // to find one. Only if it can't run do the old FlagPolicy rules decide. The owner's review copy is not affected.
        val needBody = scores != null && (wholeVerdict?.flagged == true || (wholeVerdict?.score ?: 0.0) >= bodyFrom)
        val wholeBody = if (needBody) {
            val b0 = android.os.SystemClock.elapsedRealtime()
            NudeDetector.detect(context, bitmap).also {
                Monitor.perf.count("body_runs")
                Monitor.perf.count("body_ms", android.os.SystemClock.elapsedRealtime() - b0)
            }
        } else null
        // A risky screen the shrunken whole-screen look found no nudity on is looked at again as three squares.
        val squares = app.focusfence.dns.ImageRegions.bodySquares(bitmap.width, bitmap.height, wholeBody != null,
            app.focusfence.dns.ImageRegions.mergeBody(wholeBody, regions?.body)?.let(app.focusfence.dns.BodyCheck::classify)?.kind)
        var squareBody: Map<String, Double>? = null
        val squareBodies = ArrayList<Pair<Int, Map<String, Double>?>>()
        for ((i, sq) in squares.withIndex()) {
            val crop = runCatching { Bitmap.createBitmap(bitmap, sq.left, sq.top, sq.width, sq.height) }.getOrNull() ?: continue
            try {
                val b0 = android.os.SystemClock.elapsedRealtime()
                val found = NudeDetector.detect(context, crop)
                squareBodies += i to found
                squareBody = app.focusfence.dns.ImageRegions.mergeBody(squareBody, found)
                Monitor.perf.count("body_square_runs")
                Monitor.perf.count("body_ms", android.os.SystemClock.elapsedRealtime() - b0)
            } finally {
                if (crop !== bitmap) crop.recycle()
            }
        }
        val partBody = app.focusfence.dns.ImageRegions.mergeBody(regions?.body, squareBody)
        val body = app.focusfence.dns.ImageRegions.mergeBody(wholeBody, partBody)
        if (captureScope(context, pkg) != scope) {
            bitmap.recycle()
            Monitor.perf.count("shot_scope_discarded")
            return
        }
        val bodyResult = body?.let(app.focusfence.dns.BodyCheck::classify)
        val srcBody = app.focusfence.dns.ImageRegions.sourceOf(bodyResult?.part,
            listOf("whole" to wholeBody) + regions?.bodies.orEmpty().map { (i, b) -> "r$i" to b } +
                squareBodies.map { (i, b) -> "s$i" to b })
        // The score paired with the input the finding came from (not the highest anywhere), judged for context.
        val pairedScore = app.focusfence.dns.ImageRegions.pairedRisk(srcBody, wholeVerdict?.score, regions?.scores.orEmpty(), verdict?.score)
        val judged = pairedScore?.let { app.focusfence.dns.BodyCheck.judged(it, body) }
        val wasHeld = flagPolicy.holding(pkg, now)
        val appGroup = group(context, pkg)
        val site = if (appGroup == app.focusfence.dns.WatchScope.Group.BROWSERS)
            app.focusfence.dns.SiteTier.browserSite(pkg, addrPkg, addrHost, addrAt, frontSince, now) else null
        val tier = app.focusfence.dns.SiteTier.of(pkg, appGroup, site)
        // Recorded so exports show what each tier dropped (plan 20); in context the usual lower bars still apply.
        val tierDrop = !inContext && app.focusfence.dns.SiteTier.discounts(tier, bodyResult)
        if (tierDrop) Monitor.perf.count("flag_tier_drop_${tier.key}")
        val bodySummary = body?.let(app.focusfence.dns.BodyCheck::summary)
        val srcBox = srcBody?.let { name ->
            val i = name.drop(1).toIntOrNull() ?: return@let null
            if (name.startsWith("s")) squares.getOrNull(i) else regions?.picked?.getOrNull(i)
        }
        val hasBody = bodyResult != null && bodyResult.kind != app.focusfence.dns.BodyCheck.Kind.NONE
        // Verify the input that supplied the body finding. Whole-screen scores on crop findings are diagnostic only.
        var ver: Double? = null
        var wholeVer: Double? = null
        var verMs: Long? = null
        var outside: Boolean? = null
        if (hasBody) {
            val v0 = android.os.SystemClock.elapsedRealtime()
            wholeVer = Verifier.score(context, bitmap)
            val cropVer = srcBox?.let { box ->
                val crop = runCatching { Bitmap.createBitmap(bitmap, box.left, box.top, box.width, box.height) }.getOrNull()
                crop?.let {
                    try { Verifier.score(context, it) } finally { if (it !== bitmap) it.recycle() }
                }
            }
            ver = VerifierInput.decidingScore(srcBody, wholeVer, cropVer)
            verMs = android.os.SystemClock.elapsedRealtime() - v0
        } else if ((context.applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE) != 0 && Math.random() < OUTSIDE_SHARE) {
            val v0 = android.os.SystemClock.elapsedRealtime()
            wholeVer = Verifier.score(context, bitmap)
            if (wholeVer != null) {
                verMs = android.os.SystemClock.elapsedRealtime() - v0
                outside = true
            }
        }
        if (captureScope(context, pkg) != scope) {
            bitmap.recycle()
            Monitor.perf.count("shot_scope_discarded")
            return
        }
        // Did the second look see the same picture? A video scene lasting a few seconds is not a second sighting.
        val sameFrame = if (wasHeld && hash != null) heldHash?.let { app.focusfence.dns.ImageHash.distance(it, hash) <= 5 } else null
        val why = flagPolicy.decide(pkg, bodyResult, verdict?.score, judged, verdict?.flagged == true, now, tier)
        heldHash = if (why == app.focusfence.dns.FlagPolicy.RECHECK) hash else null
        // Covered intimate parts: always a line in the partner report; a flag too when FlagPolicy.decide says so.
        // One line per app per SUGGESTIVE_EVERY_MS: scrolling one page changes every capture and would fill the report.
        if (bodyResult?.kind == app.focusfence.dns.BodyCheck.Kind.SUGGESTIVE) {
            Monitor.perf.count("body_suggestive")
            if (now - (lastSuggestive[pkg] ?: 0L) >= SUGGESTIVE_EVERY_MS) {
                lastSuggestive[pkg] = now
                EventLog.activity(LogEvents.service(now, "monitor", "suggestive", app.focusfence.UiUtil.appLabel(context, pkg)))
            }
        }
        if (body != null && app.focusfence.dns.BodyCheck.female(body)) Monitor.perf.count("body_female")
        // A weak match only seen twice goes to quiet review: a report line and a review card, no alert or picture.
        val verifierUnavailable = hasBody && (why == "body" || why == "context") && ver == null
        if (verifierUnavailable) {
            Monitor.perf.count("flag_verifier_unavailable")
            // Pictures it can't double-check don't alert: never a silent gap, so the report says so (hourly at most).
            if (now - lastUnverified >= UNCHECKED_EVERY_MS) {
                lastUnverified = now
                EventLog.activity(LogEvents.service(now, "monitor", "verifier_unavailable", app.focusfence.UiUtil.appLabel(context, pkg)))
            }
        }
        val level = incidents.level(pkg, why, hash, now, bodyResult?.kind, ver)
        if (level == app.focusfence.dns.Incident.Level.QUIET && why != "repeat") Monitor.perf.count("flag_quiet_$why")
        val uncertain = level == app.focusfence.dns.Incident.Level.QUIET
        val continued = level == app.focusfence.dns.Incident.Level.SAME_SCENE
        val flagged = continued || level == app.focusfence.dns.Incident.Level.ALERT
        // The body check couldn't run on a risky screen: say so in the report, so it never passes for a clean one.
        if (needBody && wholeBody == null) {
            Monitor.perf.count("body_unavailable")
            if (now - lastUnchecked >= UNCHECKED_EVERY_MS) {
                lastUnchecked = now
                EventLog.activity(LogEvents.service(now, "monitor", "body_unavailable", app.focusfence.UiUtil.appLabel(context, pkg)))
            }
        }
        if (uncertain && now - (lastUncertain[pkg] ?: 0L) >= SUGGESTIVE_EVERY_MS) {
            lastUncertain[pkg] = now
            EventLog.activity(LogEvents.service(now, "monitor", "uncertain", app.focusfence.UiUtil.appLabel(context, pkg)))
        }
        if (uncertain) Monitor.perf.count("flag_uncertain")
        if (continued) Monitor.perf.count("flag_same_scene")
        if (level == app.focusfence.dns.Incident.Level.ALERT) Monitor.perf.count("flag_incident")
        // A weak finding gets a second look at the same app shortly; FlagPolicy settles it then.
        if (why == app.focusfence.dns.FlagPolicy.RECHECK) {
            main.postDelayed({ recheck(pkg, scope) }, app.focusfence.dns.FlagPolicy.RECHECK_MS)
        }
        // Plan 17: a risky picture makes text capture read this app deeper and more often for a while.
        if (flagged || (verdict?.score ?: 0.0) >= app.focusfence.dns.BodyCheck.CHECK_FROM ||
            bodyResult?.kind == app.focusfence.dns.BodyCheck.Kind.SUGGESTIVE) {
            TextCapture.markHot(pkg, now)
            Monitor.perf.count("shot_hot")
            main.post { if (foregroundWatched && lastForeground == pkg) schedule() }
        }
        when {
            why != null -> Monitor.perf.count("flag_$why")
            verdict?.flagged == true -> Monitor.perf.count("flag_held")
        }
        // D-037: a partner-level flag goes to partners on its own, blurred, after the owner's note window.
        var queued = false
        var shareId = if (continued) incidents.shareId(pkg) else null
        if (flagged && !continued && verdict != null && app.focusfence.sync.SyncStore.deviceId(context) != null) {
            try {
                val thumb = app.focusfence.sync.ShareQueue.thumbnail(bitmap)
                val appName = app.focusfence.UiUtil.appLabel(context, pkg)
                val told = app.focusfence.dns.FlagPolicy.partnerLabel(bodyResult, verdict.label, verdict.score, why)
                val id = app.focusfence.sync.ShareQueue.enqueue(context, thumb, now, appName, told.text, told.percent, "", auto = true)
                queued = true
                incidents.told(pkg, hash, now, id)
                shareId = id
                AutoShareNotice.post(context, id, thumb, appName, told.text, told.percent, AutoShareNotice.sendAt(id.substringBefore('-').toLong()))
                Monitor.perf.count("shot_auto_queued")
            } catch (e: Exception) {
                Log.w(TAG, "auto share", e)
                Monitor.perf.count("shot_auto_fail")
            }
        }
        // Owner-review copy, local only: what was flagged, and what the body check matched.
        if (verdict != null && app.focusfence.dns.ReviewPolicy.shouldKeep(
                MonitorSettings.reviewEnabled(context), verdict.score, MonitorSettings.reviewPercent(context), flagged || uncertain, bodyResult?.kind)
        ) {
            try {
                app.focusfence.data.ReviewStore.save(context, bitmap, now, pkg, verdict.label, verdict.score,
                    // The label scores shown under a headline are those of the same input: the screen, or the part of it.
                    app.focusfence.dns.ReviewPolicy.cardScores(scores!!, if (partVerdict != null) regions?.bestScores else null, body, queued, flagged, shareId,
                        why?.takeIf { it != app.focusfence.dns.FlagPolicy.RECHECK }, continued,
                        second = when {
                            !uncertain || app.focusfence.dns.Incident.uncertain(why, bodyResult?.kind) -> null
                            ver == null -> app.focusfence.dns.ReviewPolicy.Second.UNAVAILABLE
                            else -> app.focusfence.dns.ReviewPolicy.Second.DISAGREED
                        }))
                Monitor.perf.count("shot_review_kept")
            } catch (e: Exception) {
                Log.w(TAG, "save review shot", e)
                Monitor.perf.count("shot_review_fail")
            }
        }
        val frameW = bitmap.width
        val frameH = bitmap.height
        bitmap.recycle()

        EventLog.activity(
            LogEvents.shot(
                System.currentTimeMillis(), pkg, verdict?.score, verdict?.label,
                // "kept" and "id" described the encrypted copies saved up to 3.1.8; the locked log format keeps the field.
                kept = false, shotId = null, model = classifier.modelName,
                scores = scores?.let(app.focusfence.dns.Signals::scoresCompact),
                flagged = flagged,
                ms = if (scores != null) clfMs else null,
                trigger = trigger,
                body = bodySummary,
                regions = regions?.summary,
                win = front?.takeIf { it.first == pkg }?.second,
                audio = audio(context),
                why = why,
                context = inContext,
                parts = app.focusfence.dns.ShotContext.parts(body),
                foundIn = app.focusfence.dns.ShotContext.foundIn(bodyResult?.part, wholeBody, partBody),
                capT = now,
                held = wasHeld.takeIf { it },
                partsScreen = app.focusfence.dns.ShotContext.parts(wholeBody),
                partsPics = app.focusfence.dns.ShotContext.parts(regions?.body),
                partsSquares = app.focusfence.dns.ShotContext.parts(squareBody),
                // The site only when the owner records browser addresses (LogSettings): it is one.
                site = site?.takeIf { app.focusfence.data.LogSettings.logUrls(context) },
                tier = tier.key,
                tierDrop = tierDrop.takeIf { it },
                sameFrame = sameFrame,
                srcRisk = verdict?.let { if (partVerdict != null) regions?.bestAt?.let { i -> "r$i" } else "whole" },
                srcBody = srcBody,
                sameScene = continued.takeIf { it },
                ver = if (outside == true) wholeVer else ver,
                verWhole = wholeVer?.takeIf { hasBody && srcBody != "whole" },
                verUnavailable = verifierUnavailable.takeIf { it },
                verMs = verMs,
                srcBox = srcBox?.let { "${it.left},${it.top},${it.width},${it.height}/${frameW}x$frameH" },
                verOutside = outside,
            )
        )
        if (flagged) Monitor.perf.count("shot_flagged")
        app.focusfence.data.CaptureStats.recordShot(context, System.currentTimeMillis(), pkg, verdict?.label, verdict?.score, flagged)
    }

    private class RegionResult(
        val best: Classification.Verdict?, val bestScores: Map<String, Double>?, val body: Map<String, Double>?, val summary: String,
        val bestAt: Int, val bodies: List<Pair<Int, Map<String, Double>?>>, val picked: List<app.focusfence.dns.ImageRegions.Box>,
        val scores: List<Double?>,
    )

    /**
     * Runs the first model on each region from [app.focusfence.dns.ImageRegions.pick], and NudeNet on any that is
     * risky on its own (the same gate as the whole screen). Cost: one MobileNet run per region (~85 ms on a Pixel 9),
     * at most [app.focusfence.dns.ImageRegions.MAX]; counters `region_*`.
     */
    private fun checkRegions(context: android.content.Context, bitmap: Bitmap, boxes: List<app.focusfence.dns.ImageRegions.Box>, whole: Double, bodyFrom: Double): RegionResult? {
        val picked = app.focusfence.dns.ImageRegions.pick(bitmap.width, bitmap.height, boxes, whole)
        if (picked.isEmpty()) return null
        val threshold = MonitorSettings.threshold(context)
        val t0 = android.os.SystemClock.elapsedRealtime()
        var best: Classification.Verdict? = null
        var bestAt = -1
        var bestScores: Map<String, Double>? = null
        var body: Map<String, Double>? = null
        var bodyRuns = 0
        val bodies = ArrayList<Pair<Int, Map<String, Double>?>>()
        val scores = MutableList<Double?>(picked.size) { null }
        picked.forEachIndexed { i, b ->
            val crop = runCatching { Bitmap.createBitmap(bitmap, b.left, b.top, b.width, b.height) }.getOrNull() ?: return@forEachIndexed
            try {
                val s = classifier.classify(crop) ?: return@forEachIndexed
                val v = Classification.riskVerdict(s, threshold) ?: return@forEachIndexed
                Monitor.perf.count("region_runs")
                scores[i] = v.score
                if (best == null || v.score > best!!.score) { best = v; bestAt = i; bestScores = s }
                if (v.flagged || v.score >= bodyFrom) {
                    bodyRuns++
                    Monitor.perf.count("region_body_runs")
                    val found = NudeDetector.detect(context, crop)
                    bodies += i to found
                    body = app.focusfence.dns.ImageRegions.mergeBody(body, found)
                }
            } finally {
                if (crop !== bitmap) crop.recycle()
            }
        }
        Monitor.perf.count("region_ms", android.os.SystemClock.elapsedRealtime() - t0)
        val src = if (boxes.isNotEmpty() && picked != app.focusfence.dns.ImageRegions.tiles(bitmap.width, bitmap.height)) "pictures" else "tiles"
        Monitor.perf.count("region_src_$src")
        val b = best
        val summary = "n=${picked.size},src=$src" +
            (b?.let { ",best=${it.label}:${"%.3f".format(java.util.Locale.ROOT, it.score)}@$bestAt" } ?: "") +
            (if (bodyRuns > 0) ",body=$bodyRuns" else "")
        return RegionResult(b, bestScores, body, summary, bestAt, bodies, picked, scores)
    }

    private fun ensureClassifier(context: android.content.Context) {
        if (classifierLoadedFor == null && classifier is NullClassifier) {
            classifier = Classifiers.load(context)
            classifierLoadedFor = classifier.modelName ?: "none"
        }
    }

    @RequiresApi(Build.VERSION_CODES.R)
    private fun hardwareToSoftware(result: AccessibilityService.ScreenshotResult): Bitmap? {
        var hardware: Bitmap? = null
        return try {
            val buffer: HardwareBuffer = result.hardwareBuffer
            hardware = Bitmap.wrapHardwareBuffer(buffer, result.colorSpace)
            buffer.close()
            // TFLite needs a software bitmap; copy and drop the hardware one.
            hardware?.copy(Bitmap.Config.ARGB_8888, false)
        } catch (e: Exception) {
            Log.w(TAG, "wrap screenshot", e)
            null
        } finally {
            hardware?.recycle()
        }
    }

    /** The website filter isn't running (only [CapturePolicy.Level.VPN_PROTECT] goes faster then). */
    private fun filterOff(c: android.content.Context): Boolean = !app.focusfence.vpn.DnsVpnService.isRunning || app.focusfence.data.PauseStore.running(c)

}
