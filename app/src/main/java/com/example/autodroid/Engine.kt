package com.example.autodroid

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Rect
import android.os.Bundle
import android.os.SystemClock
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.Button
import android.widget.LinearLayout
import android.widget.Toast
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.*
import kotlin.coroutines.resume
import kotlin.math.hypot

object Nodes {
    fun findFirst(n: AccessibilityNodeInfo?, pred: (AccessibilityNodeInfo) -> Boolean): AccessibilityNodeInfo? {
        if (n == null) return null
        if (pred(n)) return n
        for (i in 0 until n.childCount) {
            findFirst(n.getChild(i), pred)?.let { return it }
        }
        return null
    }

    fun label(n: AccessibilityNodeInfo, depth: Int = 0): String {
        val t = (n.text ?: n.contentDescription)?.toString().orEmpty()
        if (t.isNotBlank() || depth >= 3) return t
        for (i in 0 until n.childCount) {
            val c = n.getChild(i) ?: continue
            val r = label(c, depth + 1)
            if (r.isNotBlank()) return r
        }
        return ""
    }

    fun clickNode(n: AccessibilityNodeInfo): Boolean {
        var cur: AccessibilityNodeInfo? = n
        while (cur != null) {
            if (cur.isClickable && cur.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return true
            cur = cur.parent
        }
        return false
    }
}

class AutomationService : AccessibilityService() {

    companion object {
        @Volatile var instance: AutomationService? = null
        val connected = mutableStateOf(false)
        private const val CAPTURE_FLAGS =
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
    }

    private var bar: View? = null
    private var capture: CaptureView? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val wm: WindowManager get() = getSystemService(Context.WINDOW_SERVICE) as WindowManager

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        connected.value = true
    }

    override fun onUnbind(intent: Intent?): Boolean {
        instance = null
        connected.value = false
        Runner.stop()
        hideOverlay()
        return super.onUnbind(intent)
    }

    override fun onInterrupt() {}

    override fun onAccessibilityEvent(event: AccessibilityEvent) {
        if (event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            val pkg = event.packageName?.toString()
            if (pkg != null && pkg != packageName && pkg != "com.android.systemui" && !pkg.contains("inputmethod")) {
                if (pkg != Foreground.pkg) {
                    Foreground.pkg = pkg
                    if (!Recorder.recording) Triggers.appChanged(applicationContext, pkg)
                }
            }
        }
        Recorder.onEvent(this, event)
    }

    // ------------------------------------------------ recording UI

    fun beginRecordingUi(exact: Boolean) {
        if (exact) showCapture()
        showOverlay(true)
        performGlobalAction(GLOBAL_ACTION_HOME)
    }

    private fun finishRecording() {
        val n = Recorder.stop(applicationContext)
        hideOverlay()
        Toast.makeText(this, "Recording saved ($n actions)", Toast.LENGTH_SHORT).show()
        startActivity(
            Intent(this, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)
        )
    }

