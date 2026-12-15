package com.example.autodroid

import android.accessibilityservice.AccessibilityService
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import org.json.JSONArray
import org.json.JSONObject
import java.util.Collections
import java.util.UUID

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme(colorScheme = if (isSystemInDarkTheme()) darkColorScheme() else lightColorScheme()) {
                Surface(Modifier.fillMaxSize()) { AppRoot() }
            }
        }
    }
}

private fun toast(c: Context, m: String) = Toast.makeText(c, m, Toast.LENGTH_SHORT).show()

@Composable
fun AppRoot() {
    var editingId by remember { mutableStateOf<String?>(null) }
    BackHandler(enabled = editingId != null) { editingId = null }
    val id = editingId
    if (id == null) HomeScreen(onOpen = { editingId = it })
    else EditorScreen(id, onBack = { editingId = null })
}

// ------------------------------------------------------------------ HOME

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(onOpen: (String) -> Unit) {
    val ctx = LocalContext.current
    var showTemplates by remember { mutableStateOf(false) }

    Scaffold(
        topBar = { TopAppBar(title = { Text("AutoDroid") }) },
        floatingActionButton = {
            ExtendedFloatingActionButton(onClick = {
                val s = Script(name = "New script")
                Repo.upsert(ctx, s)
                onOpen(s.id)
            }) { Text("+ New script") }
        }
    ) { pad ->
        LazyColumn(
            Modifier.padding(pad).padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            item { ServiceCard() }
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { showTemplates = true }) { Text("Templates") }
                    OutlinedButton(onClick = { importFromClipboard(ctx) }) { Text("Import JSON") }
                }
            }
            if (Repo.scripts.isEmpty()) {
                item { Text("No scripts yet. Tap “New script”, then Record or add steps manually.") }
            }
            items(Repo.scripts, key = { it.id }) { s -> ScriptCard(s, onOpen) }
            item { Spacer(Modifier.height(80.dp)) }
        }
    }

    if (showTemplates) {
        AlertDialog(
            onDismissRequest = { showTemplates = false },
            title = { Text("Prerecorded templates") },
            text = {
                Column {
                    Templates.all.forEach { t ->
                        TextButton(onClick = {
                            Repo.upsert(ctx, t.copy(id = UUID.randomUUID().toString()))
                            showTemplates = false
                            toast(ctx, "Added “${t.name}”")
                        }) { Text(t.name) }
                    }
                }
            },
            confirmButton = {},
            dismissButton = { TextButton(onClick = { showTemplates = false }) { Text("Close") } }
        )
    }
}

@Composable
fun ServiceCard() {
    val ctx = LocalContext.current
    val on = AutomationService.connected.value
    Card(
        colors = CardDefaults.cardColors(
            containerColor = if (on) MaterialTheme.colorScheme.secondaryContainer
            else MaterialTheme.colorScheme.errorContainer
        )
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                if (on) "Automation service is ON" else "Automation service is OFF",
                fontWeight = FontWeight.Bold
            )
            if (!on) {
                Text("Turn on AutoDroid in Accessibility settings so it can tap, swipe, type and record.")
                Button(onClick = {
                    ctx.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                }) { Text("Open accessibility settings") }
            }
        }
    }
}

@Composable
fun ScriptCard(s: Script, onOpen: (String) -> Unit) {
    val ctx = LocalContext.current
    var menu by remember { mutableStateOf(false) }
    val running = Runner.runningId == s.id

    Card(onClick = { onOpen(s.id) }, modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(start = 16.dp, top = 12.dp, bottom = 12.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(s.name, style = MaterialTheme.typography.titleMedium)
                Text(
                    "${s.steps.size} steps · repeat ${if (s.repeat == 0) "∞" else s.repeat.toString()}",
                    style = MaterialTheme.typography.bodySmall
                )
            }
            Button(onClick = { if (running) Runner.stop() else Runner.run(ctx, s) }) {
                Text(if (running) "Stop" else "Run")
            }
            Box {
                IconButton(onClick = { menu = true }) { Icon(Icons.Default.MoreVert, "More") }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(text = { Text("Duplicate") }, onClick = {
                        menu = false
                        Repo.upsert(ctx, s.copy(id = UUID.randomUUID().toString(), name = s.name + " copy"))
                    })
                    DropdownMenuItem(text = { Text("Copy as JSON") }, onClick = {
                        menu = false
                        val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        cm.setPrimaryClip(ClipData.newPlainText("script", s.toJson().toString(2)))
                        toast(ctx, "Script JSON copied")
                    })
                    DropdownMenuItem(text = { Text("Delete") }, onClick = {
                        menu = false
                        Repo.delete(ctx, s.id)
                    })
                }
            }
        }
    }
}

fun importFromClipboard(ctx: Context) {
    val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    val t = cm.primaryClip?.getItemAt(0)?.coerceToText(ctx)?.toString()?.trim().orEmpty()
    try {
        val list = if (t.startsWith("[")) {
            val a = JSONArray(t)
            (0 until a.length()).map { scriptFromJson(a.getJSONObject(it)) }
        } else listOf(scriptFromJson(JSONObject(t)))
        list.forEach { Repo.upsert(ctx, it.copy(id = UUID.randomUUID().toString())) }
        toast(ctx, "Imported ${list.size} script(s)")
    } catch (e: Exception) {
        toast(ctx, "Clipboard doesn't contain valid script JSON")
    }
}

