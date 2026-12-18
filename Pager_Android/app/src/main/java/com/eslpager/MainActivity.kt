package com.eslpager

import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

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
            if (name == app.prefs.value.deviceName) app.link.connect() else wantedName.value = name
        }
        if (intent.action == Intent.ACTION_SEND) sharedText.value = intent.getStringExtra(Intent.EXTRA_TEXT)
    }

    private fun choose(f: Found) {
        scanner.stop()
        wantedName.value = null
        app.prefs.update { it.copy(deviceAddress = f.address, deviceName = f.name) }
        app.link.setDevice(f.address, f.name)
    }

    @Composable
    private fun Root() {
        val settings by app.prefs.settings.collectAsStateWithLifecycle()
        val link by app.link.state.collectAsStateWithLifecycle()
        var picking by remember { mutableStateOf(false) }
        val wanted by wantedName
        val context = LocalContext.current
        var hasBt by remember { mutableStateOf(Permissions.hasBluetooth(context)) }
        val askBt = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
            hasBt = Permissions.hasBluetooth(context)
            if (hasBt) app.link.connect()
        }
        LaunchedEffect(Unit) { if (!hasBt) askBt.launch(Permissions.bluetooth) }

        // NFC tap on a pager we don't know yet: find it and switch to it
        val found by scanner.found.collectAsStateWithLifecycle()
        LaunchedEffect(wanted, hasBt) { if (wanted != null && hasBt) scanner.start() }
        LaunchedEffect(found, wanted) {
            val w = wanted ?: return@LaunchedEffect
            found.firstOrNull { it.name == w }?.let { choose(it); picking = false }
        }

        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            AnimatedContent(
                targetState = settings.deviceAddress == null || picking,
                transitionSpec = { fadeIn() togetherWith fadeOut() },
                label = "screen",
            ) { pick ->
                if (pick) Pick(
                    hasBt = hasBt,
                    onGrant = { askBt.launch(Permissions.bluetooth) },
                    onPick = { choose(it); picking = false },
                    onCancel = if (settings.deviceAddress != null) ({ picking = false }) else null,
                )
                else Home(settings, link, onChangePager = { picking = true })
            }
        }
    }

    @Composable
    private fun Pick(hasBt: Boolean, onGrant: () -> Unit, onPick: (Found) -> Unit, onCancel: (() -> Unit)?) {
        val found by scanner.found.collectAsStateWithLifecycle()
        val scanning by scanner.scanning.collectAsStateWithLifecycle()
        DisposableEffect(hasBt) {
            if (hasBt) scanner.start()
            onDispose { scanner.stop() }
        }
        PickScreen(hasBt, found, scanning, onGrant, onPick, { scanner.start() }, onCancel)
    }

    @Composable
    private fun Home(settings: com.eslpager.Settings, link: LinkState, onChangePager: () -> Unit) {
        val shown by app.link.shown.collectAsStateWithLifecycle()
        val context = LocalContext.current
        var access by remember { mutableStateOf(Permissions.hasNotificationAccess(context)) }
        var now by remember { mutableStateOf(System.currentTimeMillis()) }
        LaunchedEffect(Unit) { while (true) { delay(10_000); now = System.currentTimeMillis() } }
        val lifecycle = LocalLifecycleOwner.current.lifecycle
        DisposableEffect(lifecycle) { // re-check after returning from system settings
            val o = LifecycleEventObserver { _, e ->
                if (e == Lifecycle.Event.ON_RESUME) {
                    access = Permissions.hasNotificationAccess(context)
                    app.link.connect()
                }
            }
            lifecycle.addObserver(o)
            onDispose { lifecycle.removeObserver(o) }
        }
        val labels = remember(settings.seenApps) {
            settings.seenApps.map { it to AppLabels.get(context, it) }.sortedBy { it.second.lowercase() }
        }
        val actions = remember {
            object : HomeActions {
                override fun clear() { app.link.dismiss() }
                override fun ack() { app.link.acknowledge() }
                override fun syncTime() { app.link.syncTime() }
                override fun send(title: String, body: String, onDone: (Boolean) -> Unit) {
                    app.link.sendMessage(title, body, if (app.prefs.value.alert) Protocol.FLAG_ALERT else 0) { ok ->
                        runOnUiThread { onDone(ok) }
                    }
                }
                override fun openNotificationAccess() { startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) }
                override fun setForward(v: Boolean) = app.prefs.update { it.copy(forward = v) }
                override fun setAlert(v: Boolean) = app.prefs.update { it.copy(alert = v) }
                override fun setClearOnDismiss(v: Boolean) = app.prefs.update { it.copy(clearOnDismiss = v) }
                override fun setAppEnabled(pkg: String, on: Boolean) =
                    app.prefs.update { it.copy(mutedApps = if (on) it.mutedApps - pkg else it.mutedApps + pkg) }
                override fun changePager() = onChangePager()
                override fun setTapLink(onDone: (Boolean) -> Unit) {
                    app.link.setTapUri(Protocol.APP_TAP_URI) { ok -> runOnUiThread { onDone(ok) } }
                }
            }
        }
        val shared by sharedText
        HomeScreen(
            HomeModel(settings, link, shown, access, labels, now), actions,
            sharedText = shared, onSharedConsumed = { sharedText.value = null },
        )
    }
}