    fun showOverlay(recording: Boolean) {
        removeBar()
        val d = resources.displayMetrics.density
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setBackgroundColor(0xE6202020.toInt())
            setPadding((6 * d).toInt(), (4 * d).toInt(), (6 * d).toInt(), (4 * d).toInt())
        }
        fun add(label: String, onClick: () -> Unit) {
            row.addView(Button(this@AutomationService).apply {
                text = label
                isAllCaps = false
                textSize = 12f
                minWidth = 0
                minimumWidth = 0
                setOnClickListener { onClick() }
            })
        }
        if (recording) {
            add("■ Stop") { finishRecording() }
            add("◀ Back") {
                Recorder.add(Action(type = ActionType.BACK))
                performGlobalAction(GLOBAL_ACTION_BACK)
            }
            add("⌂ Home") {
                Recorder.add(Action(type = ActionType.HOME))
                performGlobalAction(GLOBAL_ACTION_HOME)
            }
        } else {
            add("■ Stop run") { Runner.stop() }
        }
        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.END
            y = (120 * d).toInt()
        }
        wm.addView(row, lp)
        bar = row
    }

    private fun removeBar() {
        bar?.let { v -> runCatching { wm.removeView(v) } }
        bar = null
    }

    private fun removeCapture() {
        capture?.let { v -> runCatching { wm.removeView(v) } }
        capture = null
    }

    fun hideOverlay() {
        removeBar()
        removeCapture()
    }

    // Full-screen layer that records exact touches, then replays them to the app underneath.
    private fun showCapture() {
        removeCapture()
        val v = CaptureView(this)
        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            CAPTURE_FLAGS,
            PixelFormat.TRANSLUCENT
        ).apply { gravity = Gravity.TOP or Gravity.START }
        wm.addView(v, lp)
        capture = v
    }

    private fun setCaptureTouchable(on: Boolean) {
        val v = capture ?: return
        val lp = v.layoutParams as? WindowManager.LayoutParams ?: return
        lp.flags = if (on) CAPTURE_FLAGS else CAPTURE_FLAGS or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
        runCatching { wm.updateViewLayout(v, lp) }
    }

    private fun onGesture(x1: Float, y1: Float, x2: Float, y2: Float, dur: Long) {
        val dist = hypot(x2 - x1, y2 - y1)
        val a = if (dist < 24 * resources.displayMetrics.density) {
            if (dur >= 500) Action(type = ActionType.LONG_PRESS, x = x1.toInt(), y = y1.toInt(), durationMs = dur.coerceIn(500, 5000))
            else Action(type = ActionType.TAP, x = x1.toInt(), y = y1.toInt())
        } else {
            Action(
                type = ActionType.SWIPE, x = x1.toInt(), y = y1.toInt(), x2 = x2.toInt(), y2 = y2.toInt(),
                durationMs = dur.coerceIn(100, 3000)
            )
        }
        Recorder.add(a)
        scope.launch {
            setCaptureTouchable(false)
            exec(a)
            setCaptureTouchable(true)
        }
    }

    private inner class CaptureView(ctx: Context) : View(ctx) {
        private val d = ctx.resources.displayMetrics.density
        private val dot = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x66FFFFFF; style = Paint.Style.FILL }
        private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFFFFFF.toInt(); style = Paint.Style.STROKE; strokeWidth = 2 * d }
        private val trail = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0x88FFFFFF.toInt(); style = Paint.Style.STROKE; strokeWidth = 6 * d; strokeCap = Paint.Cap.ROUND
        }
        private var sx = 0f; private var sy = 0f
        private var cx = 0f; private var cy = 0f
        private var rawX = 0f; private var rawY = 0f
        private var t0 = 0L
        private var down = false

        override fun onTouchEvent(e: MotionEvent): Boolean {
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    down = true
                    sx = e.x; sy = e.y; cx = e.x; cy = e.y
                    rawX = e.rawX; rawY = e.rawY
                    t0 = SystemClock.elapsedRealtime()
                    invalidate()
                }
                MotionEvent.ACTION_MOVE -> { cx = e.x; cy = e.y; invalidate() }
                MotionEvent.ACTION_UP -> {
                    if (down) {
                        down = false
                        invalidate()
                        onGesture(rawX, rawY, e.rawX, e.rawY, SystemClock.elapsedRealtime() - t0)
                    }
                }
                MotionEvent.ACTION_CANCEL -> { down = false; invalidate() }
            }
            return true
        }

        override fun onDraw(canvas: Canvas) {
            if (!down) return
            canvas.drawLine(sx, sy, cx, cy, trail)
            canvas.drawCircle(cx, cy, 22 * d, dot)
            canvas.drawCircle(cx, cy, 22 * d, ring)
        }
    }

    // ------------------------------------------------ action execution

    private suspend fun gesture(x1: Float, y1: Float, x2: Float, y2: Float, dur: Long): Boolean =
        suspendCancellableCoroutine { c ->
            val p = Path().apply {
                moveTo(x1, y1)
                if (x1 != x2 || y1 != y2) lineTo(x2, y2)
            }
            val g = GestureDescription.Builder()
                .addStroke(GestureDescription.StrokeDescription(p, 0, dur.coerceIn(1, 60000)))
                .build()
            val ok = dispatchGesture(g, object : AccessibilityService.GestureResultCallback() {
                override fun onCompleted(gestureDescription: GestureDescription?) {
                    if (c.isActive) c.resume(true)
                }
                override fun onCancelled(gestureDescription: GestureDescription?) {
                    if (c.isActive) c.resume(false)
                }
            }, null)
            if (!ok && c.isActive) c.resume(false)
        }

    private suspend fun <T : Any> poll(timeoutMs: Long, block: () -> T?): T? {
        val end = SystemClock.uptimeMillis() + timeoutMs
        while (true) {
            block()?.let { return it }
            if (SystemClock.uptimeMillis() >= end) return null
            delay(250)
        }
    }

    private fun pickByText(t: String): AccessibilityNodeInfo? {
        val list = rootInActiveWindow?.findAccessibilityNodeInfosByText(t) ?: return null
        return list.firstOrNull {
            it.text?.toString().equals(t, true) || it.contentDescription?.toString().equals(t, true)
        } ?: list.firstOrNull()
    }

    private fun pickById(id: String): AccessibilityNodeInfo? =
        rootInActiveWindow?.findAccessibilityNodeInfosByViewId(id)?.firstOrNull()

    private suspend fun clickWithFallback(node: AccessibilityNodeInfo?, a: Action): Boolean {
        if (node != null && Nodes.clickNode(node)) return true
        if (node != null) {
            val r = Rect(); node.getBoundsInScreen(r)
            if (!r.isEmpty) return gesture(r.exactCenterX(), r.exactCenterY(), r.exactCenterX(), r.exactCenterY(), 60)
        }
        if (a.x > 0 || a.y > 0) return gesture(a.x.toFloat(), a.y.toFloat(), a.x.toFloat(), a.y.toFloat(), 60)
        return false
    }

    suspend fun exec(a: Action): Boolean = when (a.type) {
        ActionType.TAP -> gesture(a.x.toFloat(), a.y.toFloat(), a.x.toFloat(), a.y.toFloat(), 60)
        ActionType.LONG_PRESS -> gesture(a.x.toFloat(), a.y.toFloat(), a.x.toFloat(), a.y.toFloat(), a.durationMs.coerceAtLeast(500))
        ActionType.SWIPE -> gesture(a.x.toFloat(), a.y.toFloat(), a.x2.toFloat(), a.y2.toFloat(), a.durationMs.coerceAtLeast(100))
        ActionType.WAIT -> { delay(a.durationMs); true }
        ActionType.CLICK_TEXT -> clickWithFallback(poll(4000) { pickByText(a.text) }, a)
        ActionType.CLICK_ID -> clickWithFallback(poll(4000) { pickById(a.text) }, a)
        ActionType.TYPE_TEXT -> {
            val field = poll(3000) {
                rootInActiveWindow?.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
                    ?: Nodes.findFirst(rootInActiveWindow) { it.isEditable }
            }
            if (field == null) false else {
                val b = Bundle().apply {
                    putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, a.text)
                }
                field.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, b)
            }
        }
        ActionType.OPEN_APP -> {
            val i = packageManager.getLaunchIntentForPackage(a.text)
            if (i == null) false else {
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                startActivity(i)
                delay(800)
                true
            }
        }
        ActionType.BACK -> performGlobalAction(GLOBAL_ACTION_BACK)
        ActionType.HOME -> performGlobalAction(GLOBAL_ACTION_HOME)
        ActionType.RECENTS -> performGlobalAction(GLOBAL_ACTION_RECENTS)
        ActionType.NOTIFICATIONS -> performGlobalAction(GLOBAL_ACTION_NOTIFICATIONS)
        ActionType.SCROLL_FWD, ActionType.SCROLL_BACK -> {
            val n = poll(2000) { Nodes.findFirst(rootInActiveWindow) { it.isScrollable } }
            n?.performAction(
                if (a.type == ActionType.SCROLL_FWD) AccessibilityNodeInfo.ACTION_SCROLL_FORWARD
                else AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD
            ) ?: false
        }
        ActionType.WAIT_FOR_TEXT -> poll(a.durationMs) { pickByText(a.text) } != null
        ActionType.TOAST -> { Toast.makeText(this, a.text, Toast.LENGTH_SHORT).show(); true }
        ActionType.FILL_CLIPBOARD -> {
            val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            cm.setPrimaryClip(ClipData.newPlainText("autodroid", a.text))
            true
        }
        ActionType.RUN_MACRO -> true   // handled by Runner
    }
}

