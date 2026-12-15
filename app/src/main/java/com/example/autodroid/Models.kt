package com.example.autodroid

import android.app.Application
import android.content.Context
import androidx.compose.runtime.mutableStateListOf
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

enum class StepType(val label: String) {
    TAP("Tap at x,y"),
    LONG_PRESS("Long press at x,y"),
    SWIPE("Swipe"),
    WAIT("Wait"),
    CLICK_TEXT("Click by text"),
    CLICK_ID("Click by view id"),
    TYPE_TEXT("Type text"),
    OPEN_APP("Open app"),
    BACK("Back"),
    HOME("Home"),
    RECENTS("Recent apps"),
    NOTIFICATIONS("Open notification shade"),
    SCROLL_FWD("Scroll forward"),
    SCROLL_BACK("Scroll backward"),
    WAIT_FOR_TEXT("Wait for text on screen"),
    TOAST("Show toast message")
}

data class Step(
    val id: String = UUID.randomUUID().toString(),
    val type: StepType,
    val x: Int = 0,
    val y: Int = 0,
    val x2: Int = 0,
    val y2: Int = 0,
    val durationMs: Long = 300,
    val text: String = ""
)

data class Script(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val steps: List<Step> = emptyList(),
    val repeat: Int = 1,              // 0 = forever
    val repeatDelayMs: Long = 500,
    val startFromHome: Boolean = true
)

fun Step.describe(): String = when (type) {
    StepType.TAP -> "Tap ($x, $y)"
    StepType.LONG_PRESS -> "Long press ($x, $y) ${durationMs}ms"
    StepType.SWIPE -> "Swipe ($x,$y) → ($x2,$y2) ${durationMs}ms"
    StepType.WAIT -> "Wait ${durationMs}ms"
    StepType.CLICK_TEXT -> "Click \"$text\""
    StepType.CLICK_ID -> "Click id $text"
    StepType.TYPE_TEXT -> "Type \"$text\""
    StepType.OPEN_APP -> "Open app $text"
    StepType.BACK -> "Back"
    StepType.HOME -> "Home"
    StepType.RECENTS -> "Recent apps"
    StepType.NOTIFICATIONS -> "Open notification shade"
    StepType.SCROLL_FWD -> "Scroll forward"
    StepType.SCROLL_BACK -> "Scroll backward"
    StepType.WAIT_FOR_TEXT -> "Wait for \"$text\" (up to ${durationMs / 1000}s)"
    StepType.TOAST -> "Toast: $text"
}

fun Step.toJson(): JSONObject = JSONObject()
    .put("id", id).put("type", type.name)
    .put("x", x).put("y", y).put("x2", x2).put("y2", y2)
    .put("durationMs", durationMs).put("text", text)

fun stepFromJson(o: JSONObject): Step = Step(
    id = o.optString("id").ifBlank { UUID.randomUUID().toString() },
    type = runCatching { StepType.valueOf(o.getString("type")) }.getOrDefault(StepType.WAIT),
    x = o.optInt("x"), y = o.optInt("y"), x2 = o.optInt("x2"), y2 = o.optInt("y2"),
    durationMs = o.optLong("durationMs", 300), text = o.optString("text")
)

fun Script.toJson(): JSONObject = JSONObject()
    .put("id", id).put("name", name).put("repeat", repeat)
    .put("repeatDelayMs", repeatDelayMs).put("startFromHome", startFromHome)
    .put("steps", JSONArray().also { a -> steps.forEach { a.put(it.toJson()) } })

fun scriptFromJson(o: JSONObject): Script {
    val arr = o.optJSONArray("steps") ?: JSONArray()
    return Script(
        id = o.optString("id").ifBlank { UUID.randomUUID().toString() },
        name = o.optString("name", "Imported script"),
        steps = (0 until arr.length()).map { stepFromJson(arr.getJSONObject(it)) },
        repeat = o.optInt("repeat", 1),
        repeatDelayMs = o.optLong("repeatDelayMs", 500),
        startFromHome = o.optBoolean("startFromHome", true)
    )
}

class App : Application() {
    override fun onCreate() {
        super.onCreate()
        Repo.load(this)
    }
}

object Repo {
    val scripts = mutableStateListOf<Script>()

    private fun file(c: Context) = File(c.filesDir, "scripts.json")

    fun load(c: Context) {
        scripts.clear()
        runCatching {
            val f = file(c)
            if (!f.exists()) return
            val arr = JSONArray(f.readText())
            for (i in 0 until arr.length()) scripts.add(scriptFromJson(arr.getJSONObject(i)))
        }
    }

    fun save(c: Context) {
        runCatching {
            val arr = JSONArray()
            scripts.forEach { arr.put(it.toJson()) }
            file(c).writeText(arr.toString())
        }
    }

    fun upsert(c: Context, s: Script) {
        val i = scripts.indexOfFirst { it.id == s.id }
        if (i >= 0) scripts[i] = s else scripts.add(s)
        save(c)
    }

    fun delete(c: Context, id: String) {
        scripts.removeAll { it.id == id }
        save(c)
    }

    fun appendSteps(c: Context, id: String, steps: List<Step>) {
        val s = scripts.firstOrNull { it.id == id } ?: return
        upsert(c, s.copy(steps = s.steps + steps.map { it.copy(id = UUID.randomUUID().toString()) }))
    }
}

object Templates {
    val all: List<Script> get() = listOf(
        Script(
            name = "Auto-scroll feed", repeat = 30, startFromHome = false,
            steps = listOf(Step(type = StepType.SCROLL_FWD), Step(type = StepType.WAIT, durationMs = 2500))
        ),
        Script(
            name = "Tap clicker (edit x,y)", repeat = 100, startFromHome = false,
            steps = listOf(Step(type = StepType.TAP, x = 540, y = 1200), Step(type = StepType.WAIT, durationMs = 500))
        ),
        Script(
            name = "Peek notifications",
            steps = listOf(
                Step(type = StepType.NOTIFICATIONS),
                Step(type = StepType.WAIT, durationMs = 1500),
                Step(type = StepType.BACK)
            )
        ),
        Script(
            name = "Open Settings & scroll",
            steps = listOf(
                Step(type = StepType.OPEN_APP, text = "com.android.settings"),
                Step(type = StepType.WAIT, durationMs = 1500),
                Step(type = StepType.SCROLL_FWD),
                Step(type = StepType.WAIT, durationMs = 1000),
                Step(type = StepType.SCROLL_BACK),
                Step(type = StepType.HOME)
            )
        )
    )
}
