package com.example.autodroid

import android.app.Application
import android.content.Context
import androidx.compose.runtime.mutableStateListOf
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

// ============================================================ ACTIONS

enum class ActionType(val label: String, val icon: String) {
    TAP("Click at x,y", "☝"),
    LONG_PRESS("Long click at x,y", "☝"),
    SWIPE("Gesture (swipe)", "☝"),
    CLICK_TEXT("Click by text", "☝"),
    CLICK_ID("Click by view id", "☝"),
    TYPE_TEXT("Input text", "⌨"),
    SCROLL_FWD("Scroll forward", "☝"),
    SCROLL_BACK("Scroll backward", "☝"),
    WAIT("Wait", "zZ"),
    WAIT_FOR_TEXT("Wait for text on screen", "zZ"),
    OPEN_APP("Launch app", "↗"),
    BACK("Go back", "▣"),
    HOME("Go home", "▣"),
    RECENTS("Show recent apps", "▣"),
    NOTIFICATIONS("Open notifications", "▣"),
    TOAST("Popup message", "✉"),
    FILL_CLIPBOARD("Fill clipboard", "⎘"),
    RUN_MACRO("Run macro", "⤴")
}

data class Action(
    val id: String = UUID.randomUUID().toString(),
    val type: ActionType,
    val x: Int = 0,
    val y: Int = 0,
    val x2: Int = 0,
    val y2: Int = 0,
    val durationMs: Long = 300,
    val text: String = "",
    val extra: String = "",          // app display name for OPEN_APP
    val label: String = "",          // user comment
    val enabled: Boolean = true,
    val clip: String = "",           // screen-recording file this step was captured in
    val clipMs: Long = -1            // position of this step inside that recording
)

fun fmtWait(ms: Long): String {
    if (ms < 1000) return "$ms ms"
    if (ms % 1000 == 0L) {
        val n = ms / 1000
        return if (n == 1L) "1 second" else "$n seconds"
    }
    return "%.1f seconds".format(ms / 1000.0)
}

fun Action.title(): String = when (type) {
    ActionType.TAP, ActionType.LONG_PRESS, ActionType.SWIPE, ActionType.CLICK_TEXT,
    ActionType.CLICK_ID, ActionType.TYPE_TEXT, ActionType.SCROLL_FWD, ActionType.SCROLL_BACK -> "UI Interaction"
    ActionType.WAIT -> "Wait ${fmtWait(durationMs)}"
    ActionType.WAIT_FOR_TEXT -> "Wait for text"
    ActionType.OPEN_APP -> "Launch ${extra.ifBlank { text }}"
    ActionType.BACK, ActionType.HOME, ActionType.RECENTS, ActionType.NOTIFICATIONS -> "Android Shortcut"
    ActionType.TOAST -> "Popup Message"
    ActionType.FILL_CLIPBOARD -> "Fill Clipboard"
    ActionType.RUN_MACRO -> "Macro Run"
}

fun Action.subtitle(): String = when (type) {
    ActionType.TAP -> "Click ($x,$y)"
    ActionType.LONG_PRESS -> "Long click ($x,$y)"
    ActionType.SWIPE -> "Gesture ($durationMs ms: $x,$y -> $x2,$y2)"
    ActionType.CLICK_TEXT -> "Click \"$text\""
    ActionType.CLICK_ID -> "Click (id:$text)"
    ActionType.TYPE_TEXT -> "Input text \"$text\""
    ActionType.SCROLL_FWD -> "Scroll forward"
    ActionType.SCROLL_BACK -> "Scroll backward"
    ActionType.WAIT -> ""
    ActionType.WAIT_FOR_TEXT -> "\"$text\" (timeout ${durationMs / 1000}s)"
    ActionType.OPEN_APP -> text
    ActionType.BACK -> "Go Back"
    ActionType.HOME -> "Go Home"
    ActionType.RECENTS -> "Show Recent Apps"
    ActionType.NOTIFICATIONS -> "Open Notifications"
    ActionType.TOAST -> text
    ActionType.FILL_CLIPBOARD -> text
    ActionType.RUN_MACRO ->
        if (text == "this") "[This Macro]" else (Repo.find(text)?.name ?: "(missing macro)")
}

fun Action.short(): String = when (type) {
    ActionType.WAIT, ActionType.OPEN_APP -> title()
    else -> subtitle().ifBlank { title() }
}

// ============================================================ TRIGGERS & CONSTRAINTS

enum class TriggerType(val label: String) {
    TIME_OF_DAY("Day/Time (daily)"),
    APP_LAUNCHED("Application launched")
}

data class Trigger(
    val id: String = UUID.randomUUID().toString(),
    val type: TriggerType,
    val hour: Int = 8,
    val minute: Int = 0,
    val text: String = "",
    val extra: String = ""
)

fun Trigger.title(): String = when (type) {
    TriggerType.TIME_OF_DAY -> "Day/Time"
    TriggerType.APP_LAUNCHED -> "Application Launched"
}

