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
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.ParcelUuid
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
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
) {
    val inBootloader: Boolean get() = info?.maxChunk == 0
}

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
)

open class FreeInkBleManager(context: Context) {
    private data class DiscoveredDevice(
        val device: BluetoothDevice,
        val candidate: BleDeviceCandidate,
    )

    private val appContext = context.applicationContext
    private val bluetoothManager =
        appContext.getSystemService(BluetoothManager::class.java)
    private val adapter: BluetoothAdapter?
        get() = bluetoothManager?.adapter
    private val operationMutex = Mutex()
    private var notifications = Channel<ByteArray>(Channel.UNLIMITED)
    private val pendingEvents = ArrayDeque<FreeInkProtocol.Reply>()

    private val _state = MutableStateFlow(BleState())
    open val state: StateFlow<BleState> = _state.asStateFlow()

    private val _uploadProgress = MutableStateFlow(UploadProgress())
    val uploadProgress: StateFlow<UploadProgress> = _uploadProgress.asStateFlow()

    private var discoveredDevices: Map<String, DiscoveredDevice> = emptyMap()

    private val gattHandler = Handler(Looper.getMainLooper())
    private var gatt: BluetoothGatt? = null
    private var commandCharacteristic: BluetoothGattCharacteristic? = null
    private var dataCharacteristic: BluetoothGattCharacteristic? = null
    private var connectionReady: CompletableDeferred<Unit>? = null
    private var characteristicWrite: CompletableDeferred<Unit>? = null
    private var sequence = 0

    private val callback = object : BluetoothGattCallback() {
        @SuppressLint("MissingPermission")
        override fun onConnectionStateChange(
            currentGatt: BluetoothGatt,
            status: Int,
            newState: Int,
        ) {
            if (currentGatt !== gatt) return
            if (newState == BluetoothProfile.STATE_CONNECTED && status == BluetoothGatt.GATT_SUCCESS) {
                if (!currentGatt.requestMtu(247)) {
                    currentGatt.discoverServices()
                }
            } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                currentGatt.close()
                val error = BleTransportException("蓝牙已断开（status=$status）")
                val state = if (status == BluetoothGatt.GATT_SUCCESS) {
                    BleState()
                } else {
                    BleState(phase = BlePhase.ERROR, error = error.message)
                }
                resetSession(state, error)
            }
        }

        @SuppressLint("MissingPermission")
        override fun onMtuChanged(currentGatt: BluetoothGatt, mtu: Int, status: Int) {
            if (currentGatt === gatt) currentGatt.discoverServices()
        }

        @SuppressLint("MissingPermission")
        override fun onServicesDiscovered(currentGatt: BluetoothGatt, status: Int) {
            if (currentGatt !== gatt) return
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
            writeDescriptor(currentGatt, cccd, BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE)
        }

        override fun onDescriptorWrite(
            currentGatt: BluetoothGatt,
            descriptor: BluetoothGattDescriptor,
            status: Int,
        ) {
            if (currentGatt === gatt && descriptor.uuid == CCCD_UUID) {
                if (status == BluetoothGatt.GATT_SUCCESS) {
                    connectionReady?.complete(Unit)
                } else {
                    val error = IllegalStateException("CMD 通知启用失败，status=$status")
                    connectionReady?.completeExceptionally(error)
                }
            }
        }

        override fun onCharacteristicWrite(
            currentGatt: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
            status: Int,
        ) {
            if (currentGatt !== gatt) return
            if (characteristic.uuid == dataCharacteristic?.uuid ||
                characteristic.uuid == commandCharacteristic?.uuid
            ) {
                if (status == BluetoothGatt.GATT_SUCCESS) {
                    characteristicWrite?.complete(Unit)
                } else {
                    characteristicWrite?.completeExceptionally(
                        BleTransportException("蓝牙写入失败（status=$status）"),
                    )
                }
            }
        }

        @Suppress("DEPRECATION")
        override fun onCharacteristicChanged(
            currentGatt: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
        ) {
            if (currentGatt === gatt) notifications.trySend(characteristic.value.copyOf())
        }

