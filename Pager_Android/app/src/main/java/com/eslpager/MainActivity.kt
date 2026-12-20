package com.eslpager

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.delay

private sealed class Screen {
    data object Home : Screen()
    data object Pick : Screen()
    data class Pager(val address: String) : Screen()
}

class MainActivity : ComponentActivity() {
    private val app get() = application as PagerApp
    private val scanner by lazy { Scanner(this) }

    /** Name from an NFC tap (eslpager://open#ESL_XXXXXX) we still have to find. */
    private val wantedName = mutableStateOf<String?>(null)
    private val sharedText = mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        handleIntent(intent)
        setContent { PagerTheme { Root() } }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(intent: Intent?) {
        intent ?: return
        intent.data?.fragment?.takeIf { it.startsWith(Protocol.NAME_PREFIX) }?.let { name ->
            val known = app.prefs.value.pagers.firstOrNull { it.name == name }
            if (known != null) app.pagers.get(known.address)?.connect() else wantedName.value = name
        }
        if (intent.action == Intent.ACTION_SEND) sharedText.value = intent.getStringExtra(Intent.EXTRA_TEXT)
    }

    private fun add(f: Found) {
        scanner.stop()
        wantedName.value = null
        app.prefs.addPager(f.address, f.name)
    }

    private fun granted(p: String) = checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED

    private fun bundledFirmware(): ByteArray? = runCatching { assets.open("ATC_Paper.bin").use { it.readBytes() } }.getOrNull()

    private fun readFile(uri: Uri): ByteArray? =
        runCatching { contentResolver.openInputStream(uri)?.use { it.readBytes() } }.getOrNull()

    @Composable
    private fun Root() {
        val settings by app.prefs.settings.collectAsStateWithLifecycle()
        var screen by remember { mutableStateOf<Screen>(Screen.Home) }
        val wanted by wantedName
        val context = LocalContext.current
        var hasBt by remember { mutableStateOf(Permissions.hasBluetooth(context)) }
        val askBt = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
            hasBt = Permissions.hasBluetooth(context)
            if (hasBt) app.pagers.connectAll()
        }
        LaunchedEffect(Unit) { if (!hasBt) askBt.launch(Permissions.bluetooth) }

        // NFC tap on a pager we don't know yet: find it and add it
        val found by scanner.found.collectAsStateWithLifecycle()
        LaunchedEffect(wanted, hasBt) { if (wanted != null && hasBt) scanner.start() }
        LaunchedEffect(found, wanted) {
            val w = wanted ?: return@LaunchedEffect
            found.firstOrNull { it.name == w }?.let { add(it); screen = Screen.Pager(it.address) }
        }