fun Trigger.subtitle(): String = when (type) {
    TriggerType.TIME_OF_DAY -> "Daily at %02d:%02d".format(hour, minute)
    TriggerType.APP_LAUNCHED -> extra.ifBlank { text }
}

enum class ConstraintType(val label: String) {
    TIME_RANGE("Time of day range"),
    APP_FOREGROUND("Application in foreground")
}

data class Constraint(
    val id: String = UUID.randomUUID().toString(),
    val type: ConstraintType,
    val fromMin: Int = 540,
    val toMin: Int = 1020,
    val text: String = "",
    val extra: String = ""
)

fun Constraint.title(): String = when (type) {
    ConstraintType.TIME_RANGE -> "Time of Day"
    ConstraintType.APP_FOREGROUND -> "Application in Foreground"
}

fun Constraint.subtitle(): String = when (type) {
    ConstraintType.TIME_RANGE ->
        "%02d:%02d – %02d:%02d".format(fromMin / 60, fromMin % 60, toMin / 60, toMin % 60)
    ConstraintType.APP_FOREGROUND -> extra.ifBlank { text }
}

// ============================================================ MACRO

data class Macro(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val enabled: Boolean = true,
    val triggers: List<Trigger> = emptyList(),
    val actions: List<Action> = emptyList(),
    val constraints: List<Constraint> = emptyList(),
    val repeat: Int = 1,               // 0 = forever
    val repeatDelayMs: Long = 500,
    val startFromHome: Boolean = true,
    val created: Long = System.currentTimeMillis(),
    val edited: Long = System.currentTimeMillis(),
    val lastRun: Long = 0
)

fun Macro.triggerSummary(): String =
    if (triggers.isEmpty()) "No trigger – run manually"
    else triggers.joinToString(", ") { "${it.title()} ${it.subtitle()}" }

fun Macro.actionSummary(): String =
    actions.filter { it.enabled }.take(4).joinToString(", ") { it.short() }
        .ifBlank { "No actions yet" }

// ============================================================ JSON

private fun <T> JSONArray?.mapObjs(f: (JSONObject) -> T): List<T> =
    if (this == null) emptyList() else (0 until length()).map { f(getJSONObject(it)) }

fun Action.toJson(): JSONObject = JSONObject()
    .put("id", id).put("type", type.name)
    .put("x", x).put("y", y).put("x2", x2).put("y2", y2)
    .put("durationMs", durationMs).put("text", text).put("extra", extra)
    .put("label", label).put("enabled", enabled)
    .put("clip", clip).put("clipMs", clipMs)

fun actionFromJson(o: JSONObject) = Action(
    id = o.optString("id").ifBlank { UUID.randomUUID().toString() },
    type = runCatching { ActionType.valueOf(o.getString("type")) }.getOrDefault(ActionType.WAIT),
    x = o.optInt("x"), y = o.optInt("y"), x2 = o.optInt("x2"), y2 = o.optInt("y2"),
    durationMs = o.optLong("durationMs", 300), text = o.optString("text"),
    extra = o.optString("extra"), label = o.optString("label"),
    enabled = o.optBoolean("enabled", true),
    clip = o.optString("clip"), clipMs = o.optLong("clipMs", -1)
)

fun Trigger.toJson(): JSONObject = JSONObject()
    .put("id", id).put("type", type.name).put("hour", hour).put("minute", minute)
    .put("text", text).put("extra", extra)

fun triggerFromJson(o: JSONObject) = Trigger(
    id = o.optString("id").ifBlank { UUID.randomUUID().toString() },
    type = runCatching { TriggerType.valueOf(o.getString("type")) }.getOrDefault(TriggerType.TIME_OF_DAY),
    hour = o.optInt("hour", 8), minute = o.optInt("minute", 0),
    text = o.optString("text"), extra = o.optString("extra")
)

fun Constraint.toJson(): JSONObject = JSONObject()
    .put("id", id).put("type", type.name).put("fromMin", fromMin).put("toMin", toMin)
    .put("text", text).put("extra", extra)

fun constraintFromJson(o: JSONObject) = Constraint(
    id = o.optString("id").ifBlank { UUID.randomUUID().toString() },
    type = runCatching { ConstraintType.valueOf(o.getString("type")) }.getOrDefault(ConstraintType.TIME_RANGE),
    fromMin = o.optInt("fromMin", 540), toMin = o.optInt("toMin", 1020),
    text = o.optString("text"), extra = o.optString("extra")
)

fun Macro.toJson(): JSONObject = JSONObject()
    .put("id", id).put("name", name).put("enabled", enabled)
    .put("repeat", repeat).put("repeatDelayMs", repeatDelayMs).put("startFromHome", startFromHome)
    .put("created", created).put("edited", edited).put("lastRun", lastRun)
    .put("triggers", JSONArray().also { a -> triggers.forEach { a.put(it.toJson()) } })
    .put("actions", JSONArray().also { a -> actions.forEach { a.put(it.toJson()) } })
    .put("constraints", JSONArray().also { a -> constraints.forEach { a.put(it.toJson()) } })

