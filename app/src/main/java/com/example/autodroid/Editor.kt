package com.example.autodroid

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.os.Build
import android.widget.MediaController
import android.widget.VideoView
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

object ActionClip {
    var items: List<Action> = emptyList()
}

data class ActionDlg(val index: Int, val initial: Action?, val replace: Boolean)

// ============================================================ EDITOR SCREEN

@OptIn(ExperimentalFoundationApi::class, ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun EditorScreen(id: String, onBack: () -> Unit, onRecord: (String) -> Unit) {
    val ctx = LocalContext.current
    val m = Repo.find(id)
    if (m == null) {
        LaunchedEffect(Unit) { onBack() }
        return
    }

    var actionDlg by remember { mutableStateOf<ActionDlg?>(null) }
    var menuIdx by remember { mutableStateOf<Int?>(null) }
    var commentIdx by remember { mutableStateOf<Int?>(null) }
    var trigDlg by remember { mutableStateOf<Pair<Int, Trigger?>?>(null) }
    var conDlg by remember { mutableStateOf<Pair<Int, Constraint?>?>(null) }
    var rename by remember { mutableStateOf(false) }
    var recDlg by remember { mutableStateOf(false) }
    var runDlg by remember { mutableStateOf(false) }
    var options by remember { mutableStateOf(false) }
    var reorder by remember { mutableStateOf(false) }
    var playing by remember { mutableStateOf<Pair<String, Long>?>(null) }

    fun upd(n: Macro) = Repo.upsert(ctx, n)
    fun swap(i: Int, j: Int) {
        if (j !in m.actions.indices) return
        val l = m.actions.toMutableList()
        val t = l[i]; l[i] = l[j]; l[j] = t
        upd(m.copy(actions = l))
    }

    val clips = m.actions.map { it.clip }.filter { it.isNotEmpty() && File(it).exists() }.distinct()
    val running = Runner.runningId == m.id
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior(rememberTopAppBarState())

    Scaffold(
        containerColor = Pal.Navy,
        floatingActionButton = {
            FloatingActionButton(onClick = onBack, containerColor = Color.White, contentColor = Pal.Navy) {
                Text("✓", fontSize = 24.sp)
            }
        }
    ) { pad ->
        Column(Modifier.padding(pad).nestedScroll(scrollBehavior.nestedScrollConnection)) {
            Header(
                m.name,
                subtitle = "${m.triggers.size} triggers · ${m.actions.size} actions · ${m.constraints.size} constraints",
                onBack = onBack,
                onTitleClick = { rename = true },
                scrollBehavior = scrollBehavior
            ) {
                IconButton(onClick = { recDlg = true }) {
                    Icon(
                        painterResource(R.drawable.ic_record), "Record",
                        tint = Color(0xFFFF5252), modifier = Modifier.size(22.dp)
                    )
                }
                IconButton(onClick = { if (running) Runner.stop() else Runner.run(ctx, m) }) {
                    Icon(
                        painterResource(if (running) R.drawable.ic_stop else R.drawable.ic_play),
                        if (running) "Stop" else "Run",
                        tint = Color.White, modifier = Modifier.size(22.dp)
                    )
                }
                Box {
                    IconButton(onClick = { options = true }) {
                        Icon(
                            painterResource(R.drawable.ic_more_vertical), "More",
                            tint = Color.White, modifier = Modifier.size(22.dp)
                        )
                    }
                    DropdownMenu(expanded = options, onDismissRequest = { options = false }) {
                        DropdownMenuItem(text = { Text("Run settings") }, onClick = { options = false; runDlg = true })
                        DropdownMenuItem(text = { Text("Copy as JSON") }, onClick = {
                            options = false
                            val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                            cm.setPrimaryClip(ClipData.newPlainText("macro", m.toJson().toString(2)))
                            toast(ctx, "Macro JSON copied")
                        })
                        DropdownMenuItem(text = { Text("Delete macro") }, onClick = {
                            options = false
                            Repo.delete(ctx, m.id)
                            onBack()
                        })
                    }
                }
            }

            LazyColumn(
                contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 12.dp, bottom = 96.dp),
                verticalArrangement = Arrangement.spacedBy(0.dp)
            ) {
                item {
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                            .background(if (m.enabled) Pal.Ok else Pal.Amber)
                            .padding(horizontal = 16.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(if (m.enabled) "ENABLED" else "DISABLED", fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                        Switch(checked = m.enabled, onCheckedChange = { upd(m.copy(enabled = it)) })
                    }
                    Spacer(Modifier.height(12.dp))
                }

                // ---------------- Triggers
                item { SectionHeader("Triggers", m.triggers.size, Pal.Trig, onAdd = { trigDlg = -1 to null }) }
                if (m.triggers.isEmpty()) item { PanelNote("No triggers – use ▶ to run it, or add one.") }
                itemsIndexed(m.triggers, key = { _, t -> t.id }) { i, t ->
                    InfoRow("⏻", Pal.Trig, t.title(), t.subtitle()) { trigDlg = i to t }
                }
                item { Spacer(Modifier.height(14.dp)) }

                // ---------------- Actions
                item {
                    SectionHeader("Actions", m.actions.size, Pal.Act, onAdd = {
                        actionDlg = ActionDlg(m.actions.size, null, false)
                    }) {
                        TextButton(onClick = { reorder = !reorder }) {
                            Text("↕", fontSize = 20.sp, color = if (reorder) Color(0xFFFFC857) else Color.White)
                        }
                    }
                }
                if (clips.isNotEmpty()) {
                    item {
                        Column(Modifier.fillMaxWidth().background(Pal.ActDark).padding(horizontal = 12.dp, vertical = 6.dp)) {
                            Text("Screen recordings", fontSize = 12.sp, color = Pal.Sub)
                            Row {
                                clips.forEachIndexed { k, c ->
                                    TextButton(onClick = { playing = c to 0L }) { Text("▶ Recording ${k + 1}") }
                                }
                            }
                        }
                    }
                }
                if (m.actions.isEmpty()) item { PanelNote("No actions yet. Tap + or press ● to record some.") }
                itemsIndexed(m.actions, key = { _, a -> a.id }) { i, a ->
                    ActionRow(
                        a, reorder,
                        onClick = { actionDlg = ActionDlg(i, a, true) },
                        onLongClick = { menuIdx = i },
                        onUp = { swap(i, i - 1) },
                        onDown = { swap(i, i + 1) },
                        onThumb = { playing = a.clip to (a.clipMs - 800).coerceAtLeast(0) }
                    )
                }
                item { Spacer(Modifier.height(14.dp)) }

                // ---------------- Constraints
                item { SectionHeader("Constraints", m.constraints.size, Pal.Con, onAdd = { conDlg = -1 to null }) }
                if (m.constraints.isEmpty()) item { PanelNote("No constraints. (They are checked when a trigger starts the macro.)") }
                itemsIndexed(m.constraints, key = { _, c -> c.id }) { i, c ->
                    InfoRow("✓", Pal.Con, c.title(), c.subtitle()) { conDlg = i to c }
                }
            }
        }
    }

    // ---------------- dialogs

    actionDlg?.let { d ->
        ActionDialog(
            initial = d.initial,
            onDismiss = { actionDlg = null },
            onSave = { a ->
                val l = m.actions.toMutableList()
                if (d.replace) l[d.index] = a else l.add(d.index.coerceIn(0, l.size), a)
                upd(m.copy(actions = l))
                actionDlg = null
            }
        )
    }

    menuIdx?.let { i ->
        val a = m.actions.getOrNull(i)
        if (a == null) menuIdx = null else {
            val entries = buildList<Pair<String, () -> Unit>> {
                add("⚙  Configure" to { menuIdx = null; actionDlg = ActionDlg(i, a, true) })
                add("▶  Test action" to { menuIdx = null; Runner.test(ctx, listOf(a)) })
                add("⏵  Test actions from here" to { menuIdx = null; Runner.test(ctx, m.actions.drop(i)) })
                add("✎  Add label/comment" to { menuIdx = null; commentIdx = i })
                add("＋  Add action above" to { menuIdx = null; actionDlg = ActionDlg(i, null, false) })
                add("✂  Cut" to {
                    ActionClip.items = listOf(a)
                    upd(m.copy(actions = m.actions.filterIndexed { k, _ -> k != i }))
                    menuIdx = null
                })
                add("⧉  Copy" to { ActionClip.items = listOf(a); menuIdx = null; toast(ctx, "Copied") })
                if (ActionClip.items.isNotEmpty()) {
                    add("⎗  Paste below" to {
                        val ins = ActionClip.items.map { it.copy(id = UUID.randomUUID().toString()) }
                        val l = m.actions.toMutableList()
                        l.addAll(i + 1, ins)
                        upd(m.copy(actions = l))
                        menuIdx = null
                    })
                }
                add("🗑  Delete" to {
                    upd(m.copy(actions = m.actions.filterIndexed { k, _ -> k != i }))
                    menuIdx = null
                })
                add((if (a.enabled) "⊘  Disable" else "✔  Enable") to {
                    upd(m.copy(actions = m.actions.mapIndexed { k, x -> if (k == i) x.copy(enabled = !x.enabled) else x }))
                    menuIdx = null
                })
            }
            AlertDialog(
                onDismissRequest = { menuIdx = null },
                title = { Text(a.title()) },
                text = {
                    Column(Modifier.verticalScroll(rememberScrollState())) {
                        entries.forEach { (label, fn) ->
                            Text(label, Modifier.fillMaxWidth().clickable { fn() }.padding(vertical = 12.dp))
                        }
                    }
                },
                confirmButton = {},
                dismissButton = { TextButton(onClick = { menuIdx = null }) { Text("Close") } }
            )
        }
    }

    commentIdx?.let { i ->
        var t by remember(i) { mutableStateOf(m.actions.getOrNull(i)?.label.orEmpty()) }
        AlertDialog(
            onDismissRequest = { commentIdx = null },
            title = { Text("Label / comment") },
            text = { OutlinedTextField(t, { t = it }, modifier = Modifier.fillMaxWidth()) },
            confirmButton = {
                TextButton(onClick = {
                    upd(m.copy(actions = m.actions.mapIndexed { k, x -> if (k == i) x.copy(label = t.trim()) else x }))
                    commentIdx = null
                }) { Text("OK") }
            },
            dismissButton = { TextButton(onClick = { commentIdx = null }) { Text("Cancel") } }
        )
    }

    trigDlg?.let { (i, t) ->
        TriggerDialog(
            initial = t, onDismiss = { trigDlg = null },
            onDelete = if (t != null) ({ upd(m.copy(triggers = m.triggers.filterIndexed { k, _ -> k != i })); trigDlg = null }) else null,
            onSave = { n ->
                val l = m.triggers.toMutableList()
                if (i < 0) l.add(n) else l[i] = n
                upd(m.copy(triggers = l)); trigDlg = null
            }
        )
    }

    conDlg?.let { (i, c) ->
        ConstraintDialog(
            initial = c, onDismiss = { conDlg = null },
            onDelete = if (c != null) ({ upd(m.copy(constraints = m.constraints.filterIndexed { k, _ -> k != i })); conDlg = null }) else null,
            onSave = { n ->
                val l = m.constraints.toMutableList()
                if (i < 0) l.add(n) else l[i] = n
                upd(m.copy(constraints = l)); conDlg = null
            }
        )
    }

    if (rename) {
        var t by remember { mutableStateOf(m.name) }
        AlertDialog(
            onDismissRequest = { rename = false },
            title = { Text("Macro name") },
            text = { OutlinedTextField(t, { t = it }, singleLine = true, modifier = Modifier.fillMaxWidth()) },
            confirmButton = {
                TextButton(onClick = { upd(m.copy(name = t.trim().ifBlank { m.name })); rename = false }) { Text("OK") }
            },
            dismissButton = { TextButton(onClick = { rename = false }) { Text("Cancel") } }
        )
    }

    if (runDlg) {
        var rep by remember { mutableStateOf(m.repeat.toString()) }
        var delayMs by remember { mutableStateOf(m.repeatDelayMs.toString()) }
        var home by remember { mutableStateOf(m.startFromHome) }
        AlertDialog(
            onDismissRequest = { runDlg = false },
            title = { Text("Run settings") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    NumField("Repeat (0 = forever)", rep, { rep = it }, Modifier.fillMaxWidth())
                    NumField("Delay between repeats (ms)", delayMs, { delayMs = it }, Modifier.fillMaxWidth())
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Go to Home screen first", Modifier.weight(1f))
                        Switch(checked = home, onCheckedChange = { home = it })
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    upd(m.copy(repeat = rep.toIntOrNull() ?: 1, repeatDelayMs = delayMs.toLongOrNull() ?: 500, startFromHome = home))
                    runDlg = false
                }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { runDlg = false }) { Text("Cancel") } }
        )
    }

    if (recDlg) {
        var video by remember { mutableStateOf(Prefs.video(ctx)) }
        var exact by remember { mutableStateOf(Prefs.exact(ctx)) }
        AlertDialog(
            onDismissRequest = { recDlg = false },
            title = { Text("Record actions") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        "You'll be sent to the Home screen with a floating bar. Do your steps, then tap ■ Stop. " +
                            "New actions are added to the end of this macro.",
                        fontSize = 13.sp
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Record screen video", Modifier.weight(1f))
                        Switch(checked = video, onCheckedChange = { video = it; Prefs.setVideo(ctx, it) })
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Capture exact touches (x,y)", Modifier.weight(1f))
                        Switch(checked = exact, onCheckedChange = { exact = it; Prefs.setExact(ctx, it) })
                    }
                }
            },
            confirmButton = { Button(onClick = { recDlg = false; onRecord(m.id) }) { Text("Start recording") } },
            dismissButton = { TextButton(onClick = { recDlg = false }) { Text("Cancel") } }
        )
    }

    playing?.let { (path, ms) -> VideoDialog(path, ms) { playing = null } }
}

