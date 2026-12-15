package com.example.autodroid

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.Context
import android.content.Intent
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Rect
import android.os.Bundle
import android.os.SystemClock
import android.view.Gravity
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

object Nodes {
    fun findFirst(n: AccessibilityNodeInfo?, pred: (AccessibilityNodeInfo) -> Boolean): AccessibilityNodeInfo? {
        if (n == null) return null
        if (pred(n)) return n
        for (i in 0 until n.childCount) {
            findFirst(n.getChild(i), pred)?.let { return it }
        }
        return null
    }

    /** Text of the node, or of its first descendant that has any. */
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
    }

    private var overlay: View? = null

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
        Recorder.onEvent(this, event)
    }

    // ---------- Floating control bar (Stop / Back / Home) ----------

    fun showOverlay(recording: Boolean) {
        hideOverlay()
        val d = resources.displayMetrics.density
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setBackgroundColor(0xE6202020.toInt())
            setPadding((6 * d).toInt(), (4 * d).toInt(), (6 * d).toInt(), (4 * d).toInt())
        }
        fun add(label: String, onClick: () -> Unit) {
            bar.addView(Button(this@AutomationService).apply {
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
                Recorder.add(Step(type = StepType.BACK))
                performGlobalAction(GLOBAL_ACTION_BACK)
            }
            add("⌂ Home") {
                Recorder.add(Step(type = StepType.HOME))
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
        (getSystemService(Context.WINDOW_SERVICE) as WindowManager).addView(bar, lp)
        overlay = bar
    }

    fun hideOverlay() {
        overlay?.let { v ->
            runCatching { (getSystemService(Context.WINDOW_SERVICE) as WindowManager).removeView(v) }
        }
        overlay = null
    }

    private fun finishRecording() {
        val n = Recorder.stop(applicationContext)
        hideOverlay()
        Toast.makeText(this, "Recording saved ($n steps)", Toast.LENGTH_SHORT).show()
        startActivity(
            Intent(this, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)
        )
    }

    // ---------- Step execution ----------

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

    private suspend fun clickWithFallback(node: AccessibilityNodeInfo?, s: Step): Boolean {
        if (node != null && Nodes.clickNode(node)) return true
        if (node != null) {
            val r = Rect(); node.getBoundsInScreen(r)
            if (!r.isEmpty) return gesture(r.exactCenterX(), r.exactCenterY(), r.exactCenterX(), r.exactCenterY(), 60)
        }
        if (s.x > 0 || s.y > 0) return gesture(s.x.toFloat(), s.y.toFloat(), s.x.toFloat(), s.y.toFloat(), 60)
        return false
    }

    suspend fun exec(s: Step): Boolean = when (s.type) {
        StepType.TAP -> gesture(s.x.toFloat(), s.y.toFloat(), s.x.toFloat(), s.y.toFloat(), 60)
        StepType.LONG_PRESS -> gesture(s.x.toFloat(), s.y.toFloat(), s.x.toFloat(), s.y.toFloat(), s.durationMs.coerceAtLeast(500))
        StepType.SWIPE -> gesture(s.x.toFloat(), s.y.toFloat(), s.x2.toFloat(), s.y2.toFloat(), s.durationMs.coerceAtLeast(100))
        StepType.WAIT -> { delay(s.durationMs); true }
        StepType.CLICK_TEXT -> clickWithFallback(poll(4000) { pickByText(s.text) }, s)
        StepType.CLICK_ID -> clickWithFallback(poll(4000) { pickById(s.text) }, s)
        StepType.TYPE_TEXT -> {
            val field = poll(3000) {
                rootInActiveWindow?.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
                    ?: Nodes.findFirst(rootInActiveWindow) { it.isEditable }
            }
            if (field == null) false else {
                val b = Bundle().apply {
                    putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, s.text)
                }
                field.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, b)
            }
        }
        StepType.OPEN_APP -> {
            val i = packageManager.getLaunchIntentForPackage(s.text)
            if (i == null) false else {
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                startActivity(i)
                delay(800)
                true
            }
        }
        StepType.BACK -> performGlobalAction(GLOBAL_ACTION_BACK)
        StepType.HOME -> performGlobalAction(GLOBAL_ACTION_HOME)
        StepType.RECENTS -> performGlobalAction(GLOBAL_ACTION_RECENTS)
        StepType.NOTIFICATIONS -> performGlobalAction(GLOBAL_ACTION_NOTIFICATIONS)
        StepType.SCROLL_FWD, StepType.SCROLL_BACK -> {
            val n = poll(2000) { Nodes.findFirst(rootInActiveWindow) { it.isScrollable } }
            n?.performAction(
                if (s.type == StepType.SCROLL_FWD) AccessibilityNodeInfo.ACTION_SCROLL_FORWARD
                else AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD
            ) ?: false
        }
        StepType.WAIT_FOR_TEXT -> poll(s.durationMs) { pickByText(s.text) } != null
        StepType.TOAST -> { Toast.makeText(this, s.text, Toast.LENGTH_SHORT).show(); true }
    }
}

