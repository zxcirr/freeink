package com.freeink.app.ble

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothGattService
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.BluetoothStatusCodes
import android.content.Context
import android.os.Build
import android.util.Log
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import java.util.ArrayDeque
import java.util.UUID

enum class BlePhase {
    DISCONNECTED,
    SCANNING,
    CONNECTING,
    CONNECTED,
    ERROR,
}

data class BleState(
    val phase: BlePhase = BlePhase.DISCONNECTED,
    val name: String? = null,
    val address: String? = null,
    val info: FreeInkProtocol.DeviceInfo? = null,
    val error: String? = null,
)

data class UploadProgress(
    val sent: Int = 0,
    val total: Int = 0,
    val refreshing: Boolean = false,
    val message: String = "",
)

data class BleDeviceCandidate(
    val address: String,
    val name: String,
    val rssi: Int,
    val isFreeInk: Boolean,
)

class FreeInkBleManager(context: Context) {
    private val appContext = context.applicationContext
    private val bluetoothManager =
        appContext.getSystemService(BluetoothManager::class.java)
    private val adapter: BluetoothAdapter?
        get() = bluetoothManager?.adapter
    private val operationMutex = Mutex()
    private val notifications = Channel<ByteArray>(Channel.UNLIMITED)
    private val pendingNotifications = ArrayDeque<ByteArray>()

    private val _state = MutableStateFlow(BleState())
    val state: StateFlow<BleState> = _state.asStateFlow()

    private val _uploadProgress = MutableStateFlow(UploadProgress())
    val uploadProgress: StateFlow<UploadProgress> = _uploadProgress.asStateFlow()

    private val _scanResults = MutableStateFlow<List<BleDeviceCandidate>>(emptyList())
    val scanResults: StateFlow<List<BleDeviceCandidate>> = _scanResults.asStateFlow()

    private val discoveredDevices = mutableMapOf<String, BluetoothDevice>()
    private val discoveredCandidates = mutableMapOf<String, BleDeviceCandidate>()

    private var gatt: BluetoothGatt? = null
    private var commandCharacteristic: BluetoothGattCharacteristic? = null
    private var dataCharacteristic: BluetoothGattCharacteristic? = null
    private var connectionReady: CompletableDeferred<Unit>? = null
    private var descriptorWrite: CompletableDeferred<Unit>? = null
    private var characteristicWrite: CompletableDeferred<Unit>? = null
    private var sequence = 0
    private var scanCallback: android.bluetooth.le.ScanCallback? = null

    private val callback = object : BluetoothGattCallback() {
        @SuppressLint("MissingPermission")
        override fun onConnectionStateChange(
            currentGatt: BluetoothGatt,
            status: Int,
            newState: Int,
        ) {
            if (newState == BluetoothProfile.STATE_CONNECTED && status == BluetoothGatt.GATT_SUCCESS) {
                gatt = currentGatt
                _state.value = _state.value.copy(
                    phase = BlePhase.CONNECTING,
                    name = currentGatt.device.name ?: currentGatt.device.address,
                    address = currentGatt.device.address,
                    error = null,
                )
                if (!currentGatt.requestMtu(247)) {
                    currentGatt.discoverServices()
                }
            } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                currentGatt.close()
                if (connectionReady?.isCompleted == false) {
                    connectionReady?.completeExceptionally(
                        IllegalStateException("BLE 连接失败，status=$status"),
                    )
                }
                connectionReady = null
                commandCharacteristic = null
                dataCharacteristic = null
                gatt = null
                _state.value = BleState(
                    phase = if (status == BluetoothGatt.GATT_SUCCESS) {
                        BlePhase.DISCONNECTED
                    } else {
                        BlePhase.ERROR
                    },
                    error = if (status == BluetoothGatt.GATT_SUCCESS) {
                        null
                    } else {
                        "BLE 已断开，status=$status"
                    },
                )
            }
        }

        @SuppressLint("MissingPermission")
        override fun onMtuChanged(currentGatt: BluetoothGatt, mtu: Int, status: Int) {
            currentGatt.discoverServices()
        }