// ============================================================ ROW / SECTION PIECES

@Composable
fun SectionHeader(
    title: String, count: Int, color: Color, onAdd: () -> Unit,
    extra: @Composable RowScope.() -> Unit = {}
) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(topStart = 12.dp, topEnd = 12.dp)).background(color)
            .padding(start = 16.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(title, fontWeight = FontWeight.Bold, fontSize = 18.sp)
        Spacer(Modifier.width(8.dp))
        Box(Modifier.clip(CircleShape).background(Color(0x33FFFFFF)).padding(horizontal = 8.dp, vertical = 2.dp)) {
            Text("$count", fontSize = 12.sp)
        }
        Spacer(Modifier.weight(1f))
        extra()
        Box(
            Modifier.size(38.dp).clip(CircleShape).background(Color(0x33FFFFFF)).clickable(onClick = onAdd),
            contentAlignment = Alignment.Center
        ) { Text("+", fontSize = 22.sp) }
    }
}

@Composable
fun PanelNote(text: String) {
    Box(Modifier.fillMaxWidth().background(Pal.Panel).padding(16.dp)) {
        Text(text, fontSize = 13.sp, color = Pal.Sub)
    }
}

@Composable
fun IconCircle(icon: String, color: Color, modifier: Modifier = Modifier) {
    Box(modifier.size(40.dp).clip(CircleShape).background(color), contentAlignment = Alignment.Center) {
        Text(icon, fontSize = 16.sp)
    }
}

