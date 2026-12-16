package com.example.autodroid

import android.Manifest
import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.media.projection.MediaProjectionManager
import android.os.BatteryManager
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

object Pal {
    val Navy = Color(0xFF111F3A)
    val Bar = Color(0xFF1B2F52)
    val Panel = Color(0xFF233E66)
    val Trig = Color(0xFFB3302E)
    val TrigDark = Color(0xFF7A2A2C)
    val Act = Color(0xFF2B63A8)
    val ActDark = Color(0xFF1E3E6B)
    val Con = Color(0xFF2E7D4F)
    val Amber = Color(0xFFB7791F)
    val Ok = Color(0xFF2E7D32)
    val Sub = Color(0xFFB8C7E0)
}

private val Scheme = darkColorScheme(
    primary = Color(0xFF4C9AFF), onPrimary = Color.White,
    background = Pal.Navy, onBackground = Color.White,
    surface = Pal.Bar, onSurface = Color.White,
    surfaceVariant = Pal.Panel, onSurfaceVariant = Pal.Sub,
    secondaryContainer = Pal.Act, onSecondaryContainer = Color.White,
    errorContainer = Pal.Trig, onErrorContainer = Color.White
)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme(colorScheme = Scheme) {
                Surface(Modifier.fillMaxSize(), color = Pal.Navy) { AppRoot() }
            }
        }
    }
}

fun toast(c: Context, m: String) = Toast.makeText(c, m, Toast.LENGTH_SHORT).show()

private fun fmtDate(ms: Long): String =
    SimpleDateFormat("d MMM yyyy", Locale.getDefault()).format(Date(ms))

// ============================================================ ROOT

@Composable
fun AppRoot() {
    val ctx = LocalContext.current
    var tab by remember { mutableStateOf(0) }
    var editingId by remember { mutableStateOf<String?>(null) }
    var pendingRecordId by remember { mutableStateOf<String?>(null) }

    val notifLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
    }

    val projLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        val id = pendingRecordId
        pendingRecordId = null
        val data = r.data
        if (id != null && r.resultCode == Activity.RESULT_OK && data != null) {
            Recorder.prepare(id, Prefs.exact(ctx))
            ContextCompat.startForegroundService(
                ctx,
                Intent(ctx, RecorderService::class.java).putExtra("code", r.resultCode).putExtra("data", data)
            )
        } else toast(ctx, "Screen recording permission was not granted")
    }

    val startRecord: (String) -> Unit = { id ->
        if (AutomationService.instance == null) {
            toast(ctx, "Enable the AutoDroid accessibility service first")
        } else {
            Runner.stop()
            if (Prefs.video(ctx)) {
                pendingRecordId = id
                val mpm = ctx.getSystemService(MediaProjectionManager::class.java)
                projLauncher.launch(mpm.createScreenCaptureIntent())
            } else {
                Recorder.prepare(id, Prefs.exact(ctx))
                Recorder.activate("")
            }
        }
    }

    BackHandler(enabled = editingId != null) { editingId = null }
    val id = editingId
    if (id != null) EditorScreen(id, onBack = { editingId = null }, onRecord = startRecord)
    else MainTabs(tab, { tab = it }, { editingId = it }, startRecord)
}

private fun newMacro(ctx: Context): Macro {
    val m = Macro(name = "Macro ${Repo.macros.size + 1}")
    Repo.upsert(ctx, m, touch = false)
    return m
}