        @SuppressLint("MissingPermission")
        override fun onServicesDiscovered(currentGatt: BluetoothGatt, status: Int) {
            if (status != BluetoothGatt.GATT_SUCCESS) {
                connectionReady?.completeExceptionally(
                    IllegalStateException("GATT 服务发现失败，status=$status"),
                )
                return
            }
            val chars = findCharacteristics(currentGatt.services)
            val command = chars.first
            val data = chars.second
            if (command == null || data == null) {
                connectionReady?.completeExceptionally(
                    IllegalStateException("未找到 FreeInk GATT 特征值"),
                )
                return
            }
            commandCharacteristic = command
            dataCharacteristic = data
            if (!currentGatt.setCharacteristicNotification(command, true)) {
                connectionReady?.completeExceptionally(
                    IllegalStateException("无法启用 CMD 通知"),
                )
                return
            }
            val cccd = command.getDescriptor(CCCD_UUID)
            if (cccd == null) {
                connectionReady?.complete(Unit)
                return
            }
            descriptorWrite = CompletableDeferred()
            writeDescriptor(currentGatt, cccd, BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE)
        }

        override fun onDescriptorWrite(
            currentGatt: BluetoothGatt,
            descriptor: BluetoothGattDescriptor,
            status: Int,
        ) {
            if (descriptor.uuid == CCCD_UUID) {
                if (status == BluetoothGatt.GATT_SUCCESS) {
                    descriptorWrite?.complete(Unit)
                    connectionReady?.complete(Unit)
                } else {
                    val error = IllegalStateException("CMD 通知启用失败，status=$status")
                    descriptorWrite?.completeExceptionally(error)
                    connectionReady?.completeExceptionally(error)
                }
            }
        }

        override fun onCharacteristicWrite(
            currentGatt: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
            status: Int,
        ) {
            if (characteristic.uuid == dataCharacteristic?.uuid ||
                characteristic.uuid == commandCharacteristic?.uuid
            ) {
                if (status == BluetoothGatt.GATT_SUCCESS) {
                    characteristicWrite?.complete(Unit)
                } else {
                    characteristicWrite?.completeExceptionally(
                        IllegalStateException("GATT 写入失败，status=$status"),
                    )
                }
            }
        }

        @Suppress("DEPRECATION")
        override fun onCharacteristicChanged(
            currentGatt: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
        ) {
            notifications.trySend(characteristic.value.copyOf())
        }

