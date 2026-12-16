package com.example.autodroid

import android.Manifest
import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.projection.MediaProjectionManager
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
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
            Column(Modifier.background(if (tab == 0) Color(0xFFF3F5F8) else Pal.Navy)) {
                if (tab == 0) HomePromoBar(onMacros = { onTab(1) }, onSettings = { onTab(3) })
                NavigationBar(containerColor = Color.White) {
                    listOf(
                        R.drawable.ic_home to "Home",
                        R.drawable.ic_macros to "Macros",
                        R.drawable.ic_templates to "Templates",
                        R.drawable.ic_settings to "Settings"
                    ).forEachIndexed { i, (icon, label) ->
                        NavigationBarItem(
                            selected = tab == i, onClick = { onTab(i) },
                            colors = NavigationBarItemDefaults.colors(
                                selectedIconColor = Pal.Navy,
                                selectedTextColor = Pal.Navy,
                                indicatorColor = Color(0xFFE1E6EE),
                                unselectedIconColor = Color(0xFF6B7482),
                                unselectedTextColor = Color(0xFF6B7482)
                            ),
                            icon = { Icon(painterResource(icon), contentDescription = label, modifier = Modifier.size(24.dp)) },
                            label = { Text(label, fontWeight = if (tab == i) FontWeight.Bold else FontWeight.Normal) }
                        )
                    }
                }
            }
        },
        floatingActionButton = {
            if (tab == 1) FloatingActionButton(
                onClick = { onOpen(newMacro(ctx).id) },
                containerColor = Color.White, contentColor = Pal.Navy
            ) { Icon(painterResource(R.drawable.ic_add), contentDescription = "Add macro") }
        }
    ) { pad ->
        Box(Modifier.padding(pad)) {
            when (tab) {
                0 -> HomeTab(onOpen, onRecord, onGoMacros = { onTab(1) }, onGoTemplates = { onTab(2) }, onGoSettings = { onTab(3) })
                1 -> MacrosTab(onOpen)
                2 -> TemplatesTab()
                else -> SettingsTab()
            }
        }
    }
}

// ============================================================ SHARED BITS

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun Header(
    title: String,
    count: Int? = null,
    subtitle: String? = null,
    onBack: (() -> Unit)? = null,
    onTitleClick: (() -> Unit)? = null,
    scrollBehavior: TopAppBarScrollBehavior? = null,
    actions: @Composable RowScope.() -> Unit = {}
) {
    val sub = subtitle ?: count?.let { "$it items" }
    MediumFlexibleTopAppBar(
        title = {
            Text(
                title, fontSize = 28.sp, fontWeight = FontWeight.Bold, maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = if (onTitleClick != null) Modifier.clickable(onClick = onTitleClick) else Modifier
            )
        },
        modifier = Modifier.fillMaxWidth(),
        subtitle = if (sub != null) {
            { Text(sub, fontSize = 14.sp, color = Pal.Sub, maxLines = 1, overflow = TextOverflow.Ellipsis) }
        } else null,
        navigationIcon = {
            if (onBack != null) {
                IconButton(onClick = onBack) {
                    Icon(
                        painterResource(R.drawable.ic_arrow_back), "Back",
                        tint = Color.White, modifier = Modifier.size(24.dp)
                    )
                }
            }
        },
        actions = actions,
        titleHorizontalAlignment = Alignment.Start,
        colors = TopAppBarDefaults.topAppBarColors(
            containerColor = Pal.Bar,
            scrolledContainerColor = Color(0xFF162845),
            titleContentColor = Color.White,
            subtitleContentColor = Pal.Sub,
            navigationIconContentColor = Color.White,
            actionIconContentColor = Color.White
        ),
        scrollBehavior = scrollBehavior
    )
}