        val current = if (settings.pagers.isEmpty()) Screen.Pick else screen
        BackHandler(enabled = current != Screen.Home && settings.pagers.isNotEmpty()) { screen = Screen.Home }

        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            AnimatedContent(current, transitionSpec = { fadeIn() togetherWith fadeOut() }, label = "screen") { s ->
                when (s) {
                    Screen.Pick -> Pick(
                        hasBt = hasBt,
                        known = settings.pagers.map { it.address }.toSet(),
                        onGrant = { askBt.launch(Permissions.bluetooth) },
                        onPick = { add(it); screen = Screen.Home },
                        onCancel = if (settings.pagers.isNotEmpty()) ({ screen = Screen.Home }) else null,
                    )
                    Screen.Home -> Home(settings, onAdd = { screen = Screen.Pick }, onOpen = { screen = Screen.Pager(it) })
                    is Screen.Pager -> PagerDetail(s.address, settings) { screen = Screen.Home }
                }
            }
        }
    }

    @Composable
    private fun Pick(hasBt: Boolean, known: Set<String>, onGrant: () -> Unit, onPick: (Found) -> Unit, onCancel: (() -> Unit)?) {
        val found by scanner.found.collectAsStateWithLifecycle()
        val scanning by scanner.scanning.collectAsStateWithLifecycle()
        DisposableEffect(hasBt) {
            if (hasBt) scanner.start()
            onDispose { scanner.stop() }
        }
        PickScreen(hasBt, found, scanning, known, onGrant, onPick, { scanner.start() }, onCancel)
    }

    /** Ticks every 10 s for the preview clocks; also reconnects after returning from settings. */
    @Composable
    private fun rememberNow(onResume: () -> Unit = {}): Long {
        var now by remember { mutableStateOf(System.currentTimeMillis()) }
        LaunchedEffect(Unit) { while (true) { delay(10_000); now = System.currentTimeMillis() } }
        val lifecycle = LocalLifecycleOwner.current.lifecycle
        DisposableEffect(lifecycle) {
            val o = LifecycleEventObserver { _, e ->
                if (e == Lifecycle.Event.ON_RESUME) {
                    now = System.currentTimeMillis()
                    app.pagers.connectAll()
                    onResume()
                }
            }
            lifecycle.addObserver(o)
            onDispose { lifecycle.removeObserver(o) }
        }
        return now
    }

    @Composable
    private fun pagerModels(settings: com.eslpager.Settings): List<PagerModel> {
        val links by app.pagers.links.collectAsStateWithLifecycle()
        return links.map { l ->
            key(l.address) {
                val st by l.state.collectAsState()
                val shown by l.shown.collectAsState()
                val ota by l.ota.collectAsState()
                PagerModel(st, shown, settings.pagers.firstOrNull { it.address == l.address }?.mirror ?: true, ota)
            }
        }
    }

    @Composable
    private fun Home(settings: com.eslpager.Settings, onAdd: () -> Unit, onOpen: (String) -> Unit) {
        val context = LocalContext.current
        var access by remember { mutableStateOf(Permissions.hasNotificationAccess(context)) }
        val now = rememberNow { access = Permissions.hasNotificationAccess(context) }
        val ambient by app.ambient.value.collectAsStateWithLifecycle()
        val pagers = pagerModels(settings)
        val unread by app.inbox.unreadFlow.collectAsStateWithLifecycle()
        val labels = remember(settings.seenApps) {
            settings.seenApps.map { it to AppLabels.get(context, it) }.sortedBy { it.second.lowercase() }
        }

        // runtime permissions behind some switches: the switch flips once granted
        var afterGrant by remember { mutableStateOf<(() -> Unit)?>(null) }
        val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { r ->
            if (r.values.all { it }) afterGrant?.invoke()
            afterGrant = null
        }
        fun withPermission(p: String, then: () -> Unit) {
            if (granted(p)) then() else { afterGrant = then; ask.launch(arrayOf(p)) }
        }

        val actions = object : HomeActions {
            override fun clear() {
                app.inbox.cleared()
                app.pagers.clock(app.inbox.unread)
            }
            override fun ack() = app.pagers.links.value.forEach { it.acknowledge() }
            override fun syncTime() = app.pagers.links.value.forEach { it.syncTime() }
            override fun send(title: String, body: String, onDone: (Boolean) -> Unit) {
                val flags = if (app.prefs.value.alert) Protocol.FLAG_ALERT else 0
                app.pagers.showAll(Message(title, body, icon = Icons.PERSON, unread = app.inbox.unread + 1), flags) { ok ->
                    runOnUiThread { onDone(ok) }
                }
            }
            override fun openNotificationAccess() { startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) }
            override fun setForward(v: Boolean) = app.prefs.update { it.copy(forward = v) }
            override fun setAlert(v: Boolean) = app.prefs.update { it.copy(alert = v) }
            override fun setClearOnDismiss(v: Boolean) = app.prefs.update { it.copy(clearOnDismiss = v) }
            override fun setCalls(v: Boolean) = app.prefs.update { it.copy(calls = v) }
            override fun setPhoneBattery(v: Boolean) = app.prefs.update { it.copy(phoneBattery = v) }
            override fun setCalendar(v: Boolean) {
                if (!v) app.prefs.update { it.copy(calendar = false) }
                else withPermission(Manifest.permission.READ_CALENDAR) { app.prefs.update { it.copy(calendar = true) } }
            }
            override fun setWeather(v: Boolean) {
                if (!v) app.prefs.update { it.copy(weather = false) }
                else withPermission(Manifest.permission.ACCESS_COARSE_LOCATION) { app.prefs.update { it.copy(weather = true) } }
            }
            override fun setLowBatteryWarning(v: Boolean) {
                if (!v || Build.VERSION.SDK_INT < 33) app.prefs.update { it.copy(lowBatteryWarning = v) }
                else withPermission(Manifest.permission.POST_NOTIFICATIONS) { app.prefs.update { it.copy(lowBatteryWarning = true) } }
            }
            override fun setAppEnabled(pkg: String, on: Boolean) =
                app.prefs.update { it.copy(mutedApps = if (on) it.mutedApps - pkg else it.mutedApps + pkg) }
            override fun addPager() = onAdd()
            override fun openPager(address: String) = onOpen(address)
        }
        val shared by sharedText
        HomeScreen(
            HomeModel(settings, pagers, ambient, unread, access, labels, now), actions,
            sharedText = shared, onSharedConsumed = { sharedText.value = null },
        )
    }

    @Composable
    private fun PagerDetail(address: String, settings: com.eslpager.Settings, onBack: () -> Unit) {
        val now = rememberNow()
        val ambient by app.ambient.value.collectAsStateWithLifecycle()
        val unread by app.inbox.unreadFlow.collectAsStateWithLifecycle()
        val model = pagerModels(settings).firstOrNull { it.link.address == address }
        val link = app.pagers.get(address)
        if (model == null || link == null) {
            LaunchedEffect(Unit) { onBack() }
            return
        }
        var confirm by remember { mutableStateOf<Pair<String, ByteArray>?>(null) }
        var problem by remember { mutableStateOf<String?>(null) }
        val pickFile = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            val bytes = uri?.let(::readFile) ?: return@rememberLauncherForActivityResult
            if (Protocol.isFirmwareImage(bytes)) confirm = "the chosen file" to bytes
            else problem = "That file is not a pager firmware image (ATC_Paper.bin)."
        }
        val askCalls = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
        val actions = object : PagerActions {
            override fun back() = onBack()
            override fun setHardware(bits: Int) {
                link.setHardware(bits)
                // declining a call from the pager falls back to Telecom, which needs this
                if (bits and Protocol.HW_BUTTONS != 0 && Build.VERSION.SDK_INT >= 28 && !granted(Manifest.permission.ANSWER_PHONE_CALLS))
                    askCalls.launch(Manifest.permission.ANSWER_PHONE_CALLS)
            }
            override fun setLabel(text: String) { link.setLabel(text) }
            override fun setMirror(on: Boolean) = app.prefs.setMirror(address, on)
            override fun setInverse(on: Boolean) { link.setInverse(on) }
            override fun setRedAccents(on: Boolean) { link.setRedAccents(on) }
            override fun setAutoClear(minutes: Int) { link.setAutoClear(minutes) }
            override fun setBatteryType(type: Int) { link.setBatteryType(type) }
            override fun setPetDelay(minutes: Int) { link.setPetDelay(minutes) }
            override fun setTapLink(onDone: (Boolean) -> Unit) {
                link.setTapUri(Protocol.APP_TAP_URI) { ok -> runOnUiThread { onDone(ok) } }
            }
            override fun updateFirmware() {
                val b = bundledFirmware()
                if (b == null || !Protocol.isFirmwareImage(b)) problem = "No firmware is bundled with this build of the app."
                else confirm = "firmware ${BuildConfig.FIRMWARE_VERSION}" to b
            }
            override fun updateFromFile() = pickFile.launch(arrayOf("application/octet-stream", "*/*"))
            override fun closeUpdate() = link.clearOta()
            override fun forget() {
                app.prefs.removePager(address)
                onBack()
            }
        }
        PagerScreen(model, now, ambient, unread, BuildConfig.FIRMWARE_VERSION, actions)

        confirm?.let { (what, bytes) ->
            AlertDialog(
                onDismissRequest = { confirm = null },
                title = { Text("Update ${model.link.title}?") },
                text = { Text("Installs $what (${bytes.size / 1024} KB). Keep the phone next to the pager until it restarts.") },
                confirmButton = { TextAction("Update") { confirm = null; link.updateFirmware(bytes) } },
                dismissButton = { TextAction("Cancel") { confirm = null } },
            )
        }
        problem?.let {
            AlertDialog(
                onDismissRequest = { problem = null },
                text = { Text(it) },
                confirmButton = { TextAction("OK") { problem = null } },
            )
        }
    }
}