        override fun onCharacteristicChanged(
            currentGatt: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
            value: ByteArray,
        ) {
            notifications.trySend(value.copyOf())
        }
    }

    @SuppressLint("MissingPermission")
    suspend fun scanAndAutoConnect(
        targetAddress: String? = null,
        targetName: String? = null,
        timeoutMs: Long = 10_000,
    ) {
        val bleAdapter = adapter ?: error("当前设备没有蓝牙")
        check(bleAdapter.isEnabled) { "请先打开蓝牙" }
        val scanner = bleAdapter.bluetoothLeScanner ?: error("蓝牙扫描器不可用")
        stopScan()
        disconnect()

        _state.value = BleState(
            phase = BlePhase.SCANNING,
            name = targetName ?: "FreeInk 广播",
        )
        Log.d("FreeInkBle", "scanAndAutoConnect start targetAddress=$targetAddress targetName=$targetName")
        drainNotifications()
        val found = CompletableDeferred<Pair<BluetoothDevice, String>>()
        val fallbackFound = CompletableDeferred<Pair<BluetoothDevice, String>>()
        var loggedFreeInk = false
        val callback = object : android.bluetooth.le.ScanCallback() {
            override fun onScanResult(callbackType: Int, result: android.bluetooth.le.ScanResult) {
                val device = result.device
                val advertisedName = result.scanRecord?.deviceName ?: device.name.orEmpty()
                val hasFreeInkService = result.scanRecord?.serviceUuids?.any { parcelUuid ->
                    parcelUuid.uuid == FreeInkProtocol.serviceUuid ||
                        parcelUuid.uuid == FreeInkProtocol.oldServiceUuid
                } == true
                val addressMatches = targetAddress != null &&
                    device.address.equals(targetAddress, ignoreCase = true)
                val nameMatches = targetName != null &&
                    advertisedName.contains(targetName, ignoreCase = true)
                val freeInkName = advertisedName.startsWith("ZKC21V") ||
                    advertisedName.startsWith("ZKC42V")
                val freeInkCandidate = hasFreeInkService || freeInkName
                val displayName = advertisedName.ifBlank { device.address }
                if (!loggedFreeInk && freeInkCandidate) {
                    loggedFreeInk = true
                    Log.d(
                        "FreeInkBle",
                        "onScanResult addr=${device.address} name=$advertisedName svc=$hasFreeInkService " +
                            "addrMatch=$addressMatches nameMatch=$nameMatches candidate=$freeInkCandidate",
                    )
                }
                discoveredDevices[device.address] = device
                discoveredCandidates[device.address] = BleDeviceCandidate(
                    address = device.address,
                    name = displayName,
                    rssi = result.rssi,
                    isFreeInk = freeInkCandidate,
                )
                _scanResults.value = discoveredCandidates.values
                    .sortedWith(
                        compareByDescending<BleDeviceCandidate> { it.isFreeInk }
                            .thenByDescending { it.rssi },
                    )
                    .take(80)
                if (targetAddress == null) {
                    if ((targetName != null && (nameMatches || hasFreeInkService)) ||
                        (targetName == null && freeInkCandidate)
                    ) {
                        _state.value = _state.value.copy(name = displayName, address = device.address)
                        if (!found.isCompleted) {
                            found.complete(device to displayName)
                        }
                    }
                } else if (addressMatches) {
                    _state.value = _state.value.copy(name = displayName, address = device.address)
                    if (!found.isCompleted) {
                        found.complete(device to displayName)
                    }
                    // The waiting coroutine may already have passed the 1.5s
                    // exact-match preference window and be waiting on the
                    // fallback deferred; complete it too so an exact match
                    // arriving later still wakes the scan immediately.
                    if (!fallbackFound.isCompleted) {
                        fallbackFound.complete(device to displayName)
                    }
                } else if (freeInkCandidate &&
                    (targetName == null || nameMatches || hasFreeInkService)
                ) {
                    // A tag written with a placeholder address must not block
                    // reconnecting to the board's real random BLE address.
                    if (!fallbackFound.isCompleted) {
                        _state.value = _state.value.copy(name = displayName, address = device.address)
                        fallbackFound.complete(device to displayName)
                    }
                }
            }

            override fun onScanFailed(errorCode: Int) {
                val error = IllegalStateException("BLE 扫描失败，error=$errorCode")
                if (!found.isCompleted) found.completeExceptionally(error)
                if (!fallbackFound.isCompleted) fallbackFound.completeExceptionally(error)
            }
        }
        scanCallback = callback
        val settings = android.bluetooth.le.ScanSettings.Builder()
            .setScanMode(android.bluetooth.le.ScanSettings.SCAN_MODE_LOW_LATENCY)
            .build()
        scanner.startScan(
            null,
            settings,
            callback,
        )
        try {
            val winner = withTimeout(timeoutMs) {
                if (targetAddress == null) {
                    found.await()
                } else {
                    // Prefer an exact address match for 1.5s, then fall back
                    // to any matching FreeInk advertisement (e.g. after a tag
                    // was written with a placeholder address). Do NOT wrap
                    // this in coroutineScope + async + select: the unselected
                    // async child would keep coroutineScope waiting until the
                    // outer timeout even after a device was already found.
                    withTimeoutOrNull(1500) { found.await() } ?: fallbackFound.await()
                }
            }
            stopScan()
            Log.d("FreeInkBle", "scanAndAutoConnect winner=${winner.second} ${winner.first.address}")
            connect(winner.first, winner.second)
        } catch (exc: TimeoutCancellationException) {
            Log.e("FreeInkBle", "scanAndAutoConnect timeout targetAddress=$targetAddress targetName=$targetName")
            stopScan()
            _state.value = BleState(
                phase = BlePhase.ERROR,
                error = "10 秒内没有发现目标墨水屏",
            )
            throw IllegalStateException("未发现目标墨水屏（可能在休眠，请先用 NFC 贴近唤醒）", exc)
        } finally {
            stopScan()
        }
    }

    @SuppressLint("MissingPermission")
    suspend fun discover(durationMs: Long = 8000) {
        val bleAdapter = adapter ?: error("当前设备没有蓝牙")
        check(bleAdapter.isEnabled) { "请先打开蓝牙" }
        val scanner = bleAdapter.bluetoothLeScanner ?: error("蓝牙扫描器不可用")
        stopScan()
        discoveredDevices.clear()
        discoveredCandidates.clear()
        _scanResults.value = emptyList()
        val wasConnected = _state.value.phase == BlePhase.CONNECTED
        if (!wasConnected) {
            _state.value = BleState(phase = BlePhase.SCANNING, name = "蓝牙列表")
        }
        val callback = object : android.bluetooth.le.ScanCallback() {
            override fun onScanResult(callbackType: Int, result: android.bluetooth.le.ScanResult) {
                val device = result.device
                val advertisedName = result.scanRecord?.deviceName ?: device.name.orEmpty()
                val hasFreeInkService = result.scanRecord?.serviceUuids?.any { parcelUuid ->
                    parcelUuid.uuid == FreeInkProtocol.serviceUuid ||
                        parcelUuid.uuid == FreeInkProtocol.oldServiceUuid
                } == true
                val freeInkName = advertisedName.startsWith("ZKC21V") ||
                    advertisedName.startsWith("ZKC42V")
                val displayName = advertisedName.ifBlank { device.address }
                discoveredDevices[device.address] = device
                discoveredCandidates[device.address] = BleDeviceCandidate(
                    address = device.address,
                    name = displayName,
                    rssi = result.rssi,
                    isFreeInk = hasFreeInkService || freeInkName,
                )
                _scanResults.value = discoveredCandidates.values
                    .sortedWith(
                        compareByDescending<BleDeviceCandidate> { it.isFreeInk }
                            .thenByDescending { it.rssi },
                    )
                    .take(80)
            }
        }
        scanCallback = callback
        val settings = android.bluetooth.le.ScanSettings.Builder()
            .setScanMode(android.bluetooth.le.ScanSettings.SCAN_MODE_LOW_LATENCY)
            .build()
        scanner.startScan(null, settings, callback)
        try {
            delay(durationMs)
        } finally {
            stopScan()
            if (!wasConnected && _state.value.phase == BlePhase.SCANNING) {
                _state.value = BleState(phase = BlePhase.DISCONNECTED)
            }
        }
    }

    suspend fun connectToDiscovered(address: String) {
        val device = discoveredDevices[address.uppercase()]
            ?: discoveredDevices.entries.firstOrNull { it.key.equals(address, ignoreCase = true) }?.value
            ?: error("请先扫描并选择附近设备")
        val candidate = discoveredCandidates.values.firstOrNull {
            it.address.equals(address, ignoreCase = true)
        }
        connect(device, candidate?.name)
    }

    @SuppressLint("MissingPermission")
    private fun stopScan() {
        val scanner = adapter?.bluetoothLeScanner
        val callback = scanCallback
        if (scanner != null && callback != null) {
            scanner.stopScan(callback)
        }
        scanCallback = null
    }

    private fun drainNotifications() {
        while (notifications.tryReceive().isSuccess) {
            // Discard notifications from a previous GATT session.
        }
        pendingNotifications.clear()
    }

    @SuppressLint("MissingPermission")
    private suspend fun connect(device: BluetoothDevice, advertisedName: String? = null) {
        _state.value = BleState(
            phase = BlePhase.CONNECTING,
            name = advertisedName?.ifBlank { null } ?: device.name ?: device.address,
            address = device.address,
        )
        val ready = CompletableDeferred<Unit>()
        connectionReady = ready
        withContext(Dispatchers.Main.immediate) {
            gatt = device.connectGatt(appContext, false, callback, BluetoothDevice.TRANSPORT_LE)
        }
        try {
            withTimeout(15_000) { ready.await() }
            _state.value = _state.value.copy(phase = BlePhase.CONNECTED)
        } catch (exc: Exception) {
            disconnect()
            throw exc
        }
    }

    suspend fun info(): FreeInkProtocol.DeviceInfo = operationMutex.withLock {
        val reply = commandLocked(FreeInkProtocol.CMD_INFO)
        check(reply.payload.size >= 8) { "INFO 响应长度不足" }
        val info = FreeInkProtocol.DeviceInfo(
            version = reply.payload[0].toInt() and 0xFF,
            width = FreeInkProtocol.readU16(reply.payload, 1),
            height = FreeInkProtocol.readU16(reply.payload, 3),
            format = reply.payload[5].toInt() and 0xFF,
            maxChunk = FreeInkProtocol.readU16(reply.payload, 6),
        )
        _state.value = _state.value.copy(info = info)
        info
    }

    suspend fun clear() {
        operationMutex.withLock {
            val reply = commandLocked(FreeInkProtocol.CMD_CLEAR)
            waitForDone(reply.sequence, 60_000)
        }
    }

    suspend fun abort() {
        operationMutex.withLock {
            commandLocked(FreeInkProtocol.CMD_ABORT)
        }
    }

    suspend fun upload(
        payload: ByteArray,
        onProgress: (UploadProgress) -> Unit = {},
    ) {
        operationMutex.withLock {
            val info = _state.value.info ?: run {
                val response = commandLocked(FreeInkProtocol.CMD_INFO)
                check(response.payload.size >= 8) { "INFO 响应长度不足" }
                FreeInkProtocol.DeviceInfo(
                    response.payload[0].toInt() and 0xFF,
                    FreeInkProtocol.readU16(response.payload, 1),
                    FreeInkProtocol.readU16(response.payload, 3),
                    response.payload[5].toInt() and 0xFF,
                    FreeInkProtocol.readU16(response.payload, 6),
                ).also { _state.value = _state.value.copy(info = it) }
            }
            val expected = 2 * ((info.width + 7) / 8) * info.height
            check(info.format == 2) { "设备返回了不支持的图像格式 ${info.format}" }
            check(payload.size == expected) {
                "图像大小不匹配，实际 ${payload.size}，需要 $expected"
            }
            val crc = FreeInkProtocol.crc32(payload)
            val beginPayload = FreeInkProtocol.u16(info.width) +
                FreeInkProtocol.u16(info.height) +
                byteArrayOf(info.format.toByte()) +
                FreeInkProtocol.u32(payload.size.toLong()) +
                FreeInkProtocol.u32(crc)
            commandLocked(FreeInkProtocol.CMD_BEGIN, beginPayload)

            val chunk = info.maxChunk.coerceIn(1, 240)
            var sent = 0
            while (sent < payload.size) {
                val end = (sent + chunk).coerceAtMost(payload.size)
                val packet = FreeInkProtocol.u32(sent.toLong()) + payload.copyOfRange(sent, end)
                writeCharacteristic(dataCharacteristic ?: error("DATA 特征值不可用"), packet)
                sent = end
                val progress = UploadProgress(sent = sent, total = payload.size)
                _uploadProgress.value = progress
                onProgress(progress)
            }

            val commit = commandLocked(
                FreeInkProtocol.CMD_COMMIT,
                FreeInkProtocol.u32(crc),
            )
            val refreshing = UploadProgress(
                sent = payload.size,
                total = payload.size,
                refreshing = true,
                message = "墨水屏刷新中，约 15–30 秒",
            )
            _uploadProgress.value = refreshing
            onProgress(refreshing)
            waitForDone(commit.sequence, 60_000)
            val done = UploadProgress(
                sent = payload.size,
                total = payload.size,
                message = "刷新完成",
            )
            _uploadProgress.value = done
            onProgress(done)
        }
    }

    @SuppressLint("MissingPermission")
    fun disconnect() {
        stopScan()
        val current = gatt
        gatt = null
        commandCharacteristic = null
        dataCharacteristic = null
        connectionReady = null
        if (current != null) {
            current.disconnect()
        }
        _state.value = BleState()
        _uploadProgress.value = UploadProgress()
    }

    @SuppressLint("MissingPermission")
    private suspend fun commandLocked(
        opcode: Int,
        payload: ByteArray = byteArrayOf(),
    ): FreeInkProtocol.Reply {
        check(_state.value.phase == BlePhase.CONNECTED) { "墨水屏尚未连接" }
        val seq = nextSequence()
        writeCharacteristic(
            commandCharacteristic ?: error("CMD 特征值不可用"),
            FreeInkProtocol.frame(opcode, seq, payload),
        )
        val reply = waitForReply(opcode or 0x80, seq, 10_000)
        check(reply.status == FreeInkProtocol.STATUS_OK) {
            "设备拒绝命令 0x${opcode.toString(16)}：${FreeInkProtocol.statusName(reply.status)}"
        }
        return reply
    }

    private suspend fun waitForDone(sequence: Int, timeoutMs: Long) {
        val event = waitForReply(FreeInkProtocol.EVT_DONE, sequence, timeoutMs)
        check(event.status == FreeInkProtocol.STATUS_OK) {
            "墨水屏刷新失败：${FreeInkProtocol.statusName(event.status)}"
        }
    }

    private suspend fun waitForReply(opcode: Int, sequence: Int, timeoutMs: Long): FreeInkProtocol.Reply {
        val match = takePending(opcode, sequence)
        if (match != null) {
            return match
        }
        return withTimeout(timeoutMs) {
            while (true) {
                val reply = FreeInkProtocol.parseReply(notifications.receive())
                if (reply != null && reply.opcode == opcode && reply.sequence == sequence) {
                    return@withTimeout reply
                }
                if (reply != null) {
                    pendingNotifications.addLast(
                        byteArrayOf(
                            reply.opcode.toByte(),
                            reply.sequence.toByte(),
                            reply.status.toByte(),
                        ) + reply.payload,
                    )
                }
            }
            error("unreachable")
        }
    }

    private fun takePending(opcode: Int, sequence: Int): FreeInkProtocol.Reply? {
        val iterator = pendingNotifications.iterator()
        while (iterator.hasNext()) {
            val reply = FreeInkProtocol.parseReply(iterator.next())
            if (reply?.opcode == opcode && reply.sequence == sequence) {
                iterator.remove()
                return reply
            }
        }
        return null
    }

    @SuppressLint("MissingPermission")
    private suspend fun writeCharacteristic(
        characteristic: BluetoothGattCharacteristic,
        value: ByteArray,
    ) {
        val currentGatt = gatt ?: error("GATT 尚未连接")
        val deferred = CompletableDeferred<Unit>()
        characteristicWrite = deferred
        val started = if (Build.VERSION.SDK_INT >= 33) {
            currentGatt.writeCharacteristic(
                characteristic,
                value,
                BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT,
            ) == BluetoothStatusCodes.SUCCESS
        } else {
            @Suppress("DEPRECATION")
            characteristic.writeType = BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
            @Suppress("DEPRECATION")
            currentGatt.writeCharacteristic(characteristic.apply { this.value = value })
        }
        if (!started) {
            characteristicWrite = null
            error("无法开始 GATT 写入")
        }
        try {
            withTimeout(10_000) { deferred.await() }
        } finally {
            characteristicWrite = null
        }
    }

    @SuppressLint("MissingPermission")
    private fun writeDescriptor(
        currentGatt: BluetoothGatt,
        descriptor: BluetoothGattDescriptor,
        value: ByteArray,
    ) {
        if (Build.VERSION.SDK_INT >= 33) {
            currentGatt.writeDescriptor(descriptor, value)
        } else {
            @Suppress("DEPRECATION")
            descriptor.value = value
            @Suppress("DEPRECATION")
            currentGatt.writeDescriptor(descriptor)
        }
    }

    private fun nextSequence(): Int {
        sequence = (sequence + 1) and 0xFF
        if (sequence == 0) {
            sequence = 1
        }
        return sequence
    }

    private fun findCharacteristics(
        services: List<BluetoothGattService>,
    ): Pair<BluetoothGattCharacteristic?, BluetoothGattCharacteristic?> {
        val service = services.firstOrNull {
            it.uuid == FreeInkProtocol.serviceUuid || it.uuid == FreeInkProtocol.oldServiceUuid
        } ?: return null to null
        val cmd = service.getCharacteristic(FreeInkProtocol.commandUuid)
            ?: service.getCharacteristic(FreeInkProtocol.oldCommandUuid)
        val data = service.getCharacteristic(FreeInkProtocol.dataUuid)
            ?: service.getCharacteristic(FreeInkProtocol.oldDataUuid)
        return cmd to data
    }

    companion object {
        private val CCCD_UUID =
            UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")
    }
}
