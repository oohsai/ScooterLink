package dev.hnesslink

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.provider.Settings as AndroidSettings
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.app.NotificationManagerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val Amber = Color(0xFFFFB000)
private val Good = Color(0xFF3DDC84)
private val Bad = Color(0xFFFF5252)
private val Muted = Color(0xFF9AA0A6)

private val scheme: ColorScheme = darkColorScheme(
    primary = Amber, onPrimary = Color.Black,
    background = Color.Black, surface = Color(0xFF101318), onBackground = Color.White, onSurface = Color.White,
)

@Composable
fun HnessTheme(content: @Composable () -> Unit) = MaterialTheme(colorScheme = scheme, content = content)

fun listenerEnabled(context: Context): Boolean =
    NotificationManagerCompat.getEnabledListenerPackages(context).contains(context.packageName)

@Composable
private fun rememberListenerEnabled(): Boolean {
    val context = LocalContext.current
    var enabled by remember { mutableStateOf(listenerEnabled(context)) }
    val owner = LocalLifecycleOwner.current
    DisposableEffect(owner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) enabled = listenerEnabled(context)
        }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }
    return enabled
}

// MARK: Root

@Composable
fun Root(onGranted: () -> Unit) {
    val activity = LocalContext.current as ComponentActivity
    var granted by remember { mutableStateOf(MainActivity.hasPermissions(activity)) }
    var diagnostics by remember { mutableStateOf(false) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        granted = MainActivity.hasPermissions(activity)
    }
    LaunchedEffect(granted) { if (granted) onGranted() }
    BackHandler(diagnostics) { diagnostics = false }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        when {
            !granted -> Column(
                Modifier.fillMaxSize().systemBarsPadding().padding(24.dp),
                verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text("HnessLink needs Bluetooth access to talk to your bike.", fontSize = 20.sp, textAlign = TextAlign.Center)
                Spacer(Modifier.height(16.dp))
                Button(onClick = { launcher.launch(MainActivity.PERMISSIONS) }) { Text("Allow") }
            }
            diagnostics -> DiagnosticsScreen(onBack = { diagnostics = false })
            else -> RideScreen(onDiagnostics = { diagnostics = true })
        }
    }
}

// MARK: Ride screen (faces)

@Composable
fun RideScreen(onDiagnostics: () -> Unit) {
    val face by AppState.face.collectAsStateWithLifecycle()
    val phase by AppState.phase.collectAsStateWithLifecycle()
    val settings by AppState.settings.collectAsStateWithLifecycle()
    val view = LocalView.current
    DisposableEffect(settings.keepScreenOn) {
        view.keepScreenOn = settings.keepScreenOn
        onDispose { view.keepScreenOn = false }
    }
    val dot = when (phase) { Phase.READY -> Good; Phase.FAILED -> Bad; else -> Amber }

    Column(
        Modifier.fillMaxSize().systemBarsPadding().clickable { AppState.face.value = face.next() }.padding(16.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(12.dp).clip(CircleShape).background(dot))
            Spacer(Modifier.size(8.dp))
            Text(phase.label, color = Muted, fontSize = 14.sp, modifier = Modifier.weight(1f))
            TextButton(onClick = onDiagnostics) { Text("Diagnostics") }
        }
        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
            when (face) {
                Face.NAVIGATION -> NavFace()
                Face.MUSIC -> MusicFace()
                Face.STATUS -> StatusFace()
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
            Face.entries.forEach {
                Text(it.label, color = if (it == face) Amber else Muted,
                    fontWeight = if (it == face) FontWeight.Bold else FontWeight.Normal,
                    modifier = Modifier.padding(horizontal = 12.dp))
            }
        }
        Text("Up + Down on the handlebar (or tap) changes the face", color = Muted, fontSize = 12.sp,
            textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(top = 6.dp))
    }
}