// ============================================================ RUNNER

object Runner {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var job: Job? = null
    private var token = 0

    var runningId by mutableStateOf<String?>(null)
        private set

    fun run(ctx: Context, m: Macro, triggered: Boolean = false) {
        Repo.markRun(ctx, m.id)
        start(
            ctx, m.id, m.actions, m.repeat, m.repeatDelayMs,
            goHome = !triggered && m.startFromHome,
            initialDelay = if (triggered) 300 else 1200
        )
    }

    /** Runs a handful of actions (Test action / Test actions from here). */
    fun test(ctx: Context, actions: List<Action>) =
        start(ctx, "test", actions, 1, 0, goHome = true, initialDelay = 0)

    private fun start(
        ctx: Context, runId: String, actions: List<Action>, repeat: Int,
        repeatDelay: Long, goHome: Boolean, initialDelay: Long
    ) {
        val svc = AutomationService.instance
        if (svc == null) {
            Toast.makeText(ctx, "Enable the AutoDroid accessibility service first", Toast.LENGTH_LONG).show()
            return
        }
        if (actions.none { it.enabled }) {
            Toast.makeText(ctx, "Nothing to run – add some actions", Toast.LENGTH_SHORT).show()
            return
        }
        stop()
        val my = ++token
        runningId = runId
        job = scope.launch {
            try {
                svc.showOverlay(false)
                if (goHome) {
                    svc.performGlobalAction(AccessibilityService.GLOBAL_ACTION_HOME)
                    delay(900)
                } else delay(initialDelay)
                var round = 0
                while (repeat == 0 || round < repeat) {
                    if (!runList(ctx, svc, actions, 0)) return@launch
                    round++
                    delay(repeatDelay)
                }
            } finally {
                if (my == token) {
                    svc.hideOverlay()
                    runningId = null
                }
            }
        }
    }

