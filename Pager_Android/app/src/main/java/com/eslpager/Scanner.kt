package com.eslpager

import android.annotation.SuppressLint
import android.bluetooth.BluetoothManager
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class Found(val address: String, val name: String, val rssi: Int)

/** Finds pagers ("ESL_XXXXXX") advertising nearby. */
@SuppressLint("MissingPermission")
class Scanner(private val context: Context) {
    private val _found = MutableStateFlow<List<Found>>(emptyList())
    val found: StateFlow<List<Found>> = _found.asStateFlow()
    private val _scanning = MutableStateFlow(false)
    val scanning: StateFlow<Boolean> = _scanning.asStateFlow()

    private val scanner get() = context.getSystemService(BluetoothManager::class.java)?.adapter?.bluetoothLeScanner

    private val callback = object : ScanCallback() {
        override fun onScanResult(type: Int, r: ScanResult) {
            val name = r.scanRecord?.deviceName ?: r.device.name ?: return
            if (!name.startsWith(Protocol.NAME_PREFIX)) return
            val f = Found(r.device.address, name, r.rssi)
            _found.value = (_found.value.filter { it.address != f.address } + f).sortedByDescending { it.rssi }
        }

        override fun onScanFailed(errorCode: Int) {
            _scanning.value = false
        }
    }

    fun start() {
        if (_scanning.value || !Permissions.hasBluetooth(context)) return
        val s = scanner ?: return
        _found.value = emptyList()
        s.startScan(null, ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build(), callback)
        _scanning.value = true
    }

    fun stop() {
        if (!_scanning.value) return
        scanner?.stopScan(callback)
        _scanning.value = false
    }
}