@Composable
private fun NavFace() {
    val nav by AppState.nav.collectAsStateWithLifecycle()
    val enabled = rememberListenerEnabled()
    val context = LocalContext.current
    when {
        !enabled -> Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text("Directions need notification access", fontSize = 24.sp, textAlign = TextAlign.Center)
            Spacer(Modifier.height(8.dp))
            Text("HnessLink reads Google Maps' navigation notification to show a big, simple view.",
                color = Muted, textAlign = TextAlign.Center)
            Spacer(Modifier.height(16.dp))
            Button(onClick = { openListenerSettings(context) }) { Text("Grant access") }
        }
        !nav.active -> Text("No navigation running\nStart a route in Google Maps", fontSize = 26.sp,
            color = Muted, textAlign = TextAlign.Center)
        else -> Column(horizontalAlignment = Alignment.CenterHorizontally) {
            nav.icon?.let { Image(it.asImageBitmap(), contentDescription = null, modifier = Modifier.size(140.dp)) }
            Text(nav.text?.distance ?: "—", fontSize = 96.sp, fontWeight = FontWeight.Bold, color = Amber)
            Text(nav.text?.instruction ?: nav.raw.firstOrNull().orEmpty(), fontSize = 32.sp,
                textAlign = TextAlign.Center, lineHeight = 38.sp)
            Spacer(Modifier.height(24.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                nav.text?.eta?.let { Text("ETA $it", fontSize = 22.sp, color = Muted) }
                nav.text?.remaining?.let { Text(it, fontSize = 22.sp, color = Muted) }
            }
        }
    }
}

@Composable
private fun MusicFace() {
    val media by AppState.media.collectAsStateWithLifecycle()
    val enabled = rememberListenerEnabled()
    val context = LocalContext.current
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        if (!enabled) {
            Text("Track info needs notification access", fontSize = 22.sp, textAlign = TextAlign.Center)
            Spacer(Modifier.height(12.dp))
            Button(onClick = { openListenerSettings(context) }) { Text("Grant access") }
        } else if (media.title == null) {
            Text("Nothing playing", fontSize = 28.sp, color = Muted)
        } else {
            Text(if (media.playing) "▶  Playing" else "⏸  Paused", fontSize = 22.sp, color = Amber)
            Spacer(Modifier.height(16.dp))
            Text(media.title.orEmpty(), fontSize = 36.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
            Text(media.artist.orEmpty(), fontSize = 24.sp, color = Muted, textAlign = TextAlign.Center)
        }
        Spacer(Modifier.height(32.dp))
        Text("Select / Back: play-pause\nNext / Previous: track\nUp / Down: volume", color = Muted,
            textAlign = TextAlign.Center)
    }
}

@Composable
private fun StatusFace() {
    val phase by AppState.phase.collectAsStateWithLifecycle()
    val name by AppState.deviceName.collectAsStateWithLifecycle()
    val battery by AppState.battery.collectAsStateWithLifecycle()
    val presses by AppState.presses.collectAsStateWithLifecycle()
    val map by AppState.buttonMap.collectAsStateWithLifecycle()
    val last = presses.firstOrNull { !it.repeat }
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(name ?: "No bike", fontSize = 28.sp, fontWeight = FontWeight.Bold)
        Text(phase.label, fontSize = 20.sp, color = if (phase == Phase.READY) Good else Amber, textAlign = TextAlign.Center)
        battery?.let { Text("Bike unit battery $it %", color = Muted) }
        Spacer(Modifier.height(32.dp))
        Text("LAST BUTTON", color = Muted, fontSize = 12.sp)
        Text(
            when {
                last == null -> "—"
                last.button != null -> last.button.label
                else -> "unknown 0x%02X".format(last.raw)
            },
            fontSize = 40.sp, fontWeight = FontWeight.Bold,
        )
        Spacer(Modifier.height(24.dp))
        Text("Button bytes: " + map.serialize().replace(',', ' '), color = Muted, fontSize = 12.sp, textAlign = TextAlign.Center)
    }
}

private fun openListenerSettings(context: Context) {
    context.startActivity(Intent(AndroidSettings.ACTION_NOTIFICATION_LISTENER_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
}

// MARK: Diagnostics

@Composable
fun DiagnosticsScreen(onBack: () -> Unit) {
    var tab by remember { mutableIntStateOf(0) }
    val tabs = listOf("Devices", "Buttons", "Nav", "Log", "Settings")
    Column(Modifier.fillMaxSize().systemBarsPadding()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onBack) { Text("‹ Back") }
            Text("Diagnostics", fontSize = 20.sp, fontWeight = FontWeight.Bold)
        }
        TabRow(selectedTabIndex = tab) {
            tabs.forEachIndexed { i, title ->
                Tab(selected = tab == i, onClick = { tab = i }, text = { Text(title, fontSize = 13.sp, maxLines = 1) })
            }
        }
        when (tab) {
            0 -> DevicesTab()
            1 -> ButtonsTab()
            2 -> NavTab()
            3 -> LogTab()
            else -> SettingsTab()
        }
    }
}