fun macroFromJson(o: JSONObject) = Macro(
    id = o.optString("id").ifBlank { UUID.randomUUID().toString() },
    name = o.optString("name", "Imported macro"),
    enabled = o.optBoolean("enabled", true),
    triggers = o.optJSONArray("triggers").mapObjs { triggerFromJson(it) },
    actions = (o.optJSONArray("actions") ?: o.optJSONArray("steps")).mapObjs { actionFromJson(it) },
    constraints = o.optJSONArray("constraints").mapObjs { constraintFromJson(it) },
    repeat = o.optInt("repeat", 1), repeatDelayMs = o.optLong("repeatDelayMs", 500),
    startFromHome = o.optBoolean("startFromHome", true),
    created = o.optLong("created", System.currentTimeMillis()),
    edited = o.optLong("edited", System.currentTimeMillis()),
    lastRun = o.optLong("lastRun", 0)
)

// ============================================================ STORAGE

class App : Application() {
    override fun onCreate() {
        super.onCreate()
        Repo.load(this)
    }
}

object Repo {
    val macros = mutableStateListOf<Macro>()

    private fun file(c: Context) = File(c.filesDir, "macros.json")

    fun load(c: Context) {
        macros.clear()
        runCatching {
            val f = file(c)
            val legacy = File(c.filesDir, "scripts.json")
            val src = if (f.exists()) f else if (legacy.exists()) legacy else return
            JSONArray(src.readText()).mapObjs { macroFromJson(it) }.forEach { macros.add(it) }
        }
    }

    fun save(c: Context) {
        runCatching {
            val arr = JSONArray()
            macros.forEach { arr.put(it.toJson()) }
            file(c).writeText(arr.toString())
        }
    }

    fun find(id: String): Macro? = macros.firstOrNull { it.id == id }

    fun upsert(c: Context, m: Macro, touch: Boolean = true) {
        val n = if (touch) m.copy(edited = System.currentTimeMillis()) else m
        val i = macros.indexOfFirst { it.id == n.id }
        if (i >= 0) macros[i] = n else macros.add(n)
        save(c)
        Scheduler.sync(c)
    }

    fun delete(c: Context, id: String) {
        find(id)?.let { Scheduler.cancelAll(c, it) }
        macros.removeAll { it.id == id }
        save(c)
    }

    fun markRun(c: Context, id: String) {
        find(id)?.let { upsert(c, it.copy(lastRun = System.currentTimeMillis()), touch = false) }
    }

    fun appendActions(c: Context, id: String, list: List<Action>) {
        val m = find(id) ?: return
        upsert(c, m.copy(actions = m.actions + list.map { it.copy(id = UUID.randomUUID().toString()) }))
    }
}

object Prefs {
    private fun sp(c: Context) = c.getSharedPreferences("autodroid", Context.MODE_PRIVATE)
    fun video(c: Context) = sp(c).getBoolean("video", true)
    fun setVideo(c: Context, v: Boolean) = sp(c).edit().putBoolean("video", v).apply()
    fun exact(c: Context) = sp(c).getBoolean("exact", true)
    fun setExact(c: Context, v: Boolean) = sp(c).edit().putBoolean("exact", v).apply()
}

object Templates {
    val all: List<Macro>
        get() = listOf(
            Macro(
                name = "Auto-scroll feed", repeat = 30, startFromHome = false,
                actions = listOf(Action(type = ActionType.SCROLL_FWD), Action(type = ActionType.WAIT, durationMs = 2500))
            ),
            Macro(
                name = "Tap clicker (edit x,y)", repeat = 100, startFromHome = false,
                actions = listOf(Action(type = ActionType.TAP, x = 540, y = 1200), Action(type = ActionType.WAIT, durationMs = 500))
            ),
            Macro(
                name = "Peek notifications",
                actions = listOf(
                    Action(type = ActionType.NOTIFICATIONS),
                    Action(type = ActionType.WAIT, durationMs = 1500),
                    Action(type = ActionType.BACK)
                )
            ),
            Macro(
                name = "Open Settings & scroll",
                actions = listOf(
                    Action(type = ActionType.OPEN_APP, text = "com.android.settings", extra = "Settings"),
                    Action(type = ActionType.WAIT, durationMs = 1500),
                    Action(type = ActionType.SCROLL_FWD),
                    Action(type = ActionType.WAIT, durationMs = 1000),
                    Action(type = ActionType.SCROLL_BACK),
                    Action(type = ActionType.HOME)
                )
            ),
            Macro(
                name = "Morning popup (daily 09:00)", enabled = false, startFromHome = false,
                triggers = listOf(Trigger(type = TriggerType.TIME_OF_DAY, hour = 9, minute = 0)),
                actions = listOf(Action(type = ActionType.TOAST, text = "Good morning!"))
            )
        )
}