@Composable
fun HomePromoBar(onMacros: () -> Unit, onSettings: () -> Unit) {
    val on = AutomationService.connected.value
    val macros = Repo.macros
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp)
            .clip(RoundedCornerShape(18.dp)).background(Color(0xFF1B273D))
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier.size(34.dp).clip(RoundedCornerShape(9.dp)).background(Color(0xFF2B63A8)),
            contentAlignment = Alignment.Center
        ) {
            Icon(painterResource(R.drawable.ic_macro), null, tint = Color.White, modifier = Modifier.size(20.dp))
        }
        Spacer(Modifier.width(8.dp))
        Column(Modifier.weight(1f)) {
            Text("AutoDroid", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 14.sp, maxLines = 1)
            Text(
                if (on) "${macros.count { it.enabled }} of ${macros.size} macros enabled" else "Service disabled",
                color = Color(0xFFB8C7E0), fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis
            )
        }
        Spacer(Modifier.width(6.dp))
        Row(
            Modifier.clip(RoundedCornerShape(50)).background(Color(0xFF2EA05B)).clickable(onClick = onMacros)
                .padding(horizontal = 11.dp, vertical = 9.dp)
        ) { Text("Macros", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = Color.White) }
        Spacer(Modifier.width(6.dp))
        Row(
            Modifier.clip(RoundedCornerShape(50)).background(Color(0xFF2EA05B)).clickable(onClick = onSettings)
                .padding(horizontal = 11.dp, vertical = 9.dp)
        ) { Text("Settings", fontSize = 11.sp, fontWeight = FontWeight.Bold, color = Color.White) }
    }
}