@Composable
private fun DevicesTab() {
    val devices by AppState.devices.collectAsStateWithLifecycle()
    val phase by AppState.phase.collectAsStateWithLifecycle()
    val info by AppState.vehicleInfo.collectAsStateWithLifecycle()
    var showAll by remember { mutableStateOf(false) }
    val client = Ble.client
    LazyColumn(Modifier.fillMaxSize().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { if (phase == Phase.SCANNING) client?.stopScan() else client?.startScan() }) {
                    Text(if (phase == Phase.SCANNING) "Stop" else "Scan")
                }
                OutlinedButton(onClick = { client?.reconnect() }) { Text("Reconnect") }
                OutlinedButton(onClick = { client?.disconnect() }) { Text("Disconnect") }
            }
        }
        item {
            Text("Before the first connect: delete RoadSync's phone pairing in the bike's Bluetooth menu " +
                "(the bike keeps one key). Then turn the ignition on, scan, and tap Connect on HONDA BTU.",
                color = Muted, fontSize = 13.sp)
        }
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Switch(checked = showAll, onCheckedChange = { showAll = it })
                Spacer(Modifier.size(8.dp))
                Text("Show all Bluetooth devices")
            }
        }
        items(devices.filter { showAll || it.isHonda }, key = { it.address }) { d ->
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(d.name)
                    Text("…${d.address.takeLast(5)}${if (d.bonded) " · paired" else ""}" +
                        (if (d.rssi != 0) " · ${d.rssi} dBm" else ""), color = Muted, fontSize = 12.sp)
                }
                Button(onClick = { client?.connect(d.address, direct = true) }) { Text("Connect") }
            }
        }
        if (info.isNotEmpty()) {
            item { Text("Vehicle information read from the bike", fontWeight = FontWeight.Bold) }
            items(info.entries.toList(), key = { it.key }) { (k, v) ->
                Text("$k: $v", fontFamily = FontFamily.Monospace, fontSize = 13.sp)
            }
        }
        item { OutlinedButton(onClick = { client?.forgetKey() }) { Text("Forget saved bike key") } }
    }
}

@Composable
private fun ButtonsTab() {
    val map by AppState.buttonMap.collectAsStateWithLifecycle()
    val learn by AppState.learnTarget.collectAsStateWithLifecycle()
    val counts by AppState.rawCounts.collectAsStateWithLifecycle()
    val presses by AppState.presses.collectAsStateWithLifecycle()
    val context = LocalContext.current
    LazyColumn(Modifier.fillMaxSize().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item {
            Text("Press a handlebar button to see its byte. If a button does the wrong thing, tap Learn " +
                "and then press the real button.", color = Muted, fontSize = 13.sp)
        }
        learn?.let { item { Text("Press the ${it.label.uppercase()} button on the handlebar now…", color = Amber, fontWeight = FontWeight.Bold) } }
        items(listOf(Button.UP, Button.DOWN, Button.NEXT, Button.PREVIOUS)) { b ->
            val codes = map.codes.filterValues { it == b }.keys.joinToString { "0x%02X".format(it) }.ifEmpty { "—" }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("${b.label}: $codes", Modifier.weight(1f))
                OutlinedButton(onClick = { AppState.learnTarget.value = if (learn == b) null else b }) {
                    Text(if (learn == b) "Cancel" else "Learn")
                }
            }
        }
        item {
            OutlinedButton(onClick = {
                AppState.buttonMap.value = ButtonMap.DEFAULT
                Store(context).saveButtonMap(ButtonMap.DEFAULT)
            }) { Text("Reset to PCX defaults") }
        }
        item { Text("Bytes seen", fontWeight = FontWeight.Bold) }
        item {
            Text(if (counts.isEmpty()) "none yet" else counts.entries.sortedBy { it.key }
                .joinToString("\n") { "0x%02X  ×%d  → %s".format(it.key, it.value, map.lookup(it.key)?.label ?: "unmapped") },
                fontFamily = FontFamily.Monospace, fontSize = 13.sp)
        }
        item { Text("Recent", fontWeight = FontWeight.Bold) }
        items(presses.take(20)) { p ->
            val t = remember(p.time) { SimpleDateFormat("HH:mm:ss.SSS", Locale.US).format(Date(p.time)) }
            Text("$t  0x%02X  ${p.button?.label ?: "unmapped"}${if (p.repeat) " (repeat)" else ""}".format(p.raw),
                fontFamily = FontFamily.Monospace, fontSize = 12.sp, color = Muted)
        }
    }
}