@Composable
fun MainTabs(tab: Int, onTab: (Int) -> Unit, onOpen: (String) -> Unit, onRecord: (String) -> Unit) {
    val ctx = LocalContext.current
    Scaffold(
        containerColor = Pal.Navy,
        bottomBar = {
            NavigationBar(containerColor = Pal.Bar) {
                listOf("⌂" to "Home", "☰" to "Macros", "❏" to "Templates", "⚙" to "Settings")
                    .forEachIndexed { i, (icon, label) ->
                        NavigationBarItem(
                            selected = tab == i, onClick = { onTab(i) },
                            icon = { Text(icon, fontSize = 20.sp) }, label = { Text(label) }
                        )
                    }
            }
        },
        floatingActionButton = {
            if (tab == 1) FloatingActionButton(
                onClick = { onOpen(newMacro(ctx).id) },
                containerColor = Color.White, contentColor = Pal.Navy
            ) { Text("+", fontSize = 28.sp) }
        }
    ) { pad ->
        Box(Modifier.padding(pad)) {
            when (tab) {
                0 -> HomeTab(onOpen, onRecord, onGoMacros = { onTab(1) }, onGoTemplates = { onTab(2) })
                1 -> MacrosTab(onOpen)
                2 -> TemplatesTab()
                else -> SettingsTab()
            }
        }
    }
}

// ============================================================ SHARED BITS

@Composable
fun Header(
    title: String,
    count: Int? = null,
    onBack: (() -> Unit)? = null,
    onTitleClick: (() -> Unit)? = null,
    actions: @Composable RowScope.() -> Unit = {}
) {
    Row(
        Modifier.fillMaxWidth().background(Pal.Bar).padding(horizontal = 8.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (onBack != null) TextButton(onClick = onBack) { Text("←", fontSize = 22.sp, color = Color.White) }
        else Spacer(Modifier.width(8.dp))
        Text(
            title, fontSize = 22.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = (if (onTitleClick != null) Modifier.clickable(onClick = onTitleClick) else Modifier)
                .weight(1f, fill = false)
        )
        if (count != null) {
            Spacer(Modifier.width(8.dp))
            Box(Modifier.clip(CircleShape).background(Pal.Panel).padding(horizontal = 10.dp, vertical = 2.dp)) {
                Text("$count", fontSize = 13.sp)
            }
        }
        Spacer(Modifier.weight(1f))
        actions()
    }
}

@Composable
fun Tile(label: String, icon: String, color: Color, modifier: Modifier, onClick: () -> Unit) {
    Card(
        onClick = onClick, modifier = modifier.height(104.dp),
        colors = CardDefaults.cardColors(containerColor = color)
    ) {
        Column(Modifier.fillMaxSize().padding(12.dp), verticalArrangement = Arrangement.SpaceBetween) {
            Text(icon, fontSize = 26.sp)
            Text(label, fontWeight = FontWeight.Medium)
        }
    }
}

fun exportAll(ctx: Context) {
    val arr = JSONArray()
    Repo.macros.forEach { arr.put(it.toJson()) }
    val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    cm.setPrimaryClip(ClipData.newPlainText("macros", arr.toString(2)))
    toast(ctx, "${Repo.macros.size} macros copied as JSON")
}

fun importFromClipboard(ctx: Context) {
    val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    val t = cm.primaryClip?.getItemAt(0)?.coerceToText(ctx)?.toString()?.trim().orEmpty()
    try {
        val list = if (t.startsWith("[")) {
            val a = JSONArray(t)
            (0 until a.length()).map { macroFromJson(a.getJSONObject(it)) }
        } else listOf(macroFromJson(JSONObject(t)))
        list.forEach { m ->
            Repo.upsert(
                ctx,
                m.copy(id = UUID.randomUUID().toString(), actions = m.actions.map { it.copy(clip = "", clipMs = -1) })
            )
        }
        toast(ctx, "Imported ${list.size} macro(s)")
    } catch (e: Exception) {
        toast(ctx, "Clipboard doesn't contain valid macro JSON")
    }
}

// ============================================================ HOME

@Composable
fun SectionTitle(title: String, action: String? = null, onAction: (() -> Unit)? = null) {
    Row(Modifier.fillMaxWidth().padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, fontWeight = FontWeight.Bold, fontSize = 15.sp, color = Pal.Sub)
        Spacer(Modifier.weight(1f))
        if (action != null && onAction != null) {
            Text(action, fontSize = 13.sp, color = Color(0xFF4C9AFF), modifier = Modifier.clickable(onClick = onAction))
        }
    }
}

