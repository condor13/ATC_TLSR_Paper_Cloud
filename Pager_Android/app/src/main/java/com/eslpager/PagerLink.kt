package com.eslpager

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.BluetoothStatusCodes
import android.content.Context
import android.os.Build
import android.util.Log
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull

data class LinkState(
    val address: String,
    val name: String,
    val status: Status = Status.Disconnected,
    val battery: Int? = null,
    val info: PagerInfo? = null, // null on firmware 1.x (or before the first read)
    val infoRead: Boolean = false,
) {
    enum class Status { Connecting, Connected, Disconnected }

    val connected get() = status == Status.Connected
    /** Firmware 2+ understands kinds, icons, settings and extras. */
    val v2 get() = (info?.proto ?: 1) >= 2
    /** Firmware 2.2+ draws the pet scene from the weather. */
    val pet get() = info?.let { it.fwMajor > 2 || (it.fwMajor == 2 && it.fwMinor >= 2) } ?: false
    val firmware get() = info?.version ?: if (infoRead) "1.x" else null
    val title get() = info?.label?.takeIf { it.isNotBlank() } ?: name
}

/** What the pager is showing, for the preview in the app. */
data class Shown(val message: Message, val atMs: Long)

/** Progress of a firmware update. */
data class OtaState(val step: String, val progress: Float, val done: Boolean = false, val error: String? = null)

/**
 * One GATT connection to one pager. Android GATT allows a single outstanding
 * operation per connection, so every operation goes through [opMutex] and
 * waits for its callback.
 */