@Composable
private fun NavTab() {
    val nav by AppState.nav.collectAsStateWithLifecycle()
    val media by AppState.media.collectAsStateWithLifecycle()
    val enabled = rememberListenerEnabled()
    LazyColumn(Modifier.fillMaxSize().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item { Text("Notification access: ${if (enabled) "granted" else "NOT granted"}", color = if (enabled) Good else Bad) }
        item { Text("Google Maps notification", fontWeight = FontWeight.Bold) }
        item {
            Text(if (!nav.active) "none" else nav.raw.joinToString("\n"), fontFamily = FontFamily.Monospace, fontSize = 12.sp)
        }
        item {
            Text("Parsed: " + (nav.text?.let {
                "instruction=${it.instruction} distance=${it.distance} eta=${it.eta} remaining=${it.remaining}"
            } ?: "—"), fontFamily = FontFamily.Monospace, fontSize = 12.sp, color = Muted)
        }
        item { Text("Media session", fontWeight = FontWeight.Bold) }
        item {
            Text("${media.app ?: "none"}\n${media.title ?: ""} — ${media.artist ?: ""}\nplaying=${media.playing}",
                fontFamily = FontFamily.Monospace, fontSize = 12.sp)
        }
    }
}

@Composable
private fun LogTab() {
    val log by AppState.log.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val state = rememberLazyListState()
    val format = remember { SimpleDateFormat("HH:mm:ss.SSS", Locale.US) }
    val text = remember(log) { log.joinToString("\n") { "${format.format(Date(it.time))} ${if (it.isError) "!! " else ""}${it.text}" } }
    LaunchedEffect(log.size) { if (log.isNotEmpty()) state.scrollToItem(log.size - 1) }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = {
                val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
                context.startActivity(Intent.createChooser(send, "Share log").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }) { Text("Share") }
            OutlinedButton(onClick = {
                context.getSystemService(ClipboardManager::class.java)
                    .setPrimaryClip(ClipData.newPlainText("HnessLink log", text))
            }) { Text("Copy") }
            OutlinedButton(
                onClick = { AppState.log.value = emptyList() },
                colors = ButtonDefaults.outlinedButtonColors(contentColor = Bad),
            ) { Text("Clear") }
        }
        LazyColumn(Modifier.fillMaxSize().padding(horizontal = 12.dp), state = state) {
            items(log.size) { i ->
                val line = log[i]
                Text(line.text, fontFamily = FontFamily.Monospace, fontSize = 11.sp, color = if (line.isError) Bad else Color.White)
            }
        }
    }
}

@Composable
private fun SettingsTab() {
    val settings by AppState.settings.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val enabled = rememberListenerEnabled()
    fun update(s: Settings) { AppState.settings.value = s; Store(context).saveSettings(s) }

    @Composable
    fun Toggle(title: String, detail: String, checked: Boolean, onChange: (Boolean) -> Unit) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) { Text(title); Text(detail, color = Muted, fontSize = 12.sp) }
            Switch(checked = checked, onCheckedChange = onChange)
        }
    }
    LazyColumn(Modifier.fillMaxSize().padding(12.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        item { Text("Applies on the next connection.", color = Muted, fontSize = 13.sp) }
        item {
            Toggle("Explore mode", "Also listen to the bike's unknown services (never firmware update) and log everything they send.",
                settings.explore) { update(settings.copy(explore = it)) }
        }
        item {
            Toggle("Register colour slots", "RoadSync's 17 colour registrations. Only matters on TFT dashes like the PCX.",
                settings.registerColours) { update(settings.copy(registerColours = it)) }
        }
        item {
            Toggle("Request phone screen after setup", "Sends the PCX 'phone mode' request (0x0A). The H'ness has one mode, so leave off unless buttons stay silent.",
                settings.requestPhoneScreen) { update(settings.copy(requestPhoneScreen = it)) }
        }
        item {
            Toggle("Keep screen on", "While the ride screen is open.", settings.keepScreenOn) { update(settings.copy(keepScreenOn = it)) }
        }
        item {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Notification access: ${if (enabled) "granted" else "not granted"}")
                OutlinedButton(onClick = { openListenerSettings(context) }) { Text("Open notification access settings") }
                Text("If Android greys it out for a sideloaded app: App info → ⋮ → Allow restricted settings, then try again.",
                    color = Muted, fontSize = 12.sp)
            }
        }
        item {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedButton(onClick = {
                    context.startActivity(Intent(AndroidSettings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                }) { Text("Battery optimisation settings") }
                Text("Set HnessLink to Unrestricted so Samsung doesn't stop the bike connection in the background.",
                    color = Muted, fontSize = 12.sp)
            }
        }
    }
}