@Composable
fun HomeTab(onOpen: (String) -> Unit, onRecord: (String) -> Unit, onGoMacros: () -> Unit, onGoTemplates: () -> Unit) {
    val ctx = LocalContext.current
    val on = AutomationService.connected.value
    val macros = Repo.macros
    val enabledCount = macros.count { it.enabled }
    val recent = macros.sortedByDescending { maxOf(it.lastRun, it.edited) }.take(4)
    val battery = remember {
        val i = ctx.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val level = i?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = i?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
        val charging = i?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) == BatteryManager.BATTERY_STATUS_CHARGING
        val pct = if (level >= 0 && scale > 0) level * 100 / scale else -1
        pct to charging
    }
    fun openA11y() = ctx.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))

    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().background(Pal.Bar).padding(start = 12.dp, end = 8.dp, top = 10.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("AUTODROID", fontSize = 22.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.weight(1f))
            Box(
                Modifier.clip(RoundedCornerShape(50)).background(if (on) Pal.Ok else Color(0xFF555B66))
                    .clickable { openA11y() }.padding(horizontal = 12.dp, vertical = 6.dp)
            ) { Text(if (on) "● Enabled" else "● Disabled", fontSize = 13.sp) }
        }
        Column(
            Modifier.verticalScroll(rememberScrollState()).padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (!on) {
                Card(
                    onClick = { openA11y() }, modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = Pal.Trig)
                ) {
                    Column(Modifier.padding(16.dp)) {
                        Text("⏻  AutoDroid is currently disabled", fontWeight = FontWeight.Bold, fontSize = 17.sp)
                        Text("Tap to turn on the accessibility service so macros can tap, swipe, type and record.", fontSize = 13.sp)
                    }
                }
            }

            SectionTitle("Quick actions")
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Tile("Add Macro", "+", Color(0xFF2B63A8), Modifier.weight(1f)) { onOpen(newMacro(ctx).id) }
                Tile("Record", "●", Color(0xFFC0502B), Modifier.weight(1f)) {
                    val m = newMacro(ctx)
                    onRecord(m.id)
                }
                Tile("Templates", "❏", Color(0xFF1F8A70), Modifier.weight(1f)) { onGoTemplates() }
                Tile("Macros", "☰", Color(0xFF6A4FB3), Modifier.weight(1f)) { onGoMacros() }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                HomeActionChip("Import", "⇩", Modifier.weight(1f)) { importFromClipboard(ctx) }
                HomeActionChip("Export all", "⇧", Modifier.weight(1f)) { exportAll(ctx) }
            }

            SectionTitle("Status")
            Card(
                onClick = { if (!on) openA11y() }, modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = Pal.Panel)
            ) {
                Row(
                    Modifier.fillMaxWidth().padding(14.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    StatusStat(
                        if (on) "●" else "○", if (on) "Service on" else "Service off",
                        if (on) Pal.Ok else Pal.Trig, Modifier.weight(1f)
                    )
                    StatusStat("☰", "$enabledCount/${macros.size} on", Color(0xFF4C9AFF), Modifier.weight(1f))
                    StatusStat(
                        if (battery.second) "⚡" else "▮",
                        if (battery.first >= 0) "${battery.first}% battery" else "Battery —",
                        Pal.Amber, Modifier.weight(1f)
                    )
                }
            }

            val issues = when {
                !on -> "Accessibility service is disabled – macros cannot run."
                macros.isEmpty() -> "No macros yet – tap Add Macro or Record to get started."
                else -> null
            }
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = if (issues == null) Color(0xFF1D4A33) else Color(0xFF5A4A1F))
            ) {
                Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(if (issues == null) "✓" else "!", fontSize = 18.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text("Health check", fontWeight = FontWeight.Medium, fontSize = 14.sp)
                        Text(
                            issues ?: "Everything looks good",
                            fontSize = 12.sp, color = Pal.Sub
                        )
                    }
                    if (issues != null) TextButton(onClick = { if (!on) openA11y() else onGoMacros() }) {
                        Text(if (!on) "Fix" else "View")
                    }
                }
            }

            SectionTitle("Recent macros", "See all", onGoMacros)
            if (recent.isEmpty()) {
                Card(modifier = Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = Pal.Panel)) {
                    Text(
                        "No macros yet. Create one with Add Macro or Record on the Home screen.",
                        fontSize = 13.sp, color = Pal.Sub, modifier = Modifier.padding(14.dp)
                    )
                }
            } else {
                recent.forEach { m ->
                    val running = Runner.runningId == m.id
                    Card(
                        onClick = { onOpen(m.id) }, modifier = Modifier.fillMaxWidth(),
                        colors = CardDefaults.cardColors(containerColor = Pal.Panel)
                    ) {
                        Row(
                            Modifier.fillMaxWidth().padding(start = 14.dp, end = 6.dp, top = 10.dp, bottom = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(m.name, fontWeight = FontWeight.Medium, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(
                                    "⏻ ${m.triggerSummary()}",
                                    fontSize = 12.sp, color = Pal.Sub, maxLines = 1, overflow = TextOverflow.Ellipsis
                                )
                            }
                            TextButton(onClick = {
                                if (running) Runner.stop() else Runner.run(ctx, m)
                            }) { Text(if (running) "■ Stop" else "▶ Run") }
                        }
                    }
                }
            }

            SectionTitle("New templates", "See all", onGoTemplates)
            val spotlight = Templates.all.firstOrNull()
            if (spotlight != null) {
                Card(
                    onClick = onGoTemplates, modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = Color(0xFF1F8A70))
                ) {
                    Column(Modifier.padding(14.dp)) {
                        Text(spotlight.name, fontWeight = FontWeight.Medium, fontSize = 16.sp)
                        Text(spotlight.actionSummary(), fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Text("Tap to browse ${Templates.all.size} templates", fontSize = 12.sp, color = Color(0xFFD6F5EC), modifier = Modifier.padding(top = 6.dp))
                    }
                }
            }

            Text(
                "Tip: Use the power pill in the top bar to jump to accessibility settings and turn AutoDroid on or off.",
                fontSize = 12.sp, color = Pal.Sub
            )
        }
    }
}