object Runner {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var job: Job? = null
    private var token = 0

    var runningId by mutableStateOf<String?>(null)
        private set

    fun run(ctx: Context, script: Script) {
        val svc = AutomationService.instance
        if (svc == null) {
            Toast.makeText(ctx, "Enable the AutoDroid accessibility service first", Toast.LENGTH_LONG).show()
            return
        }
        if (script.steps.isEmpty()) {
            Toast.makeText(ctx, "This script has no steps", Toast.LENGTH_SHORT).show()
            return
        }
        stop()
        val my = ++token
        runningId = script.id
        job = scope.launch {
            try {
                svc.showOverlay(false)
                if (script.startFromHome) {
                    svc.performGlobalAction(AccessibilityService.GLOBAL_ACTION_HOME)
                    delay(900)
                } else delay(1200)
                var round = 0
                while (script.repeat == 0 || round < script.repeat) {
                    for ((i, step) in script.steps.withIndex()) {
                        if (!svc.exec(step)) {
                            Toast.makeText(ctx, "Stopped: step ${i + 1} failed (${step.describe()})", Toast.LENGTH_LONG).show()
                            return@launch
                        }
                    }
                    round++
                    delay(script.repeatDelayMs)
                }
            } finally {
                if (my == token) {
                    svc.hideOverlay()
                    runningId = null
                }
            }
        }
    }

    fun stop() {
        token++
        job?.cancel()
        job = null
        runningId = null
        AutomationService.instance?.hideOverlay()
    }
}

object Recorder {
    var recording by mutableStateOf(false)
        private set
    private var targetId: String? = null
    private val buf = mutableListOf<Step>()
    private var lastTs = 0L

    fun start(scriptId: String) {
        buf.clear()
        targetId = scriptId
        lastTs = SystemClock.elapsedRealtime()
        recording = true
    }

    fun stop(ctx: Context): Int {
        recording = false
        val n = buf.size
        targetId?.let { Repo.appendSteps(ctx, it, buf.toList()) }
        buf.clear()
        targetId = null
        return n
    }

    /** Adds a step, inserting a Wait step that reproduces the pause since the previous one. */
    fun add(step: Step) {
        if (!recording) return
        val now = SystemClock.elapsedRealtime()
        if (buf.isNotEmpty()) {
            buf.add(Step(type = StepType.WAIT, durationMs = (now - lastTs).coerceIn(300, 8000)))
        }
        buf.add(step)
        lastTs = now
    }

    fun onEvent(svc: AutomationService, e: AccessibilityEvent) {
        if (!recording) return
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
                val step = when {
                    e.eventType == AccessibilityEvent.TYPE_VIEW_LONG_CLICKED ->
                        Step(type = StepType.LONG_PRESS, x = cx, y = cy, durationMs = 800)
                    label.isNotBlank() -> Step(type = StepType.CLICK_TEXT, text = label, x = cx, y = cy)
                    vid.isNotBlank() -> Step(type = StepType.CLICK_ID, text = vid, x = cx, y = cy)
                    else -> Step(type = StepType.TAP, x = cx, y = cy)
                }
                add(step)
            }
            AccessibilityEvent.TYPE_VIEW_TEXT_CHANGED -> {
                if (e.isPassword || e.source?.isEditable != true) return
                val text = e.text.joinToString("")
                val step = Step(type = StepType.TYPE_TEXT, text = text)
                val last = buf.lastOrNull()
                if (last?.type == StepType.TYPE_TEXT && now - lastTs < 4000) {
                    buf[buf.lastIndex] = last.copy(text = text)   // collapse keystrokes into one step
                    lastTs = now
                } else add(step)
            }
            AccessibilityEvent.TYPE_VIEW_SCROLLED -> {
                val dy = if (android.os.Build.VERSION.SDK_INT >= 28) e.scrollDeltaY else 0
                val type = if (dy < 0) StepType.SCROLL_BACK else StepType.SCROLL_FWD
                if (buf.lastOrNull()?.type == type && now - lastTs < 600) { lastTs = now; return }
                add(Step(type = type))
            }
        }
    }
}