// ------------------------------------------------------------------ EDITOR

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EditorScreen(id: String, onBack: () -> Unit) {
    val ctx = LocalContext.current
    val s = Repo.scripts.firstOrNull { it.id == id }
    if (s == null) {
        LaunchedEffect(Unit) { onBack() }
        return
    }
    var stepDialog by remember { mutableStateOf<Pair<Int, Step?>?>(null) }   // index (-1 = new)
    var showInsert by remember { mutableStateOf(false) }

    fun update(n: Script) = Repo.upsert(ctx, n)
    fun move(i: Int, j: Int) {
        if (j !in s.steps.indices) return
        val l = s.steps.toMutableList(); Collections.swap(l, i, j); update(s.copy(steps = l))
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Edit script") },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.Default.ArrowBack, "Back") } }
            )
        }
    ) { pad ->
        LazyColumn(
            Modifier.padding(pad).padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            item {
                OutlinedTextField(
                    value = s.name, onValueChange = { update(s.copy(name = it)) },
                    label = { Text("Script name") }, singleLine = true, modifier = Modifier.fillMaxWidth()
                )
            }
            item {
                var rep by remember(s.id) { mutableStateOf(s.repeat.toString()) }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    OutlinedTextField(
                        value = rep,
                        onValueChange = { v ->
                            rep = v.filter { it.isDigit() }.take(5)
                            update(s.copy(repeat = rep.toIntOrNull() ?: 1))
                        },
                        label = { Text("Repeat (0 = forever)") }, singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.weight(1f)
                    )
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("Start from Home", style = MaterialTheme.typography.labelSmall)
                        Switch(checked = s.startFromHome, onCheckedChange = { update(s.copy(startFromHome = it)) })
                    }
                }
            }
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    val running = Runner.runningId == s.id
                    Button(onClick = { if (running) Runner.stop() else Runner.run(ctx, s) }) {
                        Text(if (running) "Stop" else "Run")
                    }
                    Button(onClick = {
                        val svc = AutomationService.instance
                        if (svc == null) {
                            toast(ctx, "Enable the accessibility service first")
                        } else {
                            Runner.stop()
                            Recorder.start(s.id)
                            svc.showOverlay(true)
                            svc.performGlobalAction(AccessibilityService.GLOBAL_ACTION_HOME)
                            toast(ctx, "Recording… use the floating bar to stop")
                        }
                    }) { Text("● Record") }
                    OutlinedButton(onClick = { stepDialog = -1 to null }) { Text("+ Step") }
                }
            }
            item {
                OutlinedButton(onClick = { showInsert = true }) { Text("Insert steps from another script") }
            }
            if (s.steps.isEmpty()) item { Text("No steps yet.") }
            itemsIndexed(s.steps, key = { _, st -> st.id }) { i, st ->
                Card(Modifier.fillMaxWidth()) {
                    Row(Modifier.padding(start = 12.dp, top = 4.dp, bottom = 4.dp, end = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("${i + 1}.", Modifier.width(28.dp), style = MaterialTheme.typography.labelMedium)
                        Text(
                            st.describe(),
                            Modifier.weight(1f).clickable { stepDialog = i to st }.padding(vertical = 8.dp)
                        )
                        IconButton(onClick = { move(i, i - 1) }, modifier = Modifier.size(36.dp)) { Text("▲") }
                        IconButton(onClick = { move(i, i + 1) }, modifier = Modifier.size(36.dp)) { Text("▼") }
                        IconButton(onClick = { update(s.copy(steps = s.steps.filterIndexed { k, _ -> k != i })) }, modifier = Modifier.size(36.dp)) { Text("✕") }
                    }
                }
            }
            item { Spacer(Modifier.height(40.dp)) }
        }
    }

    stepDialog?.let { (idx, initial) ->
        StepDialog(
            initial = initial,
            onDismiss = { stepDialog = null },
            onSave = { st ->
                val l = s.steps.toMutableList()
                if (idx < 0) l.add(st) else l[idx] = st
                update(s.copy(steps = l))
                stepDialog = null
            }
        )
    }

    if (showInsert) {
        AlertDialog(
            onDismissRequest = { showInsert = false },
            title = { Text("Insert steps from…") },
            text = {
                LazyColumn(Modifier.heightIn(max = 400.dp)) {
                    items(Repo.scripts.filter { it.id != s.id }, key = { it.id }) { other ->
                        TextButton(onClick = {
                            update(s.copy(steps = s.steps + other.steps.map { it.copy(id = UUID.randomUUID().toString()) }))
                            showInsert = false
                        }) { Text("${other.name} (${other.steps.size} steps)") }
                    }
                }
            },
            confirmButton = {},
            dismissButton = { TextButton(onClick = { showInsert = false }) { Text("Close") } }
        )
    }
}