@SuppressLint("MissingPermission") // callers check Permissions.hasBluetooth()
class PagerLink(
    private val context: Context,
    address: String,
    name: String,
    private val onReady: (PagerLink) -> Unit = {},
    private val onBattery: (PagerLink, Int) -> Unit = { _, _ -> },
    private val onEvent: (PagerLink, Int) -> Unit = { _, _ -> },
) {
    private val tag = "PagerLink"
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val adapter get() = context.getSystemService(BluetoothManager::class.java)?.adapter

    private val _state = MutableStateFlow(LinkState(address, name))
    val state: StateFlow<LinkState> = _state.asStateFlow()
    val address get() = _state.value.address
    private val _shown = MutableStateFlow<Shown?>(null)
    val shown: StateFlow<Shown?> = _shown.asStateFlow()
    private val _ota = MutableStateFlow<OtaState?>(null)
    val ota: StateFlow<OtaState?> = _ota.asStateFlow()

    private var gatt: BluetoothGatt? = null
    private var epdChar: BluetoothGattCharacteristic? = null
    private var rxtxChar: BluetoothGattCharacteristic? = null
    private var otaChar: BluetoothGattCharacteristic? = null
    private var mtu = 23
    private val opMutex = Mutex()
    private var pending: CompletableDeferred<Int>? = null
    private var lastRead: ByteArray? = null
    private var ready = CompletableDeferred<Boolean>()
    private val otaNotes = Channel<ByteArray>(Channel.UNLIMITED)
    private var closed = false

    /** Connect if we are not connected. Safe to call often. */
    fun connect() {
        if (closed || !Permissions.hasBluetooth(context)) return
        if (gatt != null) return
        val device: BluetoothDevice = adapter?.getRemoteDevice(address) ?: return
        _state.update { it.copy(status = LinkState.Status.Connecting) }
        if (ready.isCompleted) ready = CompletableDeferred()
        // autoConnect=true: Android keeps trying in the background, at low power,
        // and reconnects whenever the pager comes back in range.
        gatt = device.connectGatt(context, true, callback, BluetoothDevice.TRANSPORT_LE)
    }

    /** Disconnect for good (pager removed from the app). */
    fun close() {
        closed = true
        gatt?.close()
        gatt = null
        epdChar = null
        rxtxChar = null
        otaChar = null
        pending?.complete(BluetoothGatt.GATT_FAILURE)
        _state.update { it.copy(status = LinkState.Status.Disconnected, battery = null) }
        scope.cancel()
    }

    // ---- commands -------------------------------------------------------

    fun show(m: Message, flags: Int, onDone: (Boolean) -> Unit = {}) = scope.launch {
        val v2 = _state.value.v2
        val ok = writeAll(Protocol.message(m, flags, mtu - 3, v2))
        if (ok) _shown.value = Shown(m, System.currentTimeMillis())
        onDone(ok)
    }

    fun unread(n: Int) = scope.launch {
        if (_state.value.v2 && writeAll(listOf(Protocol.unread(n)))) _shown.update { it?.copy(message = it.message.copy(unread = n)) }
    }

    fun dismiss() = scope.launch { if (writeAll(listOf(Protocol.dismiss()))) _shown.value = null }

    /** Back to the clock with [unread] waiting (badge first, so the clock is drawn once). */
    fun clock(unread: Int) = scope.launch {
        val p = if (_state.value.v2) listOf(Protocol.unread(unread), Protocol.dismiss()) else listOf(Protocol.dismiss())
        if (writeAll(p)) _shown.value = null
    }
    fun acknowledge() = scope.launch { writeAll(listOf(Protocol.ack())) }
    fun setTapUri(uri: String?, onDone: (Boolean) -> Unit = {}) = scope.launch { onDone(writeAll(listOf(Protocol.tapUri(uri)))) }
    fun syncTime() = scope.launch { awaitReady()?.let { write(rxtxChar, Protocol.setTime()) } }

    fun ambient(a: Ambient) = scope.launch {
        if (!_state.value.v2) return@launch
        val scene = a.weather?.scene
        val packets = listOf(Protocol.ambient(a)) +
            if (scene != null && _state.value.pet && mtu - 3 >= Protocol.scene(scene).size) listOf(Protocol.scene(scene)) else emptyList()
        writeAll(packets)
    }

    fun setInverse(on: Boolean) = setting(Protocol.setting(Protocol.SET_INVERSE, if (on) 1 else 0)) { it.copy(inverse = on) }
    fun setRedAccents(on: Boolean) = setting(Protocol.setting(Protocol.SET_RED, if (on) 1 else 0)) { it.copy(redAccents = on) }
    fun setAutoClear(minutes: Int) = setting(Protocol.setting(Protocol.SET_AUTO_CLEAR, minutes)) { it.copy(autoClearMin = minutes) }
    fun setPetDelay(minutes: Int) = setting(Protocol.setting(Protocol.SET_PET, minutes)) { it.copy(petDelayMin = minutes) }
    fun setHardware(bits: Int) = setting(Protocol.setting(Protocol.SET_HARDWARE, bits)) { it.copy(hardware = bits) }
    fun setBatteryType(type: Int) = setting(Protocol.setting(Protocol.SET_BATTERY, type)) { it.copy(batteryType = type) }
    fun setLabel(text: String) = setting(Protocol.label(text)) { it.copy(label = Protocol.toAscii(text).take(Protocol.LABEL_MAX)) }

    private fun setting(packet: ByteArray, apply: (PagerInfo) -> PagerInfo) = scope.launch {
        if (!_state.value.v2) return@launch
        if (writeAll(listOf(packet))) _state.update { s -> s.copy(info = s.info?.let(apply)) }
    }

    private suspend fun awaitReady(): BluetoothGatt? {
        connect()
        return if (withTimeoutOrNull(15_000) { ready.await() } == true) gatt else null
    }

    private suspend fun writeAll(packets: List<ByteArray>): Boolean {
        if (_ota.value?.let { !it.done } == true) return false // the pager is busy flashing
        awaitReady() ?: return false
        for (p in packets) if (!write(epdChar, p)) return false
        return true
    }

    private suspend fun write(ch: BluetoothGattCharacteristic?, value: ByteArray): Boolean = op {
        val g = gatt ?: return@op false
        ch ?: return@op false
        if (Build.VERSION.SDK_INT >= 33) {
            g.writeCharacteristic(ch, value, BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT) == BluetoothStatusCodes.SUCCESS
        } else {
            @Suppress("DEPRECATION")
            ch.writeType = BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
            @Suppress("DEPRECATION")
            ch.value = value
            @Suppress("DEPRECATION")
            g.writeCharacteristic(ch)
        }
    }

    private suspend fun read(ch: BluetoothGattCharacteristic?): ByteArray? {
        lastRead = null
        val ok = op { val g = gatt; ch != null && g != null && g.readCharacteristic(ch) }
        return if (ok) lastRead else null
    }

    private suspend fun enableNotify(g: BluetoothGatt, c: BluetoothGattCharacteristic): Boolean {
        g.setCharacteristicNotification(c, true)
        val d = c.getDescriptor(Protocol.CCCD) ?: return false
        return op {
            if (Build.VERSION.SDK_INT >= 33) {
                g.writeDescriptor(d, BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE) == BluetoothStatusCodes.SUCCESS
            } else {
                @Suppress("DEPRECATION")
                d.value = BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
                @Suppress("DEPRECATION")
                g.writeDescriptor(d)
            }
        }
    }

    /** Run one GATT operation and wait for its callback status. */
    private suspend fun op(start: () -> Boolean): Boolean = opMutex.withLock {
        val d = CompletableDeferred<Int>()
        pending = d
        if (!start()) {
            pending = null
            return@withLock false
        }
        val status = withTimeoutOrNull(5_000) { d.await() }
        pending = null
        status == BluetoothGatt.GATT_SUCCESS
    }

    private fun finishOp(status: Int) {
        pending?.complete(status)
    }

    // ---- firmware update ---------------------------------------------------

    /**
     * Writes [image] into the pager's update bank, lets the pager sum the bank
     * and only tells it to flash when that sum matches the one computed here.
     * Anything unexpected stops before the flash step, leaving the running
     * firmware untouched.
     */
    fun updateFirmware(image: ByteArray) = scope.launch {
        fun fail(msg: String) {
            _ota.value = OtaState("Stopped", 0f, done = true, error = msg)
        }
        if (!Protocol.isFirmwareImage(image)) return@launch fail("That file is not a pager firmware image")
        _ota.value = OtaState("Connecting", 0f)
        val g = awaitReady() ?: return@launch fail("Could not reach the pager")
        val c = otaChar ?: return@launch fail("This pager has no update service")
        if (!enableNotify(g, c)) return@launch fail("Could not start the update")
        while (otaNotes.tryReceive().isSuccess) Unit

        suspend fun send(p: ByteArray) = write(c, p)
        suspend fun note(): ByteArray? = withTimeoutOrNull(5_000) { otaNotes.receive() }

        // 1. erase the whole bank (the pager checks the sum of all of it)
        for (s in 0 until Protocol.OTA_BANK_SIZE / 0x1000) {
            _ota.value = OtaState("Erasing", s / 32f * 0.1f)
            if (!send(Protocol.otaErase(s))) return@launch fail("Erase failed")
            val echo = note() ?: return@launch fail("The pager stopped answering")
            if (echo.firstOrNull() != 1.toByte()) return@launch fail("Unexpected answer while erasing")
        }
        // 2. pages of 256 bytes: fill the pager's buffer, then write it
        val chunk = minOf(128, mtu - 4)
        val pages = (image.size + 255) / 256
        for (p in 0 until pages) {
            _ota.value = OtaState("Writing", 0.1f + 0.85f * p / pages)
            val page = image.copyOfRange(p * 256, minOf(image.size, p * 256 + 256))
            var o = 0
            while (o < page.size) {
                val n = minOf(chunk, page.size - o)
                if (!send(Protocol.otaData(page.copyOfRange(o, o + n)))) return@launch fail("Write failed")
                o += n
            }
            if (!send(Protocol.otaWritePage(p))) return@launch fail("Write failed")
        }
        // 3. verify: stage the expected sum, let the pager sum the bank
        _ota.value = OtaState("Verifying", 0.96f)
        val sum = Protocol.otaSum(image)
        if (!send(Protocol.otaStageSum(sum)) || !send(Protocol.otaLoadStaged())) return@launch fail("Verify failed")
        val staged = note() ?: return@launch fail("The pager stopped answering")
        if (staged.size < 7 || staged[5] != (sum shr 8).toByte() || staged[6] != sum.toByte()) return@launch fail("Verify failed")
        if (!send(Protocol.otaChecksum())) return@launch fail("Verify failed")
        val got = withTimeoutOrNull(10_000) { otaNotes.receive() } ?: return@launch fail("The pager stopped answering")
        if (got.size < 3 || got[0] != 7.toByte()) return@launch fail("Unexpected checksum answer")
        val theirs = ((got[1].toInt() and 0xff) shl 8) or (got[2].toInt() and 0xff)
        if (theirs != sum) return@launch fail("Checksum mismatch (%04X, expected %04X). Nothing was flashed.".format(theirs, sum))
        // 4. flash: the pager copies the bank over its firmware and restarts
        _ota.value = OtaState("Installing", 0.98f)
        send(Protocol.otaFlash())
        _state.update { it.copy(info = null, infoRead = false) }
        delay(8_000)
        _ota.value = OtaState("Done. The pager restarts, this takes a few seconds.", 1f, done = true)
    }

    fun clearOta() {
        if (_ota.value?.done == true) _ota.value = null
    }

    // ---- GATT callbacks ---------------------------------------------------

    private val callback = object : BluetoothGattCallback() {
        override fun onConnectionStateChange(g: BluetoothGatt, status: Int, newState: Int) {
            Log.d(tag, "$address state $status -> $newState")
            if (newState == BluetoothProfile.STATE_CONNECTED) {
                _state.update { it.copy(status = LinkState.Status.Connecting) }
                g.requestMtu(247)
            } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                epdChar = null
                rxtxChar = null
                otaChar = null
                if (ready.isCompleted) ready = CompletableDeferred() // keep waiters of a pending one
                pending?.complete(BluetoothGatt.GATT_FAILURE)
                _state.update { it.copy(status = LinkState.Status.Disconnected, battery = null) }
                // autoConnect keeps the GATT object waiting for the device; only a
                // hard error needs a fresh connection attempt.
                if (status != BluetoothGatt.GATT_SUCCESS && status != 8 /* link timeout */) {
                    g.close()
                    if (gatt === g) gatt = null
                    scope.launch { delay(3_000); connect() }
                }
            }
        }

        override fun onMtuChanged(g: BluetoothGatt, value: Int, status: Int) {
            if (status == BluetoothGatt.GATT_SUCCESS) mtu = value
            g.discoverServices()
        }

        override fun onServicesDiscovered(g: BluetoothGatt, status: Int) {
            epdChar = g.getService(Protocol.EPD_SERVICE)?.getCharacteristic(Protocol.EPD_CHAR)
            rxtxChar = g.getService(Protocol.RXTX_SERVICE)?.getCharacteristic(Protocol.RXTX_CHAR)
            otaChar = g.getService(Protocol.OTA_SERVICE)?.getCharacteristic(Protocol.OTA_CHAR)
            if (epdChar == null) {
                Log.w(tag, "pager service missing, wrong firmware?")
                return
            }
            scope.launch {
                write(rxtxChar, Protocol.setTime())
                val info = read(epdChar)?.let(Protocol::parseInfo)
                _state.update { it.copy(status = LinkState.Status.Connected, info = info, infoRead = true) }
                ready.complete(true)
                subscribeBattery(g)
                if (info?.hardware != null) rxtxChar?.let { enableNotify(g, it) } // button events
                onReady(this@PagerLink)
            }
        }

        override fun onCharacteristicWrite(g: BluetoothGatt, c: BluetoothGattCharacteristic, status: Int) = finishOp(status)
        override fun onDescriptorWrite(g: BluetoothGatt, d: BluetoothGattDescriptor, status: Int) = finishOp(status)

        override fun onCharacteristicRead(g: BluetoothGatt, c: BluetoothGattCharacteristic, value: ByteArray, status: Int) {
            lastRead = value
            if (c.uuid == Protocol.BATTERY_CHAR && value.isNotEmpty()) battery(value[0].toInt() and 0xff)
            finishOp(status)
        }

        @Deprecated("Deprecated in Java")
        override fun onCharacteristicRead(g: BluetoothGatt, c: BluetoothGattCharacteristic, status: Int) {
            @Suppress("DEPRECATION")
            onCharacteristicRead(g, c, c.value ?: ByteArray(0), status)
        }

        override fun onCharacteristicChanged(g: BluetoothGatt, c: BluetoothGattCharacteristic, value: ByteArray) {
            when (c.uuid) {
                Protocol.BATTERY_CHAR -> if (value.isNotEmpty()) battery(value[0].toInt() and 0xff)
                Protocol.OTA_CHAR -> otaNotes.trySend(value.copyOf())
                Protocol.RXTX_CHAR -> Protocol.parseEvent(value)?.let { onEvent(this@PagerLink, it) }
            }
        }

        @Deprecated("Deprecated in Java")
        override fun onCharacteristicChanged(g: BluetoothGatt, c: BluetoothGattCharacteristic) {
            @Suppress("DEPRECATION")
            onCharacteristicChanged(g, c, c.value ?: ByteArray(0))
        }
    }

    private fun battery(level: Int) {
        _state.update { it.copy(battery = level) }
        onBattery(this, level)
    }

    private suspend fun subscribeBattery(g: BluetoothGatt) {
        val c = g.getService(Protocol.BATTERY_SERVICE)?.getCharacteristic(Protocol.BATTERY_CHAR) ?: return
        read(c)
        enableNotify(g, c)
    }
}