@Composable
fun InfoRow(icon: String, color: Color, title: String, subtitle: String, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().background(Pal.Panel).clickable(onClick = onClick).padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        IconCircle(icon, color)
        Spacer(Modifier.width(12.dp))
        Column {
            Text(title, fontWeight = FontWeight.Medium)
            if (subtitle.isNotBlank()) Text(subtitle, fontSize = 13.sp, color = Pal.Sub)
        }
    }
    HorizontalDivider(color = Pal.Bar)
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ActionRow(
    a: Action, reorder: Boolean,
    onClick: () -> Unit, onLongClick: () -> Unit,
    onUp: () -> Unit, onDown: () -> Unit, onThumb: () -> Unit
) {
    val alpha = if (a.enabled) 1f else 0.4f
    Row(
        Modifier.fillMaxWidth().background(Pal.Panel)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        IconCircle(a.type.icon, Pal.Act, Modifier.alpha(alpha))
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f).alpha(alpha)) {
            Text(a.title(), fontWeight = FontWeight.Medium)
            val sub = a.subtitle()
            if (sub.isNotBlank()) Text(sub, fontSize = 13.sp, color = Pal.Sub)
            if (a.label.isNotBlank()) {
                Text("# ${a.label}", fontSize = 12.sp, fontStyle = FontStyle.Italic, color = Color(0xFFFFC857))
            }
        }
        if (a.clip.isNotEmpty() && a.clipMs >= 0 && File(a.clip).exists()) {
            Thumb(a.clip, a.clipMs, onThumb)
            Spacer(Modifier.width(6.dp))
        }
        if (reorder) {
            Column {
                IconButton(onClick = onUp, modifier = Modifier.size(32.dp)) { Text("▲") }
                IconButton(onClick = onDown, modifier = Modifier.size(32.dp)) { Text("▼") }
            }
        }
    }
    HorizontalDivider(color = Pal.Bar)
}

