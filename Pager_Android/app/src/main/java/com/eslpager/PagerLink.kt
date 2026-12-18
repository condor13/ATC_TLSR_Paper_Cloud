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
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull

data class LinkState(
    val address: String? = null,
    val name: String? = null,
    val status: Status = Status.NoDevice,
    val battery: Int? = null,
) {
    enum class Status { NoDevice, Connecting, Connected, Disconnected }
}

/** What the pager is showing, for the preview in the app. */
data class Shown(val title: String, val body: String, val atMs: Long)

/**
 * One GATT connection to the pager, shared by the UI and the notification
 * listener. Android GATT allows a single outstanding operation, so every
 * operation goes through [opMutex] and waits for its callback.
 */
@SuppressLint("MissingPermission") // callers check Permissions.hasBluetooth()
class PagerLink(private val context: Context) {
    private val tag = "PagerLink"
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val adapter get() = context.getSystemService(BluetoothManager::class.java)?.adapter

    private val _state = MutableStateFlow(LinkState())
    val state: StateFlow<LinkState> = _state.asStateFlow()
    private val _shown = MutableStateFlow<Shown?>(null)
    val shown: StateFlow<Shown?> = _shown.asStateFlow()

    private var gatt: BluetoothGatt? = null
    private var epdChar: BluetoothGattCharacteristic? = null
    private var rxtxChar: BluetoothGattCharacteristic? = null
    private var mtu = 23
    private val opMutex = Mutex()
    private var pending: CompletableDeferred<Int>? = null
    private var ready = CompletableDeferred<Boolean>()

    fun setDevice(address: String?, name: String?) {
        if (address == _state.value.address && gatt != null) return
        close()
        _state.value = LinkState(address, name, if (address == null) LinkState.Status.NoDevice else LinkState.Status.Disconnected)
        if (address != null) connect()
    }

    /** Connect if a device is chosen and we are not connected. Safe to call often. */
    fun connect() {
        val address = _state.value.address ?: return
        if (!Permissions.hasBluetooth(context)) return
        if (gatt != null) return
        val device: BluetoothDevice = adapter?.getRemoteDevice(address) ?: return
        _state.update { it.copy(status = LinkState.Status.Connecting) }
        if (ready.isCompleted) ready = CompletableDeferred()
        // autoConnect=true: Android keeps trying in the background, at low power,
        // and reconnects whenever the pager comes back in range.
        gatt = device.connectGatt(context, true, callback, BluetoothDevice.TRANSPORT_LE)
    }

    fun close() {
        gatt?.close()
        gatt = null
        epdChar = null
        rxtxChar = null
        pending?.complete(BluetoothGatt.GATT_FAILURE)
        _state.update { it.copy(status = if (it.address == null) LinkState.Status.NoDevice else LinkState.Status.Disconnected, battery = null) }
    }

    // ---- commands -------------------------------------------------------

    fun sendMessage(title: String, body: String, flags: Int, onDone: (Boolean) -> Unit = {}) = scope.launch {
        val ok = writeAll(Protocol.message(title, body, flags, mtu - 3))
        if (ok) _shown.value = Shown(Protocol.toAscii(title), Protocol.toAscii(body), System.currentTimeMillis())
        onDone(ok)
    }

    fun dismiss() = scope.launch { if (writeAll(listOf(Protocol.dismiss()))) _shown.value = null }
    fun acknowledge() = scope.launch { writeAll(listOf(Protocol.ack())) }
    fun setTapUri(uri: String?, onDone: (Boolean) -> Unit = {}) = scope.launch { onDone(writeAll(listOf(Protocol.tapUri(uri)))) }
    fun syncTime() = scope.launch { awaitReady()?.let { write(rxtxChar, Protocol.setTime()) } }

    private suspend fun awaitReady(): BluetoothGatt? {
        connect()
        return if (withTimeoutOrNull(15_000) { ready.await() } == true) gatt else null
    }

    private suspend fun writeAll(packets: List<ByteArray>): Boolean {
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

    // ---- GATT callbacks ---------------------------------------------------

    private val callback = object : BluetoothGattCallback() {
        override fun onConnectionStateChange(g: BluetoothGatt, status: Int, newState: Int) {
            Log.d(tag, "state $status -> $newState")
            if (newState == BluetoothProfile.STATE_CONNECTED) {
                _state.update { it.copy(status = LinkState.Status.Connecting, name = g.device.name ?: it.name) }
                g.requestMtu(247)
            } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                epdChar = null
                rxtxChar = null
                if (ready.isCompleted) ready = CompletableDeferred() // keep waiters of a pending one
                pending?.complete(BluetoothGatt.GATT_FAILURE)
                _state.update { it.copy(status = LinkState.Status.Disconnected, battery = null) }
                // autoConnect keeps the GATT object waiting for the device; only a
                // hard error needs a fresh connection attempt.
                if (status != BluetoothGatt.GATT_SUCCESS && status != 8 /* link timeout */) {
                    g.close()
                    if (gatt === g) gatt = null
                    scope.launch { kotlinx.coroutines.delay(3_000); connect() }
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
            if (epdChar == null) {
                Log.w(tag, "pager service missing, wrong firmware?")
                return
            }
            _state.update { it.copy(status = LinkState.Status.Connected) }
            ready.complete(true)
            scope.launch {
                write(rxtxChar, Protocol.setTime())
                subscribeBattery(g)
            }
        }

        override fun onCharacteristicWrite(g: BluetoothGatt, c: BluetoothGattCharacteristic, status: Int) = finishOp(status)
        override fun onDescriptorWrite(g: BluetoothGatt, d: BluetoothGattDescriptor, status: Int) = finishOp(status)

        override fun onCharacteristicRead(g: BluetoothGatt, c: BluetoothGattCharacteristic, value: ByteArray, status: Int) {
            if (c.uuid == Protocol.BATTERY_CHAR && value.isNotEmpty()) _state.update { it.copy(battery = value[0].toInt() and 0xff) }
            finishOp(status)
        }

        @Deprecated("Deprecated in Java")
        override fun onCharacteristicRead(g: BluetoothGatt, c: BluetoothGattCharacteristic, status: Int) {
            @Suppress("DEPRECATION")
            onCharacteristicRead(g, c, c.value ?: ByteArray(0), status)
        }

        override fun onCharacteristicChanged(g: BluetoothGatt, c: BluetoothGattCharacteristic, value: ByteArray) {
            if (c.uuid == Protocol.BATTERY_CHAR && value.isNotEmpty()) _state.update { it.copy(battery = value[0].toInt() and 0xff) }
        }

        @Deprecated("Deprecated in Java")
        override fun onCharacteristicChanged(g: BluetoothGatt, c: BluetoothGattCharacteristic) {
            @Suppress("DEPRECATION")
            onCharacteristicChanged(g, c, c.value ?: ByteArray(0))
        }
    }

    private suspend fun subscribeBattery(g: BluetoothGatt) {
        val c = g.getService(Protocol.BATTERY_SERVICE)?.getCharacteristic(Protocol.BATTERY_CHAR) ?: return
        op { g.readCharacteristic(c) }
        g.setCharacteristicNotification(c, true)
        val d = c.getDescriptor(Protocol.CCCD) ?: return
        op {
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
}