    private suspend fun runList(ctx: Context, svc: AutomationService, actions: List<Action>, depth: Int): Boolean {
        var i = 0
        while (i < actions.size) {
            val a = actions[i]
            if (!a.enabled) { i++; continue }
            if (a.type == ActionType.RUN_MACRO) {
                if (a.text == "this") {          // loop this macro until stopped
                    i = 0
                    delay(100)
                    continue
                }
                val m = Repo.find(a.text)
                if (m != null && depth < 5) {
                    if (!runList(ctx, svc, m.actions, depth + 1)) return false
                }
                i++
                continue
            }
            if (!svc.exec(a)) {
                Toast.makeText(ctx, "Stopped: action ${i + 1} failed (${a.short()})", Toast.LENGTH_LONG).show()
                return false
            }
            i++
        }
        return true
    }

    fun stop() {
        token++
        job?.cancel()
        job = null
        runningId = null
        AutomationService.instance?.hideOverlay()
    }
}

// ============================================================ RECORDER

object Recorder {
    var recording by mutableStateOf(false)
        private set
    var exact = true
        private set
    private var targetId: String? = null
    private val buf = mutableListOf<Action>()
    private var lastTs = 0L
    private var videoStart = 0L
    private var clipPath = ""

    fun prepare(macroId: String, exactTouches: Boolean) {
        buf.clear()
        targetId = macroId
        exact = exactTouches
        clipPath = ""
        recording = false
    }