// ============================================================ VIDEO THUMBNAILS & PLAYER

object ThumbCache {
    val map = HashMap<String, ImageBitmap>()
}

@Composable
fun Thumb(path: String, ms: Long, onClick: () -> Unit) {
    val key = "$path@$ms"
    val bmp by produceState<ImageBitmap?>(ThumbCache.map[key], key) {
        if (value == null) {
            value = withContext(Dispatchers.IO) {
                runCatching {
                    val r = MediaMetadataRetriever()
                    r.setDataSource(path)
                    val b: Bitmap? = if (Build.VERSION.SDK_INT >= 27)
                        r.getScaledFrameAtTime(ms * 1000, MediaMetadataRetriever.OPTION_CLOSEST, 120, 260)
                    else r.getFrameAtTime(ms * 1000, MediaMetadataRetriever.OPTION_CLOSEST)
                    r.release()
                    b?.asImageBitmap()?.also { ThumbCache.map[key] = it }
                }.getOrNull()
            }
        }
    }
    Box(
        Modifier.size(width = 34.dp, height = 60.dp).clip(RoundedCornerShape(4.dp)).background(Color.Black)
            .clickable(onClick = onClick)
    ) {
        bmp?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
    }
}

@Composable
fun VideoDialog(path: String, startMs: Long, onDismiss: () -> Unit) {
    Dialog(onDismissRequest = onDismiss) {
        Card(colors = CardDefaults.cardColors(containerColor = Pal.Bar)) {
            Column(Modifier.padding(8.dp)) {
                AndroidView(
                    factory = { c ->
                        VideoView(c).apply {
                            setVideoPath(path)
                            setMediaController(MediaController(c).also { it.setAnchorView(this) })
                            setOnPreparedListener { seekTo(startMs.toInt()); start() }
                        }
                    },
                    modifier = Modifier.fillMaxWidth().height(480.dp)
                )
                TextButton(onClick = onDismiss, modifier = Modifier.align(Alignment.End)) { Text("Close") }
            }
        }
    }
}