@Composable
fun HomeTile(
    label: String,
    icon: Int,
    color: Color,
    modifier: Modifier,
    onClick: () -> Unit
) {
    val shape = RoundedCornerShape(18.dp)
    val dark = Color(color.red * 0.78f, color.green * 0.78f, color.blue * 0.78f, 1f)
    Box(
        modifier.height(140.dp).clip(shape).background(Brush.verticalGradient(listOf(color, dark)))
            .clickable(onClick = onClick)
    ) {
        Box(
            Modifier.align(Alignment.TopStart).padding(12.dp).size(44.dp)
                .clip(RoundedCornerShape(12.dp)).background(Color.White.copy(alpha = 0.18f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(painterResource(icon), null, tint = Color.White, modifier = Modifier.size(26.dp))
        }
        Icon(
            painterResource(icon), null, tint = Color.White.copy(alpha = 0.14f),
            modifier = Modifier.align(Alignment.BottomEnd).offset(x = 14.dp, y = 10.dp).size(88.dp)
        )
        Text(
            label, color = Color.White, fontWeight = FontWeight.SemiBold,
            fontSize = 15.sp, lineHeight = 19.sp, maxLines = 2, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.align(Alignment.BottomStart).padding(14.dp)
        )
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
        Text(title, fontWeight = FontWeight.Bold, fontSize = 15.sp, color = Color(0xFF1E3354))
        Spacer(Modifier.weight(1f))
        if (action != null && onAction != null) {
            Row(Modifier.clickable(onClick = onAction), verticalAlignment = Alignment.CenterVertically) {
                Text(action, fontSize = 13.sp, color = Color(0xFF2B63A8))
                Icon(painterResource(R.drawable.ic_arrow_right), null, tint = Color(0xFF2B63A8), modifier = Modifier.size(16.dp))
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun HomeTab(
    onOpen: (String) -> Unit,
    onRecord: (String) -> Unit,
    onGoMacros: () -> Unit,
    onGoTemplates: () -> Unit,
    onGoSettings: () -> Unit
) {
    val ctx = LocalContext.current
    val on = AutomationService.connected.value
    val macros = Repo.macros
    val recent = macros.sortedByDescending { maxOf(it.lastRun, it.edited) }.take(3)
    val issues = when {
        !on -> "Accessibility service is disabled – macros cannot run."
        macros.isEmpty() -> "No macros yet – tap Add Macro or Record to get started."
        else -> null
    }
    var showTip by remember { mutableStateOf(true) }
    var menuOpen by remember { mutableStateOf(false) }
    var editMenuOpen by remember { mutableStateOf(false) }
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior(rememberTopAppBarState())
    fun openA11y() = ctx.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))

    Column(Modifier.fillMaxSize().background(Color(0xFFF3F5F8)).nestedScroll(scrollBehavior.nestedScrollConnection)) {
        MediumFlexibleTopAppBar(
            colors = TopAppBarDefaults.topAppBarColors(
                containerColor = Color(0xFF1E3354),
                scrolledContainerColor = Color(0xFF162845),
                titleContentColor = Color.White,
                subtitleContentColor = Pal.Sub
            ),
            scrollBehavior = scrollBehavior,
            titleHorizontalAlignment = Alignment.Start,
            navigationIcon = {
                Box {
                    IconButton(onClick = { menuOpen = true }) {
                        Icon(painterResource(R.drawable.ic_menu), "Open menu", tint = Color.White, modifier = Modifier.size(26.dp))
                    }
                    DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                        DropdownMenuItem(
                            text = { Text("My Macros") },
                            leadingIcon = { Icon(painterResource(R.drawable.ic_macros), null, modifier = Modifier.size(20.dp)) },
                            onClick = { menuOpen = false; onGoMacros() }
                        )
                        DropdownMenuItem(
                            text = { Text("Templates") },
                            leadingIcon = { Icon(painterResource(R.drawable.ic_templates), null, modifier = Modifier.size(20.dp)) },
                            onClick = { menuOpen = false; onGoTemplates() }
                        )
                        DropdownMenuItem(
                            text = { Text("Import from clipboard") },
                            leadingIcon = { Icon(painterResource(R.drawable.ic_import), null, modifier = Modifier.size(20.dp)) },
                            onClick = { menuOpen = false; importFromClipboard(ctx) }
                        )
                        DropdownMenuItem(
                            text = { Text("Export all") },
                            leadingIcon = { Icon(painterResource(R.drawable.ic_export), null, modifier = Modifier.size(20.dp)) },
                            onClick = { menuOpen = false; exportAll(ctx) }
                        )
                        DropdownMenuItem(
                            text = { Text("Settings") },
                            leadingIcon = { Icon(painterResource(R.drawable.ic_settings), null, modifier = Modifier.size(20.dp)) },
                            onClick = { menuOpen = false; onGoSettings() }
                        )
                    }
                }
            },
            title = {
                Text("AUTODROID", fontSize = 26.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
            },
            subtitle = {
                Text(
                    if (on) "${macros.count { it.enabled }} of ${macros.size} macros enabled" else "Service disabled",
                    fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis
                )
            },
            actions = {
                Box {
                    IconButton(onClick = { editMenuOpen = true }) {
                        Icon(painterResource(R.drawable.ic_edit), "Edit home screen", tint = Color.White, modifier = Modifier.size(22.dp))
                    }
                    DropdownMenu(expanded = editMenuOpen, onDismissRequest = { editMenuOpen = false }) {
                        DropdownMenuItem(
                            text = { Text("Show tip banner") },
                            onClick = { editMenuOpen = false; showTip = true }
                        )
                        DropdownMenuItem(
                            text = { Text("Accessibility settings") },
                            onClick = { editMenuOpen = false; openA11y() }
                        )
                    }
                }
                Row(
                    Modifier.padding(end = 8.dp).clip(RoundedCornerShape(50))
                        .background(if (on) Pal.Ok else Color(0xFF5F6F86))
                        .clickable { openA11y() }.padding(horizontal = 12.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        Modifier.size(8.dp).clip(CircleShape)
                            .background(if (on) Color.White else Color(0xFFF26D6B))
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(if (on) "Enabled" else "Disabled", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = Color.White)
                }
            }
        )
        Column(
            Modifier.verticalScroll(rememberScrollState()).padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (!on) {
                Card(
                    onClick = { openA11y() }, modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(18.dp),
                    colors = CardDefaults.cardColors(containerColor = Color(0xFFC63C2F))
                ) {
                    Row(Modifier.padding(horizontal = 14.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            Modifier.size(42.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.18f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(painterResource(R.drawable.ic_power), null, tint = Color.White, modifier = Modifier.size(24.dp))
                        }
                        Spacer(Modifier.width(12.dp))
                        Text(
                            "AutoDroid is currently disabled",
                            fontWeight = FontWeight.Bold, fontSize = 16.sp, color = Color.White,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }

            if (showTip) {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(18.dp),
                    colors = CardDefaults.cardColors(containerColor = Color(0xFFF7E4D0))
                ) {
                    Column(Modifier.padding(start = 16.dp, top = 14.dp, end = 6.dp, bottom = 6.dp)) {
                        Row(verticalAlignment = Alignment.Top) {
                            Text(
                                "Record Macro captures a screen video while logging your touches. Every action keeps a thumbnail from the video so you can see what it did.",
                                fontSize = 15.sp, lineHeight = 21.sp, color = Color(0xFF3D2411),
                                modifier = Modifier.weight(1f)
                            )
                            IconButton(onClick = { showTip = false }, modifier = Modifier.size(34.dp)) {
                                Icon(painterResource(R.drawable.ic_close), "Dismiss", tint = Color(0xFF3D2411), modifier = Modifier.size(20.dp))
                            }
                        }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                            TextButton(onClick = {
                                val m = newMacro(ctx)
                                onRecord(m.id)
                            }) {
                                Text("RECORD NOW", color = Color(0xFF7A4A16), fontWeight = FontWeight.Bold, fontSize = 13.sp)
                            }
                        }
                    }
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                HomeTile("Add Macro", R.drawable.ic_add, Color(0xFF33445F), Modifier.weight(1f)) {
                    onOpen(newMacro(ctx).id)
                }
                HomeTile("Record Macro", R.drawable.ic_record, Color(0xFF5B5D72), Modifier.weight(1f)) {
                    val m = newMacro(ctx)
                    onRecord(m.id)
                }
                HomeTile("Templates", R.drawable.ic_templates, Color(0xFF1D73C2), Modifier.weight(1f)) {
                    onGoTemplates()
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                HomeTile("My Macros", R.drawable.ic_macros, Color(0xFFA8366C), Modifier.weight(1f)) {
                    onGoMacros()
                }
                HomeTile("Import", R.drawable.ic_import, Color(0xFF2A86A7), Modifier.weight(1f)) {
                    importFromClipboard(ctx)
                }
                HomeTile("Export", R.drawable.ic_export, Color(0xFFD06A2D), Modifier.weight(1f)) {
                    exportAll(ctx)
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                HomeTile("Service", R.drawable.ic_accessibility, if (on) Color(0xFF2F8A68) else Color(0xFF9C4B3F), Modifier.weight(1f)) {
                    openA11y()
                }
                HomeTile("Health", if (issues == null) R.drawable.ic_health_ok else R.drawable.ic_health_warn, if (issues == null) Color(0xFF3B8F7A) else Color(0xFFB8832B), Modifier.weight(1f)) {
                    if (!on) openA11y() else onGoMacros()
                }
                HomeTile("Settings", R.drawable.ic_settings, Color(0xFF2E4A7B), Modifier.weight(1f)) {
                    onGoSettings()
                }
            }

            if (recent.isNotEmpty()) {
                SectionTitle("Recent macros", "See all", onGoMacros)
                recent.forEach { m ->
                    val running = Runner.runningId == m.id
                    Card(
                        onClick = { onOpen(m.id) }, modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(14.dp),
                        colors = CardDefaults.cardColors(containerColor = Color.White)
                    ) {
                        Row(
                            Modifier.fillMaxWidth().padding(start = 14.dp, end = 6.dp, top = 8.dp, bottom = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                Modifier.size(36.dp).clip(RoundedCornerShape(10.dp)).background(Color(0xFFE8EEF6)),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(painterResource(R.drawable.ic_clock), null, tint = Color(0xFF2B63A8), modifier = Modifier.size(18.dp))
                            }
                            Spacer(Modifier.width(10.dp))
                            Column(Modifier.weight(1f)) {
                                Text(m.name, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, color = Color(0xFF1B2B44), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(
                                    m.triggerSummary(),
                                    fontSize = 12.sp, color = Color(0xFF64748B), maxLines = 1, overflow = TextOverflow.Ellipsis
                                )
                            }
                            TextButton(
                                onClick = { if (running) Runner.stop() else Runner.run(ctx, m) },
                                colors = ButtonDefaults.textButtonColors(contentColor = Color(0xFF2B63A8))
                            ) {
                                Icon(
                                    painterResource(if (running) R.drawable.ic_stop else R.drawable.ic_play),
                                    null, modifier = Modifier.size(16.dp)
                                )
                                Spacer(Modifier.width(5.dp))
                                Text(if (running) "Stop" else "Run")
                            }
                        }
                    }
                }
            }
        }
    }
}

// ============================================================ MACROS

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun MacrosTab(onOpen: (String) -> Unit) {
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior(rememberTopAppBarState())
    Column(Modifier.fillMaxSize().nestedScroll(scrollBehavior.nestedScrollConnection)) {
        Header("Macros", subtitle = "${Repo.macros.size} macros", scrollBehavior = scrollBehavior)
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

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun TemplatesTab() {
    val ctx = LocalContext.current
    val list = remember { Templates.all }
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior(rememberTopAppBarState())
    Column(Modifier.fillMaxSize().nestedScroll(scrollBehavior.nestedScrollConnection)) {
        Header("Templates", subtitle = "${list.size} templates", scrollBehavior = scrollBehavior)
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

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun SettingsTab() {
    val ctx = LocalContext.current
    var video by remember { mutableStateOf(Prefs.video(ctx)) }
    var exact by remember { mutableStateOf(Prefs.exact(ctx)) }
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior(rememberTopAppBarState())
    Column(Modifier.fillMaxSize().nestedScroll(scrollBehavior.nestedScrollConnection)) {
        Header("Settings", subtitle = "Recording & service", scrollBehavior = scrollBehavior)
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