        override fun onCharacteristicChanged(
            currentGatt: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
            value: ByteArray,
        ) {
            if (currentGatt === gatt) notifications.trySend(value.copyOf())
        }
    }

    @SuppressLint("MissingPermission")
    suspend fun discover(
        targetAddress: String? = null,
        timeoutMs: Long = 8_000,
    ): List<BleDeviceCandidate> {
        val bleAdapter = adapter ?: error("当前设备没有蓝牙")
        check(bleAdapter.isEnabled) { "请先打开蓝牙" }
        val scanner = bleAdapter.bluetoothLeScanner ?: error("蓝牙扫描器不可用")
        discoveredDevices = emptyMap()
        if (_state.value.phase != BlePhase.CONNECTED) {
            _state.value = BleState(phase = BlePhase.SCANNING)
        }
        val devices = mutableMapOf<String, DiscoveredDevice>()
        val scanFinished = CompletableDeferred<Unit>()
        val scanCallback = object : ScanCallback() {
            override fun onScanResult(callbackType: Int, result: ScanResult) {
                if (!result.isConnectable) return
                val device = result.device
                val address = device.address

                val previous = devices[address]?.candidate
                val advertisedName = result.scanRecord?.deviceName ?: device.name.orEmpty()
                val model = FREEINK_MODELS.firstOrNull { advertisedName.startsWith(it, ignoreCase = true) }
                val hasFreeInkService = result.scanRecord?.serviceUuids?.any {
                    it == SERVICE_UUID || it == OLD_SERVICE_UUID
                } == true
                if (previous == null && model == null && !hasFreeInkService) return

                // A later shortened advertisement should not replace the complete scan response name.
                val name = when {
                    advertisedName.isBlank() -> previous?.name ?: "FreeInk 墨水屏"
                    model != null && advertisedName.equals(model, ignoreCase = true) ->
                        previous?.name?.takeIf { it.startsWith("$model-", ignoreCase = true) }
                            ?: "$model-${address.takeLast(5).replace(":", "")}"
                    else -> advertisedName
                }
                devices[address] = DiscoveredDevice(
                    device,
                    BleDeviceCandidate(address, name, result.rssi),
                )
                // Keep collecting all FreeInk boards even when NFC gave us a
                // target address: a stale/wrong tag address must not hide the
                // only board that is actually advertising.
                if (targetAddress != null && address.equals(targetAddress, ignoreCase = true)) {
                    scanFinished.complete(Unit)
                }
            }

            override fun onScanFailed(errorCode: Int) {
                scanFinished.completeExceptionally(
                    IllegalStateException("蓝牙扫描失败，error=$errorCode"),
                )
            }
        }
        val settings = ScanSettings.Builder()
            .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)
            .build()
        try {
            scanner.startScan(null, settings, scanCallback)
            // Only a specific NFC address can end the scan early. Other scans
            // need the full window to include boards still starting up.
            withTimeoutOrNull(timeoutMs) { scanFinished.await() }
            discoveredDevices = devices.toMap()
            return discoveredDevices.values.map { it.candidate }
                .sortedWith(compareByDescending<BleDeviceCandidate> { it.rssi }.thenBy { it.address })
        } finally {
            runCatching { scanner.stopScan(scanCallback) }
            if (_state.value.phase == BlePhase.SCANNING) {
                _state.value = BleState(phase = BlePhase.DISCONNECTED)
            }
        }
    }

    suspend fun connectToDiscovered(address: String) {
        val discovered = discoveredDevices[address] ?: error("请先扫描并选择附近墨水屏")
        if (_state.value.phase == BlePhase.CONNECTED && _state.value.address == address) return
        connect(discovered.device, discovered.candidate.name)
    }

    @SuppressLint("MissingPermission")
    private suspend fun connect(device: BluetoothDevice, name: String) {
        disconnect()
        notifications = Channel(Channel.UNLIMITED)
        _state.value = BleState(
            phase = BlePhase.CONNECTING,
            name = name,
            address = device.address,
        )
        val ready = CompletableDeferred<Unit>()
        connectionReady = ready
        try {
            gatt = device.connectGatt(
                appContext, false, callback, BluetoothDevice.TRANSPORT_LE,
                BluetoothDevice.PHY_LE_1M_MASK, gattHandler,
            ) ?: throw BleTransportException("无法建立蓝牙连接")
            withTimeoutOrNull(15_000) { ready.await() }
                ?: throw BleTransportException("蓝牙连接超时，请用 NFC 轻贴产品后移开，再试一次。")
            if (gatt?.device != device) throw BleTransportException("墨水屏已断开，请重新连接")
            _state.value = _state.value.copy(phase = BlePhase.CONNECTED)
        } catch (exc: Exception) {
            disconnect()
            throw exc
        }
    }

    suspend fun info(): FreeInkProtocol.DeviceInfo = operationMutex.withLock { infoLocked() }

    private suspend fun infoLocked(): FreeInkProtocol.DeviceInfo {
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
        return info
    }

    suspend fun firmwareInfo(address: String): FirmwareDeviceInfo = operationMutex.withLock {
        checkConnectedTo(address)
        firmwareInfoLocked()
    }

    @SuppressLint("MissingPermission")
    suspend fun updateFirmware(
        address: String,
        image: FirmwareImage,
        onStatus: (String) -> Unit,
        onProgress: (Int) -> Unit,
    ): FirmwareDeviceInfo = operationMutex.withLock {
        checkConnectedTo(address)
        val current = firmwareInfoLocked()
        image.checkFor(current)
        try {
            val boot = if (current.inBootloader) {
                current
            } else {
                onStatus("正在重启到固件更新模式…")
                requestRebootLocked(FirmwareProtocol.ENTER_BOOT, 10_000)
                reconnectFirmwareLocked(address, inBootloader = true)
            }
            onStatus("正在写入固件…")
            val data = dataCharacteristic
            val writeData: (suspend (ByteArray) -> Unit)? = if (data != null &&
                (data.properties and BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE) != 0
            ) {
                { packet -> writeCharacteristic(data, packet, BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE) }
            } else {
                null
            }
            FirmwareTransfer(
                request = { opcode, payload -> exchangeLocked(opcode, payload) },
                writeData = writeData,
            ).write(image, boot, onProgress)

            onStatus("正在校验固件并等待设备重启…")
            requestRebootLocked(FirmwareProtocol.END, 30_000)
            val running = reconnectFirmwareLocked(address, inBootloader = false)
            // All blocks were acknowledged before END. A confirmed App boot also
            // verifies a same-version update if the END acknowledgement was lost.
            check(running.boardId == image.boardId && running.versionCode == image.versionCode &&
                running.imageConfirmed
            ) { "设备已重连，但未确认新固件启动。请重新连接并查询固件版本。" }
            running
        } catch (error: Exception) {
            runCatching { disconnect() }
            throw error
        }
    }

    private fun checkConnectedTo(address: String) {
        val connected = _state.value
        check(connected.phase == BlePhase.CONNECTED && connected.address == address) {
            "目标墨水屏已断开，请重新连接"
        }
    }

    private suspend fun firmwareInfoLocked(): FirmwareDeviceInfo {
        val reply = exchangeLocked(FirmwareProtocol.INFO)
        check(reply.status != 0x01 && reply.status != FirmwareProtocol.STATUS_STATE) {
            "当前固件不支持蓝牙更新，需要先安装支持 OTA 的 FreeInk 固件。"
        }
        return FirmwareDeviceInfo.parse(reply.requireOk().payload)
    }

    private suspend fun requestRebootLocked(opcode: Int, timeoutMs: Long) {
        try {
            exchangeLocked(opcode, timeoutMs = timeoutMs).requireOk()
        } catch (_: BleTransportException) {
            // Reboot can interrupt the final BLE write or its notification.
            // The next connection must prove that the expected mode was reached.
        }
    }

    private suspend fun reconnectFirmwareLocked(address: String, inBootloader: Boolean): FirmwareDeviceInfo {
        withTimeoutOrNull(12_000) { state.first { it.phase != BlePhase.CONNECTED } }
        disconnect()
        // Scan a fresh BluetoothDevice for this static random address after each reboot.
        val info = withTimeoutOrNull(40_000) {
            repeat(2) {
                if (discover(address, timeoutMs = 14_000).isNotEmpty()) {
                    try {
                        connectToDiscovered(address)
                        return@withTimeoutOrNull firmwareInfoLocked()
                    } catch (error: CancellationException) {
                        throw error
                    } catch (_: BleTransportException) {
                        disconnect()
                        delay(500)
                    }
                }
            }
            null
        } ?: error("重启后未找到该墨水屏。请从设备页重新连接。")
        check(info.inBootloader == inBootloader) {
            if (inBootloader) {
                "设备未进入固件更新模式，请重新连接后重试。"
            } else {
                "设备仍处于固件恢复模式，请重新连接并再次更新。"
            }
        }
        return info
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

    open suspend fun upload(
        payload: ByteArray,
        onProgress: (UploadProgress) -> Unit = {},
    ) {
        operationMutex.withLock {
            val info = _state.value.info ?: infoLocked()
            val expected = 2 * ((info.width + 7) / 8) * info.height
            check(info.format == FreeInkProtocol.FORMAT_BWR) { "设备返回了不支持的图像格式 ${info.format}" }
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
        val current = gatt
        try {
            if (current != null) {
                try {
                    current.disconnect()
                } finally {
                    current.close()
                }
            }
        } finally {
            resetSession(BleState(), BleTransportException("蓝牙已断开"))
        }
    }

    private fun resetSession(state: BleState, error: BleTransportException) {
        val ready = connectionReady
        val write = characteristicWrite
        val incoming = notifications
        gatt = null
        commandCharacteristic = null
        dataCharacteristic = null
        connectionReady = null
        characteristicWrite = null
        pendingEvents.clear()
        _state.value = state
        _uploadProgress.value = UploadProgress()
        incoming.close(error)
        ready?.completeExceptionally(error)
        write?.completeExceptionally(error)
    }

    private suspend fun commandLocked(
        opcode: Int,
        payload: ByteArray = byteArrayOf(),
    ): FreeInkProtocol.Reply = exchangeLocked(opcode, payload).requireOk()

    @SuppressLint("MissingPermission")
    private suspend fun exchangeLocked(
        opcode: Int,
        payload: ByteArray = byteArrayOf(),
        timeoutMs: Long = 10_000,
    ): FreeInkProtocol.Reply {
        if (_state.value.phase != BlePhase.CONNECTED) throw BleTransportException("墨水屏尚未连接")
        val seq = nextSequence()
        writeCharacteristic(
            commandCharacteristic ?: error("CMD 特征值不可用"),
            FreeInkProtocol.frame(opcode, seq, payload),
        )
        return waitForReply(opcode or 0x80, seq, timeoutMs)
    }

    private suspend fun waitForDone(sequence: Int, timeoutMs: Long) {
        val event = waitForReply(FreeInkProtocol.EVT_DONE, sequence, timeoutMs)
        check(event.status == FreeInkProtocol.STATUS_OK) {
            "墨水屏刷新失败：${FreeInkProtocol.statusName(event.status)}"
        }
    }

    private suspend fun waitForReply(opcode: Int, sequence: Int, timeoutMs: Long): FreeInkProtocol.Reply {
        if (opcode == FreeInkProtocol.EVT_DONE) {
            val pending = pendingEvents.iterator()
            while (pending.hasNext()) {
                val event = pending.next()
                if (event.sequence == sequence) {
                    pending.remove()
                    return event
                }
            }
        }
        val incoming = notifications
        return withTimeoutOrNull(timeoutMs) {
            while (true) {
                val reply = FreeInkProtocol.parseReply(incoming.receive())
                if (reply != null && reply.opcode == opcode && reply.sequence == sequence) {
                    return@withTimeoutOrNull reply
                }
                if (reply?.opcode == FreeInkProtocol.EVT_DONE && reply.sequence == sequence) {
                    pendingEvents.addLast(reply)
                }
            }
            error("unreachable")
        } ?: throw BleReplyTimeout()
    }

    @SuppressLint("MissingPermission")
    private suspend fun writeCharacteristic(
        characteristic: BluetoothGattCharacteristic,
        value: ByteArray,
        writeType: Int = BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT,
    ) {
        val currentGatt = gatt ?: throw BleTransportException("蓝牙已断开")
        val deferred = CompletableDeferred<Unit>()
        characteristicWrite = deferred
        try {
            val started = if (Build.VERSION.SDK_INT >= 33) {
                currentGatt.writeCharacteristic(characteristic, value, writeType) == BluetoothStatusCodes.SUCCESS
            } else {
                @Suppress("DEPRECATION")
                characteristic.writeType = writeType
                @Suppress("DEPRECATION")
                currentGatt.writeCharacteristic(characteristic.apply { this.value = value })
            }
            if (!started) throw BleTransportException("无法开始蓝牙写入")
            withTimeoutOrNull(10_000) { deferred.await() }
                ?: throw BleTransportException("蓝牙写入超时")
        } finally {
            if (characteristicWrite === deferred) characteristicWrite = null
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
        private val FREEINK_MODELS = listOf("ZKC21V", "ZKC42V")
        private val SERVICE_UUID = ParcelUuid(FreeInkProtocol.serviceUuid)
        private val OLD_SERVICE_UUID = ParcelUuid(FreeInkProtocol.oldServiceUuid)
        private val CCCD_UUID =
            UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")
    }
}