// ============================================================ DIALOGS

@Composable
fun NumField(label: String, value: String, onChange: (String) -> Unit, modifier: Modifier = Modifier, maxLen: Int = 7) {
    OutlinedTextField(
        value = value, onValueChange = { onChange(it.filter(Char::isDigit).take(maxLen)) },
        label = { Text(label) }, singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        modifier = modifier
    )
}

@Composable
fun <T> Dropdown(current: String, options: List<Pair<String, T>>, onPick: (T) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        OutlinedButton(onClick = { open = true }) { Text(current) }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            options.forEach { (label, v) ->
                DropdownMenuItem(text = { Text(label) }, onClick = { open = false; onPick(v) })
            }
        }
    }
}

@Composable
fun AppPickerDialog(onDismiss: () -> Unit, onPick: (label: String, pkg: String) -> Unit) {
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
                    Column(Modifier.fillMaxWidth().clickable { onPick(label, pkg) }.padding(vertical = 8.dp)) {
                        Text(label)
                        Text(pkg, fontSize = 12.sp, color = Pal.Sub)
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text("Close") } }
    )
}

private fun defaultDuration(t: ActionType): Long = when (t) {
    ActionType.LONG_PRESS -> 800
    ActionType.SWIPE -> 150
    ActionType.WAIT -> 1000
    ActionType.WAIT_FOR_TEXT -> 10000
    else -> 300
}