    /** Called once the screen video is running (or straight away if video is off). */
    fun activate(videoPath: String) {
        clipPath = videoPath
        videoStart = SystemClock.elapsedRealtime()
        lastTs = videoStart
        recording = true
        AutomationService.instance?.beginRecordingUi(exact)
    }

    fun stop(ctx: Context): Int {
        recording = false
        val saved = RecorderService.instance?.finish()
        val id = targetId
        val list = buf.map {
            if (saved != null && clipPath.isNotEmpty()) it.copy(clip = saved)
            else it.copy(clip = "", clipMs = -1)
        }
        val n = list.size
        if (id != null) Repo.appendActions(ctx, id, list)
        buf.clear()
        targetId = null
        return n
    }

    /** Adds an action, plus a Wait that reproduces the pause since the previous one. */
    fun add(a: Action) {
        if (!recording) return
        val now = SystemClock.elapsedRealtime()
        if (buf.isNotEmpty()) {
            buf.add(Action(type = ActionType.WAIT, durationMs = (now - lastTs).coerceIn(300, 8000)))
        }
        buf.add(a.copy(clip = clipPath, clipMs = if (clipPath.isNotEmpty()) now - videoStart else -1))
        lastTs = now
    }

    /** "Smart" mode: semantic steps from accessibility events (touches pass through normally). */
    fun onEvent(svc: AutomationService, e: AccessibilityEvent) {
        if (!recording || exact) return
        if (e.packageName?.toString() == svc.packageName) return
        val now = SystemClock.elapsedRealtime()
        when (e.eventType) {
            AccessibilityEvent.TYPE_VIEW_CLICKED, AccessibilityEvent.TYPE_VIEW_LONG_CLICKED -> {
                val n = e.source ?: return
                if (n.isPassword) return
                val r = Rect(); n.getBoundsInScreen(r)
                val cx = r.centerX(); val cy = r.centerY()
                val label = Nodes.label(n).take(60)
                val vid = n.viewIdResourceName.orEmpty()
                add(
                    when {
                        e.eventType == AccessibilityEvent.TYPE_VIEW_LONG_CLICKED ->
                            Action(type = ActionType.LONG_PRESS, x = cx, y = cy, durationMs = 800)
                        label.isNotBlank() -> Action(type = ActionType.CLICK_TEXT, text = label, x = cx, y = cy)
                        vid.isNotBlank() -> Action(type = ActionType.CLICK_ID, text = vid, x = cx, y = cy)
                        else -> Action(type = ActionType.TAP, x = cx, y = cy)
                    }
                )
            }
            AccessibilityEvent.TYPE_VIEW_TEXT_CHANGED -> {
                if (e.isPassword || e.source?.isEditable != true) return
                val text = e.text.joinToString("")
                val last = buf.lastOrNull()
                if (last?.type == ActionType.TYPE_TEXT && now - lastTs < 4000) {
                    buf[buf.lastIndex] = last.copy(text = text)
                    lastTs = now
                } else add(Action(type = ActionType.TYPE_TEXT, text = text))
            }
            AccessibilityEvent.TYPE_VIEW_SCROLLED -> {
                val dy = if (android.os.Build.VERSION.SDK_INT >= 28) e.scrollDeltaY else 0
                val type = if (dy < 0) ActionType.SCROLL_BACK else ActionType.SCROLL_FWD
                if (buf.lastOrNull()?.type == type && now - lastTs < 600) { lastTs = now; return }
                add(Action(type = type))
            }
        }
    }
}