private fun defaultDuration(t: StepType): Long = when (t) {
    StepType.LONG_PRESS -> 800
    StepType.SWIPE -> 400
    StepType.WAIT -> 1000
    StepType.WAIT_FOR_TEXT -> 10000
    else -> 300
}

@Composable
private fun NumField(label: String, value: String, onChange: (String) -> Unit, modifier: Modifier = Modifier) {
    OutlinedTextField(
        value = value, onValueChange = { onChange(it.filter(Char::isDigit).take(7)) },
        label = { Text(label) }, singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        modifier = modifier
    )
}

@Composable
fun StepDialog(initial: Step?, onDismiss: () -> Unit, onSave: (Step) -> Unit) {
    var type by remember { mutableStateOf(initial?.type ?: StepType.TAP) }
    var x by remember { mutableStateOf((initial?.x ?: 0).toString()) }
    var y by remember { mutableStateOf((initial?.y ?: 0).toString()) }
    var x2 by remember { mutableStateOf((initial?.x2 ?: 0).toString()) }
    var y2 by remember { mutableStateOf((initial?.y2 ?: 0).toString()) }
    var dur by remember { mutableStateOf((initial?.durationMs ?: 300L).toString()) }
    var text by remember { mutableStateOf(initial?.text ?: "") }
    var typeMenu by remember { mutableStateOf(false) }
    var picker by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial == null) "Add step" else "Edit step") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Box {
                    OutlinedButton(onClick = { typeMenu = true }) { Text(type.label) }
                    DropdownMenu(expanded = typeMenu, onDismissRequest = { typeMenu = false }) {
                        StepType.values().forEach { t ->
                            DropdownMenuItem(text = { Text(t.label) }, onClick = {
                                type = t; dur = defaultDuration(t).toString(); typeMenu = false
                            })
                        }
                    }
                }
                if (type == StepType.TAP || type == StepType.LONG_PRESS || type == StepType.SWIPE) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        NumField("X", x, { x = it }, Modifier.weight(1f))
                        NumField("Y", y, { y = it }, Modifier.weight(1f))
                    }
                    Text("Pixels from top-left. Tip: Developer options → Pointer location shows coordinates.", style = MaterialTheme.typography.bodySmall)
                }
                if (type == StepType.SWIPE) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        NumField("End X", x2, { x2 = it }, Modifier.weight(1f))
                        NumField("End Y", y2, { y2 = it }, Modifier.weight(1f))
                    }
                }
                if (type in listOf(StepType.LONG_PRESS, StepType.SWIPE, StepType.WAIT, StepType.WAIT_FOR_TEXT)) {
                    NumField(if (type == StepType.WAIT_FOR_TEXT) "Timeout (ms)" else "Duration (ms)", dur, { dur = it }, Modifier.fillMaxWidth())
                }
                if (type in listOf(StepType.CLICK_TEXT, StepType.WAIT_FOR_TEXT, StepType.TYPE_TEXT, StepType.TOAST)) {
                    OutlinedTextField(text, { text = it }, label = { Text("Text") }, modifier = Modifier.fillMaxWidth())
                }
                if (type == StepType.CLICK_ID) {
                    OutlinedTextField(text, { text = it }, label = { Text("View id (com.app:id/name)") }, modifier = Modifier.fillMaxWidth())
                }
                if (type == StepType.OPEN_APP) {
                    OutlinedTextField(text, { text = it }, label = { Text("Package name") }, modifier = Modifier.fillMaxWidth())
                    OutlinedButton(onClick = { picker = true }) { Text("Pick installed app") }
                }
                if (type == StepType.CLICK_TEXT || type == StepType.CLICK_ID) {
                    Text("Fallback tap if the element isn't found (optional):", style = MaterialTheme.typography.bodySmall)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        NumField("X", x, { x = it }, Modifier.weight(1f))
                        NumField("Y", y, { y = it }, Modifier.weight(1f))
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                onSave(
                    Step(
                        id = initial?.id ?: UUID.randomUUID().toString(),
                        type = type,
                        x = x.toIntOrNull() ?: 0, y = y.toIntOrNull() ?: 0,
                        x2 = x2.toIntOrNull() ?: 0, y2 = y2.toIntOrNull() ?: 0,
                        durationMs = dur.toLongOrNull() ?: 300L,
                        text = text.trim()
                    )
                )
            }) { Text("Save") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )

    if (picker) AppPickerDialog(onDismiss = { picker = false }, onPick = { text = it; picker = false })
}

@Composable
fun AppPickerDialog(onDismiss: () -> Unit, onPick: (String) -> Unit) {
    val ctx = LocalContext.current
    val apps = remember {
        val pm = ctx.packageManager
        pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
            .map { it.loadLabel(pm).toString() to it.activityInfo.packageName }
            .distinctBy { it.second }
            .sortedBy { it.first.lowercase() }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Pick app") },
        text = {
            LazyColumn(Modifier.heightIn(max = 400.dp)) {
                items(apps) { (label, pkg) ->
                    Column(Modifier.fillMaxWidth().clickable { onPick(pkg) }.padding(vertical = 8.dp)) {
                        Text(label)
                        Text(pkg, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text("Close") } }
    )
}