@Composable
fun ActionDialog(initial: Action?, onDismiss: () -> Unit, onSave: (Action) -> Unit) {
    var type by remember { mutableStateOf(initial?.type ?: ActionType.TAP) }
    var x by remember { mutableStateOf((initial?.x ?: 0).toString()) }
    var y by remember { mutableStateOf((initial?.y ?: 0).toString()) }
    var x2 by remember { mutableStateOf((initial?.x2 ?: 0).toString()) }
    var y2 by remember { mutableStateOf((initial?.y2 ?: 0).toString()) }
    var dur by remember { mutableStateOf((initial?.durationMs ?: 300L).toString()) }
    var text by remember { mutableStateOf(initial?.text ?: "") }
    var extra by remember { mutableStateOf(initial?.extra ?: "") }
    var picker by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial == null) "Add action" else "Configure action") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Dropdown(type.label, ActionType.values().map { it.label to it }) {
                    type = it; dur = defaultDuration(it).toString()
                }
                if (type == ActionType.TAP || type == ActionType.LONG_PRESS || type == ActionType.SWIPE) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        NumField("X", x, { x = it }, Modifier.weight(1f))
                        NumField("Y", y, { y = it }, Modifier.weight(1f))
                    }
                    Text("Pixels from top-left. Tip: Developer options → Pointer location.", fontSize = 12.sp, color = Pal.Sub)
                }
                if (type == ActionType.SWIPE) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        NumField("End X", x2, { x2 = it }, Modifier.weight(1f))
                        NumField("End Y", y2, { y2 = it }, Modifier.weight(1f))
                    }
                }
                if (type in listOf(ActionType.LONG_PRESS, ActionType.SWIPE, ActionType.WAIT, ActionType.WAIT_FOR_TEXT)) {
                    NumField(
                        if (type == ActionType.WAIT_FOR_TEXT) "Timeout (ms)" else "Duration (ms)",
                        dur, { dur = it }, Modifier.fillMaxWidth()
                    )
                }
                if (type in listOf(ActionType.CLICK_TEXT, ActionType.WAIT_FOR_TEXT, ActionType.TYPE_TEXT, ActionType.TOAST, ActionType.FILL_CLIPBOARD)) {
                    OutlinedTextField(text, { text = it }, label = { Text("Text") }, modifier = Modifier.fillMaxWidth())
                }
                if (type == ActionType.CLICK_ID) {
                    OutlinedTextField(text, { text = it }, label = { Text("View id (com.app:id/name)") }, modifier = Modifier.fillMaxWidth())
                }
                if (type == ActionType.OPEN_APP) {
                    OutlinedTextField(text, { text = it; extra = "" }, label = { Text("Package name") }, modifier = Modifier.fillMaxWidth())
                    if (extra.isNotBlank()) Text("App: $extra", fontSize = 12.sp, color = Pal.Sub)
                    OutlinedButton(onClick = { picker = true }) { Text("Pick installed app") }
                }
                if (type == ActionType.RUN_MACRO) {
                    Text("Macro to run", fontSize = 12.sp, color = Pal.Sub)
                    val choices = listOf("this" to "[This Macro] (loops until stopped)") +
                        Repo.macros.map { it.id to it.name }
                    choices.forEach { (mid, name) ->
                        Row(Modifier.fillMaxWidth().clickable { text = mid }, verticalAlignment = Alignment.CenterVertically) {
                            RadioButton(selected = text == mid, onClick = { text = mid })
                            Text(name)
                        }
                    }
                }
                if (type == ActionType.CLICK_TEXT || type == ActionType.CLICK_ID) {
                    Text("Fallback tap if the element isn't found (optional):", fontSize = 12.sp, color = Pal.Sub)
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
                    (initial ?: Action(type = type)).copy(
                        type = type,
                        x = x.toIntOrNull() ?: 0, y = y.toIntOrNull() ?: 0,
                        x2 = x2.toIntOrNull() ?: 0, y2 = y2.toIntOrNull() ?: 0,
                        durationMs = dur.toLongOrNull() ?: 300L,
                        text = text.trim(), extra = extra
                    )
                )
            }) { Text("OK") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )

    if (picker) AppPickerDialog(onDismiss = { picker = false }, onPick = { label, pkg ->
        text = pkg; extra = label; picker = false
    })
}