@Composable
fun HomeActionChip(label: String, icon: String, modifier: Modifier, onClick: () -> Unit) {
    Row(
        modifier.clip(RoundedCornerShape(10.dp)).background(Pal.Panel).clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(icon, fontSize = 16.sp)
        Spacer(Modifier.width(8.dp))
        Text(label, fontSize = 13.sp, fontWeight = FontWeight.Medium)
    }
}

@Composable
fun StatusStat(icon: String, label: String, color: Color, modifier: Modifier) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(icon, fontSize = 20.sp, color = color)
        Spacer(Modifier.height(2.dp))
        Text(label, fontSize = 12.sp, color = Pal.Sub, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

// ============================================================ MACROS

@Composable
fun MacrosTab(onOpen: (String) -> Unit) {
    Column(Modifier.fillMaxSize()) {
        Header("Macros", count = Repo.macros.size)
        LazyColumn(
            contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 12.dp, bottom = 88.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (Repo.macros.isEmpty()) {
                item { Text("No macros yet. Tap + to create one, or use Record Macro on the Home tab.", color = Pal.Sub) }
            }
            items(Repo.macros, key = { it.id }) { m -> MacroCard(m, onOpen) }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun MacroCard(m: Macro, onOpen: (String) -> Unit) {
    val ctx = LocalContext.current
    var menu by remember { mutableStateOf(false) }
    val running = Runner.runningId == m.id
    val dates = (if (m.lastRun > 0) "Ran ${fmtDate(m.lastRun)} · " else "") + "Edited ${fmtDate(m.edited)}"

    Box {
        Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Pal.Panel)
                .combinedClickable(onClick = { onOpen(m.id) }, onLongClick = { menu = true })
        ) {
            Row(
                Modifier.padding(start = 14.dp, top = 10.dp, end = 8.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f)) {
                    Text(m.name, fontSize = 18.sp, fontWeight = FontWeight.Medium)
                    Text(dates, fontSize = 12.sp, color = Pal.Sub)
                }
                Switch(checked = m.enabled, onCheckedChange = { Repo.upsert(ctx, m.copy(enabled = it), touch = false) })
            }
            Box(Modifier.fillMaxWidth().background(Pal.TrigDark).padding(horizontal = 14.dp, vertical = 8.dp)) {
                Text("⏻  ${m.triggerSummary()}", fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Box(Modifier.fillMaxWidth().background(Pal.ActDark).padding(horizontal = 14.dp, vertical = 8.dp)) {
                Text("▶  ${m.actionSummary()}", fontSize = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
            DropdownMenuItem(text = { Text(if (running) "Stop" else "Run now") }, onClick = {
                menu = false
                if (running) Runner.stop() else Runner.run(ctx, m)
            })
            DropdownMenuItem(text = { Text("Duplicate") }, onClick = {
                menu = false
                Repo.upsert(
                    ctx,
                    m.copy(
                        id = UUID.randomUUID().toString(), name = m.name + " copy", enabled = false,
                        actions = m.actions.map { it.copy(id = UUID.randomUUID().toString()) }
                    )
                )
            })
            DropdownMenuItem(text = { Text("Copy as JSON") }, onClick = {
                menu = false
                val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                cm.setPrimaryClip(ClipData.newPlainText("macro", m.toJson().toString(2)))
                toast(ctx, "Macro JSON copied")
            })
            DropdownMenuItem(text = { Text("Delete") }, onClick = {
                menu = false
                Repo.delete(ctx, m.id)
            })
        }
    }
}

// ============================================================ TEMPLATES & SETTINGS

@Composable
fun TemplatesTab() {
    val ctx = LocalContext.current
    val list = remember { Templates.all }
    Column(Modifier.fillMaxSize()) {
        Header("Templates", count = list.size)
        LazyColumn(contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            items(list, key = { it.id }) { t ->
                Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Pal.Panel).padding(14.dp)) {
                    Text(t.name, fontSize = 17.sp, fontWeight = FontWeight.Medium)
                    Text(t.actionSummary(), fontSize = 13.sp, color = Pal.Sub, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Spacer(Modifier.height(8.dp))
                    Button(onClick = {
                        Repo.upsert(
                            ctx,
                            t.copy(
                                id = UUID.randomUUID().toString(),
                                actions = t.actions.map { it.copy(id = UUID.randomUUID().toString()) },
                                triggers = t.triggers.map { it.copy(id = UUID.randomUUID().toString()) }
                            )
                        )
                        toast(ctx, "Added “${t.name}” to Macros")
                    }) { Text("Add to my macros") }
                }
            }
        }
    }
}

@Composable
fun SettingsTab() {
    val ctx = LocalContext.current
    var video by remember { mutableStateOf(Prefs.video(ctx)) }
    var exact by remember { mutableStateOf(Prefs.exact(ctx)) }
    Column(Modifier.fillMaxSize()) {
        Header("Settings")
        Column(
            Modifier.verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Text("Recording", fontWeight = FontWeight.Bold, color = Pal.Sub)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Record screen video")
                    Text("Saves an MP4 while you record and attaches a thumbnail to every action.", fontSize = 12.sp, color = Pal.Sub)
                }
                Switch(checked = video, onCheckedChange = { video = it; Prefs.setVideo(ctx, it) })
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Capture exact touches")
                    Text(
                        "On: records x,y taps, long clicks and swipe gestures (like MacroDroid's coordinate steps). " +
                            "Off: records smart steps – click by text/id, input text, scroll.",
                        fontSize = 12.sp, color = Pal.Sub
                    )
                }
                Switch(checked = exact, onCheckedChange = { exact = it; Prefs.setExact(ctx, it) })
            }
            HorizontalDivider(color = Pal.Panel)
            Text("Service", fontWeight = FontWeight.Bold, color = Pal.Sub)
            Button(onClick = {
                ctx.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }) { Text("Open accessibility settings") }
            Text(
                "If macros stop working after a while, exclude AutoDroid from battery optimisation " +
                    "(App info → Battery → Unrestricted).",
                fontSize = 12.sp, color = Pal.Sub
            )
        }
    }
}