@Composable
fun TriggerDialog(initial: Trigger?, onDismiss: () -> Unit, onDelete: (() -> Unit)?, onSave: (Trigger) -> Unit) {
    var type by remember { mutableStateOf(initial?.type ?: TriggerType.TIME_OF_DAY) }
    var hour by remember { mutableStateOf((initial?.hour ?: 8).toString()) }
    var minute by remember { mutableStateOf((initial?.minute ?: 0).toString()) }
    var text by remember { mutableStateOf(initial?.text ?: "") }
    var extra by remember { mutableStateOf(initial?.extra ?: "") }
    var picker by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial == null) "Add trigger" else "Edit trigger") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Dropdown(type.label, TriggerType.values().map { it.label to it }) { type = it }
                if (type == TriggerType.TIME_OF_DAY) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        NumField("Hour (0-23)", hour, { hour = it }, Modifier.weight(1f), maxLen = 2)
                        NumField("Minute", minute, { minute = it }, Modifier.weight(1f), maxLen = 2)
                    }
                    Text("Runs every day at this time (an alarm icon appears in the status bar).", fontSize = 12.sp, color = Pal.Sub)
                } else {
                    OutlinedTextField(text, { text = it; extra = "" }, label = { Text("Package name") }, modifier = Modifier.fillMaxWidth())
                    if (extra.isNotBlank()) Text("App: $extra", fontSize = 12.sp, color = Pal.Sub)
                    OutlinedButton(onClick = { picker = true }) { Text("Pick installed app") }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                onSave(
                    (initial ?: Trigger(type = type)).copy(
                        type = type,
                        hour = (hour.toIntOrNull() ?: 8).coerceIn(0, 23),
                        minute = (minute.toIntOrNull() ?: 0).coerceIn(0, 59),
                        text = text.trim(), extra = extra
                    )
                )
            }) { Text("OK") }
        },
        dismissButton = {
            Row {
                if (onDelete != null) TextButton(onClick = onDelete) { Text("Delete") }
                TextButton(onClick = onDismiss) { Text("Cancel") }
            }
        }
    )

    if (picker) AppPickerDialog(onDismiss = { picker = false }, onPick = { label, pkg ->
        text = pkg; extra = label; picker = false
    })
}

@Composable
fun ConstraintDialog(initial: Constraint?, onDismiss: () -> Unit, onDelete: (() -> Unit)?, onSave: (Constraint) -> Unit) {
    var type by remember { mutableStateOf(initial?.type ?: ConstraintType.TIME_RANGE) }
    var fh by remember { mutableStateOf(((initial?.fromMin ?: 540) / 60).toString()) }
    var fm by remember { mutableStateOf(((initial?.fromMin ?: 540) % 60).toString()) }
    var th by remember { mutableStateOf(((initial?.toMin ?: 1020) / 60).toString()) }
    var tm by remember { mutableStateOf(((initial?.toMin ?: 1020) % 60).toString()) }
    var text by remember { mutableStateOf(initial?.text ?: "") }
    var extra by remember { mutableStateOf(initial?.extra ?: "") }
    var picker by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial == null) "Add constraint" else "Edit constraint") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Dropdown(type.label, ConstraintType.values().map { it.label to it }) { type = it }
                if (type == ConstraintType.TIME_RANGE) {
                    Text("Only run between:", fontSize = 12.sp, color = Pal.Sub)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        NumField("From h", fh, { fh = it }, Modifier.weight(1f), maxLen = 2)
                        NumField("m", fm, { fm = it }, Modifier.weight(1f), maxLen = 2)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        NumField("To h", th, { th = it }, Modifier.weight(1f), maxLen = 2)
                        NumField("m", tm, { tm = it }, Modifier.weight(1f), maxLen = 2)
                    }
                } else {
                    OutlinedTextField(text, { text = it; extra = "" }, label = { Text("Package name") }, modifier = Modifier.fillMaxWidth())
                    if (extra.isNotBlank()) Text("App: $extra", fontSize = 12.sp, color = Pal.Sub)
                    OutlinedButton(onClick = { picker = true }) { Text("Pick installed app") }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                onSave(
                    (initial ?: Constraint(type = type)).copy(
                        type = type,
                        fromMin = (fh.toIntOrNull() ?: 9).coerceIn(0, 23) * 60 + (fm.toIntOrNull() ?: 0).coerceIn(0, 59),
                        toMin = (th.toIntOrNull() ?: 17).coerceIn(0, 23) * 60 + (tm.toIntOrNull() ?: 0).coerceIn(0, 59),
                        text = text.trim(), extra = extra
                    )
                )
            }) { Text("OK") }
        },
        dismissButton = {
            Row {
                if (onDelete != null) TextButton(onClick = onDelete) { Text("Delete") }
                TextButton(onClick = onDismiss) { Text("Cancel") }
            }
        }
    )

    if (picker) AppPickerDialog(onDismiss = { picker = false }, onPick = { label, pkg ->
        text = pkg; extra = label; picker = false
    })
}
