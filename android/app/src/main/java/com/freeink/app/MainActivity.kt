package com.freeink.app

import android.Manifest
import android.app.Activity
import android.app.Application
import android.bluetooth.BluetoothAdapter
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.provider.OpenableColumns
import android.provider.Settings
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.Nfc
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.TextFields
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.freeink.app.ble.BleDeviceCandidate
import com.freeink.app.ble.BlePhase
import com.freeink.app.ble.BleState
import com.freeink.app.ble.FirmwareImage
import com.freeink.app.ble.FreeInkBleManager
import com.freeink.app.ble.FreeInkProtocol
import com.freeink.app.cards.CalendarCardRenderer
import com.freeink.app.cards.CalendarOnlineClient
import com.freeink.app.cards.StatusCardKind
import com.freeink.app.cards.StatusCardRenderer
import com.freeink.app.cards.StatusImageCard
import com.freeink.app.cards.TextCardTemplate
import com.freeink.app.cards.WeatherClient
import com.freeink.app.data.SavedTag
import com.freeink.app.data.TagStore
import com.freeink.app.editor.CanvasDocument
import com.freeink.app.editor.CanvasEditor
import com.freeink.app.editor.Ink
import com.freeink.app.editor.render
import com.freeink.app.image.BwrQuantizer
import com.freeink.app.image.TestCardGenerator
import com.freeink.app.nfc.NfcManager
import com.freeink.app.nfc.NfcTagContract
import com.freeink.app.ui.CreationScreen
import com.freeink.app.ui.MoreScreen
import com.freeink.app.ui.PhotoOptions
import com.freeink.app.update.AppUpdates
import com.freeink.app.update.DownloadedApp
import com.freeink.app.update.UpdateDownloads
import com.freeink.app.update.UpdateSource
import com.freeink.app.update.UpdateSources
import java.io.IOException
import java.time.LocalDate
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONException

enum class AppScreen {
    HOME,
    IMAGE,
    CALENDAR,
    CREATE,
    MORE,
}

enum class NfcAction {
    NONE,
    WAKE,
    WRITE,
    WRITING,
}

enum class FirmwareUpdatePhase {
    IDLE,
    PICKING,
    CHECKING,
    CONFIRMING,
    UPDATING,
}

data class FirmwareSelection(
    val name: String,
    val image: FirmwareImage,
    val currentVersion: Long,
)

data class FirmwareUpdateState(
    val phase: FirmwareUpdatePhase = FirmwareUpdatePhase.IDLE,
    val address: String? = null,
    val deviceName: String? = null,
    val selection: FirmwareSelection? = null,
    val downloadPercent: Int? = null,
    val written: Int = 0,
    val message: String? = null,
) {
    val active: Boolean get() = phase != FirmwareUpdatePhase.IDLE
}

data class AppUpdateState(
    val checking: Boolean = false,
    val downloadPercent: Int? = null,
    val downloaded: DownloadedApp? = null,
    val message: String? = null,
)

enum class BoardType(
    val label: String,
    val advertisedName: String,
    val width: Int,
    val height: Int,
    val visibleWidth: Int,
    val visibleHeight: Int,
) {
    ZKC21V("ZKC21V 2.13\"", "ZKC21V", 128, 250, 250, 122),
    ZKC42V("ZKC42V 4.2\"", "ZKC42V", 400, 300, 400, 300);

    companion object {
        fun fromSize(width: Int?, height: Int?): BoardType? =
            entries.firstOrNull { it.width == width && it.height == height }
    }
}

data class UiState(
    val screen: AppScreen = AppScreen.HOME,
    val board: BoardType = BoardType.ZKC42V,
    val ble: BleState = BleState(),
    val status: String = "准备就绪",
    val nfcAction: NfcAction = NfcAction.NONE,
    val sourceBitmap: Bitmap? = null,
    val previewBitmap: Bitmap? = null,
    val threshold: Float = 128f,
    val redThreshold: Float = 110f,
    val dither: Boolean = false,
    val rotate: Int = 0,
    val preparingPhoto: Boolean = false,
    val mirrorX: Boolean = false,
    val mirrorY: Boolean = false,
    val stretch: Boolean = false,
    val calendarDate: String = LocalDate.now().toString(),
    val calendarCity: String = "苏州",
    val cardBitmap: Bitmap? = null,
    val uploadSent: Int = 0,
    val uploadTotal: Int = 0,
    val uploadRefreshing: Boolean = false,
    val deviceChoices: List<BleDeviceCandidate> = emptyList(),
    val connectionBusy: Boolean = false,
    val statusBitmap: Bitmap? = null,
    val statusBoard: BoardType? = null,
    val statusBitmapBoard: BoardType? = null,
    val statusLabel: String? = null,
    val uploadSource: String? = null,
    val uploadActive: Boolean = false,
    val clearing: Boolean = false,
    val firmwareUpdate: FirmwareUpdateState = FirmwareUpdateState(),
    val firmwareSource: String = UpdateSource.FIRMWARE.defaultUrl,
    val appUpdate: AppUpdateState = AppUpdateState(),
    val appSource: String = UpdateSource.APP.defaultUrl,
) {
    val deviceAvailable: Boolean
        get() = ble.phase == BlePhase.CONNECTED && !connectionBusy && !uploadActive &&
            !clearing && !firmwareUpdate.active && nfcAction == NfcAction.NONE

    val displayAvailable: Boolean get() = deviceAvailable && !ble.inBootloader

    internal val canvasPalette: List<Ink>
        get() {
            val info = ble.info
            if (ble.phase != BlePhase.CONNECTED || info == null) return Ink.entries
            return if (info.format == FreeInkProtocol.FORMAT_BWR &&
                BoardType.fromSize(info.width, info.height) == board
            ) Ink.entries else emptyList()
        }

    val canSendCanvas: Boolean
        get() = displayAvailable && ble.info != null && canvasPalette.isNotEmpty()

    val canBeginFirmwareUpdate: Boolean get() = deviceAvailable && !appUpdate.checking

    val canInstallAppUpdate: Boolean
        get() = !firmwareUpdate.active && !uploadActive && !clearing && !connectionBusy
}

class FreeInkViewModel internal constructor(
    application: Application,
    val ble: FreeInkBleManager,
) : AndroidViewModel(application) {
    constructor(application: Application) : this(application, FreeInkBleManager(application))

    private val updateSources = UpdateSources(application)
    private val _state = MutableStateFlow(
        UiState(
            firmwareSource = updateSources.url(UpdateSource.FIRMWARE),
            appSource = updateSources.url(UpdateSource.APP),
        ),
    )
    val state: StateFlow<UiState> = _state.asStateFlow()

    internal val editor = CanvasEditor(_state.value.board)
    val nfc = NfcManager(application)
    private val tagStore = TagStore(application)
    private var nfcReaderRequest = 0
    private var pendingNfcTag: NfcTagContract.TagLaunchInfo? = null
    private var uploadJob: Job? = null
    private var imagePreviewJob: Job? = null
    private var imagePreviewGeneration = 0L
    private var connectJob: Job? = null
    private var activeNfcKey: String? = null
    private var backgroundDisconnectJob: Job? = null
    private var idleDisconnectJob: Job? = null
    private var lastActivityAt = 0L
    private var externalFlowActive = false
    private var hostResumed = true

    companion object {
        private const val MAX_PHOTO_EDGE_PX = 2048
        private const val IDLE_DISCONNECT_MS = 120_000L
        private const val BACKGROUND_DISCONNECT_MS = 60_000L
        private const val NFC_RELEASE_DELAY_MS = 700L
    }

    init {
        var previousBlePhase = BlePhase.DISCONNECTED
        viewModelScope.launch {
            ble.state.collectLatest { bleState ->
                val board = boardFromInfo(bleState)
                val boardChanged = board != null && board != _state.value.board
                _state.update { current ->
                    current.copy(
                        ble = bleState,
                        board = board ?: current.board,
                    )
                }
                if (boardChanged) {
                    editor.setBoard(_state.value.board)
                    scheduleImagePreview()
                }
                if (bleState.phase == BlePhase.CONNECTED &&
                    previousBlePhase != BlePhase.CONNECTED
                ) {
                    lastActivityAt = SystemClock.elapsedRealtime()
                    armIdleDisconnect()
                } else if (bleState.phase != BlePhase.CONNECTED) {
                    idleDisconnectJob?.cancel()
                    idleDisconnectJob = null
                    lastActivityAt = 0L
                }
                previousBlePhase = bleState.phase
            }
        }
        viewModelScope.launch {
            ble.uploadProgress.collectLatest { progress ->
                if (progress.refreshing || (progress.total > 0 && progress.sent < progress.total)) {
                    lastActivityAt = SystemClock.elapsedRealtime()
                }
                _state.update {
                    it.copy(
                        uploadSent = progress.sent,
                        uploadTotal = progress.total,
                        uploadRefreshing = progress.refreshing,
                        status = progress.message.ifBlank { it.status },
                    )
                }
            }
        }
        tagStore.load()?.let { saved ->
            BoardType.fromSize(saved.width, saved.height)?.let(::selectBoard)
            _state.update {
                it.copy(
                    status = "上次连接：${saved.alias.ifBlank { saved.name }}",
                )
            }
        }
    }

    fun selectScreen(screen: AppScreen) {
        if (_state.value.firmwareUpdate.active) return
        _state.update { it.copy(screen = screen) }
    }

    fun onHostStart() {
        hostResumed = true
        backgroundDisconnectJob?.cancel()
        backgroundDisconnectJob = null
        if (ble.state.value.phase == BlePhase.CONNECTED) {
            lastActivityAt = SystemClock.elapsedRealtime()
            armIdleDisconnect()
        }
    }

    fun onHostStop() {
        hostResumed = false
        idleDisconnectJob?.cancel()
        idleDisconnectJob = null
        if (externalFlowActive || _state.value.firmwareUpdate.active)
            return
        backgroundDisconnectJob?.cancel()
        backgroundDisconnectJob = viewModelScope.launch {
            delay(BACKGROUND_DISCONNECT_MS)
            while (hostResumed == false && externalFlowActive == false &&
                ble.state.value.phase == BlePhase.CONNECTED &&
                (_state.value.clearing || _state.value.uploadRefreshing ||
                    (_state.value.uploadTotal > 0 &&
                        _state.value.uploadSent < _state.value.uploadTotal))
            ) {
                delay(1000)
            }
            if (!hostResumed && !externalFlowActive && !_state.value.firmwareUpdate.active &&
                ble.state.value.phase == BlePhase.CONNECTED
            ) {
                ble.disconnect()
                _state.update {
                    it.copy(status = "App 已进入后台，连接已断开；墨水屏将自动休眠省电")
                }
            }
        }
    }

    fun noteUserActivity() {
        if (ble.state.value.phase != BlePhase.CONNECTED) return
        lastActivityAt = SystemClock.elapsedRealtime()
        if (hostResumed) armIdleDisconnect()
    }

    private fun armIdleDisconnect() {
        idleDisconnectJob?.cancel()
        if (!hostResumed || _state.value.firmwareUpdate.active || ble.state.value.phase != BlePhase.CONNECTED) return
        if (lastActivityAt == 0L) lastActivityAt = SystemClock.elapsedRealtime()
        idleDisconnectJob = viewModelScope.launch {
            while (true) {
                val elapsed = SystemClock.elapsedRealtime() - lastActivityAt
                val remaining = IDLE_DISCONNECT_MS - elapsed
                if (remaining > 0) {
                    delay(remaining)
                }
                if (!hostResumed || ble.state.value.phase != BlePhase.CONNECTED) {
                    return@launch
                }
                val current = _state.value
                val busy = externalFlowActive || current.firmwareUpdate.active || current.clearing ||
                    current.uploadRefreshing ||
                    (current.uploadTotal > 0 && current.uploadSent < current.uploadTotal)
                if (busy) {
                    delay(1000)
                    continue
                }
                if (SystemClock.elapsedRealtime() - lastActivityAt < IDLE_DISCONNECT_MS) {
                    continue
                }
                ble.disconnect()
                _state.update {
                    it.copy(status = "2 分钟无操作，已自动断开蓝牙以省电")
                }
                return@launch
            }
        }
    }

    fun setExternalFlowActive(active: Boolean) {
        externalFlowActive = active
        if (active) {
            backgroundDisconnectJob?.cancel()
            backgroundDisconnectJob = null
            lastActivityAt = SystemClock.elapsedRealtime()
        } else {
            lastActivityAt = SystemClock.elapsedRealtime()
            if (hostResumed) {
                armIdleDisconnect()
            } else {
                onHostStop()
            }
        }
    }

    fun showStatus(message: String) {
        _state.update { it.copy(status = message) }
    }

    fun selectBoard(board: BoardType) {
        if (_state.value.ble.phase == BlePhase.CONNECTED || board == _state.value.board) return
        editor.setBoard(board)
        _state.update { it.copy(board = board) }
        scheduleImagePreview()
    }

    fun handleIntent(intent: Intent?) {
        val info = NfcTagContract.parseIntent(intent)
            ?: NfcTagContract.parseRawNdefIntent(intent)
            ?: NfcTagContract.parseTechIntent(intent)
            ?: return
        connectFromNfc(info)
    }

    fun onBluetoothPermissionsResult(granted: Boolean) {
        val info = pendingNfcTag
        pendingNfcTag = null
        if (!granted) {
            showStatus("蓝牙权限被拒绝，无法扫描墨水屏")
        } else if (info != null) {
            connectFromNfc(info)
        }
    }

    private fun connectFromNfc(info: NfcTagContract.TagLaunchInfo) {
        if (_state.value.firmwareUpdate.active) return
        selectScreen(AppScreen.HOME)
        if (ble.state.value.phase != BlePhase.CONNECTED) {
            val taggedBoard = BoardType.entries.firstOrNull {
                info.width == it.width || info.height == it.height ||
                    info.name?.startsWith(it.advertisedName, ignoreCase = true) == true
            }
            if (taggedBoard != null && taggedBoard != _state.value.board) selectBoard(taggedBoard)
        }
        val application = getApplication<Application>()
        val canScan = requiredPermissions().all {
            application.checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED
        }
        if (!canScan) {
            pendingNfcTag = info
            showStatus("已读到 NFC，请移开手机。允许蓝牙权限后即可连接。")
            return
        }
        scanForDevices(autoConnect = true, nfcTag = info)
    }

    fun startNfcWake(activity: Activity) {
        if (_state.value.nfcAction != NfcAction.NONE || _state.value.connectionBusy ||
            _state.value.firmwareUpdate.active
        ) return
        val request = ++nfcReaderRequest
        _state.update {
            it.copy(nfcAction = NfcAction.WAKE, deviceChoices = emptyList(), status = "等待 NFC 轻贴…")
        }
        runCatching {
            nfc.enableReaderMode(activity) { tag ->
                val tagInfo = NfcTagContract.readLaunchInfo(tag)
                activity.runOnUiThread {
                    if (request != nfcReaderRequest || _state.value.nfcAction != NfcAction.WAKE) {
                        return@runOnUiThread
                    }
                    nfc.disableReaderMode(activity)
                    _state.update { it.copy(nfcAction = NfcAction.NONE) }
                    connectFromNfc(tagInfo ?: NfcTagContract.TagLaunchInfo(null, null, null, null))
                }
            }
        }.onFailure { error ->
            _state.update {
                it.copy(nfcAction = NfcAction.NONE, status = error.message ?: "无法开启 NFC")
            }
        }
    }

    fun cancelNfcReader(activity: Activity) {
        val action = _state.value.nfcAction
        if (action != NfcAction.WAKE && action != NfcAction.WRITE) return
        nfcReaderRequest++
        nfc.disableReaderMode(activity)
        _state.update { it.copy(nfcAction = NfcAction.NONE, status = "已取消 NFC 操作") }
    }

    fun startNfcWrite(activity: Activity) {
        if (_state.value.nfcAction != NfcAction.NONE || _state.value.connectionBusy ||
            _state.value.firmwareUpdate.active
        ) return
        val request = ++nfcReaderRequest
        _state.update {
            it.copy(nfcAction = NfcAction.WRITE, status = "请将要写入的 NFC 标签贴近手机并保持不动")
        }
        runCatching {
            nfc.enableReaderMode(activity) { tag ->
                activity.runOnUiThread {
                    if (request != nfcReaderRequest || _state.value.nfcAction != NfcAction.WRITE) {
                        return@runOnUiThread
                    }
                    _state.update {
                        it.copy(
                            nfcAction = NfcAction.WRITING,
                            status = "已检测到 NFC 标签，正在写入，请保持不动…",
                        )
                    }
                    writeNfc(activity, tag)
                }
            }
        }.onFailure { error ->
            _state.update {
                it.copy(nfcAction = NfcAction.NONE, status = error.message ?: "无法开启 NFC")
            }
        }
    }

    private fun writeNfc(activity: Activity, tag: android.nfc.Tag) {
        val connected = ble.state.value.takeIf { it.phase == BlePhase.CONNECTED }
        val board = connected?.let(::boardFromInfo) ?: _state.value.board
        val message = NfcTagContract.buildNdefMessage(
            address = connected?.address ?: presetNfcAddress(board),
            name = connected?.name ?: board.advertisedName,
            width = board.width,
            height = board.height,
        )
        viewModelScope.launch(Dispatchers.IO) {
            val result = NfcTagContract.writeToTag(tag, message)
            withContext(Dispatchers.Main) {
                if (!activity.isDestroyed) nfc.disableReaderMode(activity)
                _state.update {
                    it.copy(
                        nfcAction = NfcAction.NONE,
                        status = result.fold(
                            onSuccess = {
                                if (connected != null) {
                                    "NFC 写入成功。下次用手机轻贴后移开，即可连接这台墨水屏。"
                                } else {
                                    "NFC 写入成功。连接目标墨水屏后重新写入，即可用 NFC 直连该设备。"
                                }
                            },
                            onFailure = { error ->
                                val detail = error.message?.takeIf { msg -> msg.isNotBlank() }
                                    ?: error.javaClass.simpleName
                                "NFC 写入失败：$detail"
                            },
                        ),
                    )
                }
            }
        }
    }

    fun scanBluetooth(autoConnect: Boolean) {
        if (_state.value.connectionBusy || _state.value.nfcAction != NfcAction.NONE) return
        scanForDevices(autoConnect)
    }

    private fun scanForDevices(autoConnect: Boolean, nfcTag: NfcTagContract.TagLaunchInfo? = null) {
        val targetAddress = nfcTag?.address?.takeIf { address ->
            BluetoothAdapter.checkBluetoothAddress(address) &&
                BoardType.entries.none { presetNfcAddress(it) == address }
        }
        val fromNfc = nfcTag != null
        val status = if (fromNfc) {
            "已读到 NFC，请移开手机，正在寻找墨水屏…"
        } else {
            "正在扫描附近的 FreeInk 墨水屏…"
        }
        startConnectionFlow(status, nfcKey = nfcTag?.let { targetAddress.orEmpty() }) {
            val connected = ble.state.value
            if (connected.phase == BlePhase.CONNECTED &&
                (targetAddress == null || connected.address.equals(targetAddress, ignoreCase = true))
            ) {
                showStatus("已连接 ${connected.name ?: connected.address.orEmpty()}，请移开手机。")
                return@startConnectionFlow
            }
            if (fromNfc) delay(NFC_RELEASE_DELAY_MS)
            val devices = ble.discover(targetAddress, timeoutMs = if (fromNfc) 10_000 else 8_000)
            val exact = targetAddress?.let { target ->
                devices.firstOrNull { it.address.equals(target, ignoreCase = true) }
            }
            val tagAddressMismatch = fromNfc && targetAddress != null && exact == null
            when {
                devices.isEmpty() -> showStatus(
                    if (targetAddress != null) {
                        "未发现 NFC 对应的墨水屏。请重新轻贴产品，读到标签后移开手机。"
                    } else {
                        "附近没有正在广播的 FreeInk 墨水屏。请用 NFC 轻贴产品后移开。"
                    },
                )
                autoConnect && exact != null -> connectToDevice(exact)
                autoConnect && devices.size == 1 -> {
                    val device = devices.single()
                    if (tagAddressMismatch) {
                        showStatus("NFC 标签地址与当前墨水屏不一致，正在连接 ${device.name}…")
                    }
                    connectToDevice(device)
                    if (tagAddressMismatch) {
                        showStatus("已连接 ${device.name}。NFC 标签地址已失效，请在「更多」中重新写入 NFC 标签。")
                    }
                }
                else -> _state.update {
                    it.copy(
                        deviceChoices = devices,
                        status = if (tagAddressMismatch) {
                            "NFC 标签地址未匹配到设备，发现 ${devices.size} 台 FreeInk 墨水屏，请选择"
                        } else {
                            "发现 ${devices.size} 台 FreeInk 墨水屏"
                        },
                    )
                }
            }
        }
    }

    fun selectDevice(device: BleDeviceCandidate) {
        if (device !in _state.value.deviceChoices) return
        startConnectionFlow("正在连接 ${device.name}…") {
            connectToDevice(device)
        }
    }

    fun dismissDeviceChoices() {
        _state.update { it.copy(deviceChoices = emptyList()) }
    }

    private suspend fun connectToDevice(device: BleDeviceCandidate) {
        showStatus("正在连接 ${device.name}…")
        ble.connectToDiscovered(device.address)
        val info = try {
            ble.info()
        } catch (error: Exception) {
            ble.disconnect()
            throw error
        }
        tagStore.save(
            SavedTag(address = device.address, name = device.name, width = info.width, height = info.height),
        )
        showStatus(
            if (info.maxChunk == 0) {
                "已连接 ${device.name} 的恢复模式，可在「更多」更新固件。"
            } else {
                "已连接 ${device.name}"
            },
        )
    }

    private fun startConnectionFlow(status: String, nfcKey: String? = null, action: suspend () -> Unit) {
        if (_state.value.firmwareUpdate.active) return
        val previousJob = connectJob
        if (nfcKey != null && nfcKey == activeNfcKey && previousJob?.isActive == true) return
        previousJob?.cancel()
        activeNfcKey = nfcKey
        _state.update { it.copy(connectionBusy = true, deviceChoices = emptyList(), status = status) }
        connectJob = viewModelScope.launch {
            try {
                previousJob?.join()
                action()
            } catch (_: TimeoutCancellationException) {
                showStatus("蓝牙连接超时，请用 NFC 轻贴产品后移开，再试一次。")
            } catch (error: CancellationException) {
                throw error
            } catch (_: SecurityException) {
                showStatus("请允许蓝牙权限后再连接墨水屏")
            } catch (error: Exception) {
                showStatus(error.message ?: "蓝牙连接失败")
            } finally {
                if (isActive) _state.update { it.copy(connectionBusy = false) }
            }
        }
    }

    fun disconnect() {
        if (_state.value.firmwareUpdate.active) return
        connectJob?.cancel()
        connectJob = null
        activeNfcKey = null
        idleDisconnectJob?.cancel()
        idleDisconnectJob = null
        ble.disconnect()
        _state.update {
            it.copy(
                connectionBusy = false,
                deviceChoices = emptyList(),
                status = "已断开。再次使用时，请用 NFC 轻贴产品后移开。",
            )
        }
    }

    fun clear() {
        if (!_state.value.displayAvailable) return
        _state.update { it.copy(clearing = true, status = "正在清屏") }
        viewModelScope.launch {
            try {
                ble.clear()
                showStatus("清屏完成")
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                showStatus(error.message ?: "清屏失败")
            } finally {
                _state.update { it.copy(clearing = false) }
            }
        }
    }

    fun beginFirmwareSelection(): Boolean = beginFirmwareUpdate(FirmwareUpdatePhase.PICKING) != null

    private fun beginFirmwareUpdate(
        phase: FirmwareUpdatePhase,
        message: String? = null,
    ): FirmwareUpdateState? {
        if (!_state.value.canBeginFirmwareUpdate) return null
        val target = ble.state.value
        if (target.phase != BlePhase.CONNECTED) return null
        val address = target.address ?: return null
        backgroundDisconnectJob?.cancel()
        idleDisconnectJob?.cancel()
        val update = FirmwareUpdateState(
            phase = phase,
            address = address,
            deviceName = target.name ?: address,
            message = message,
        )
        _state.update { it.copy(firmwareUpdate = update) }
        return update
    }

    fun checkFirmwareUpdate() {
        val update = beginFirmwareUpdate(FirmwareUpdatePhase.CHECKING, "正在检查固件…") ?: return
        val address = checkNotNull(update.address)
        val source = _state.value.firmwareSource
        viewModelScope.launch {
            try {
                val device = ble.firmwareInfo(address)
                val release = withContext(Dispatchers.IO) { UpdateDownloads.firmwareRelease(source, device.boardId) }
                if (!device.inBootloader && release.versionCode <= device.versionCode) {
                    val message = if (release.versionCode == device.versionCode) {
                        "当前已是最新固件（${release.version}）。"
                    } else {
                        "当前固件版本号 ${device.versionCode}，高于来源版本号 ${release.versionCode}。"
                    }
                    finishFirmwareUpdate(message)
                    return@launch
                }
                check(release.asset.size <= device.maxImageSize) { "固件超过设备允许的大小" }
                val label = "在线固件 ${release.version}"
                _state.update {
                    it.copy(firmwareUpdate = update.copy(message = "正在下载固件…", downloadPercent = 0))
                }
                val image = withContext(Dispatchers.IO) {
                    UpdateDownloads.downloadFirmware(release) { percent ->
                        _state.update { it.copy(firmwareUpdate = it.firmwareUpdate.copy(downloadPercent = percent)) }
                    }
                }
                image.checkFor(device)
                confirmFirmwareUpdate(update, FirmwareSelection(label, image, device.versionCode))
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                finishFirmwareUpdate(onlineUpdateError(error))
            }
        }
    }

    fun onFirmwareDocumentSelected(uri: Uri?) {
        val update = _state.value.firmwareUpdate
        if (update.phase != FirmwareUpdatePhase.PICKING) return
        val address = update.address ?: return
        if (uri == null) {
            finishFirmwareUpdate()
            return
        }

        _state.update {
            it.copy(firmwareUpdate = update.copy(phase = FirmwareUpdatePhase.CHECKING, message = "正在检查固件…"))
        }
        viewModelScope.launch {
            try {
                val device = ble.firmwareInfo(address)
                val (name, image) = withContext(Dispatchers.IO) {
                    val resolver = getApplication<Application>().contentResolver
                    val file = resolver.openInputStream(uri) ?: error("无法打开固件文件")
                    val image = file.use { FirmwareImage.read(it) }
                    val name = runCatching {
                        resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
                            if (it.moveToFirst()) it.getString(0) else null
                        }
                    }.getOrNull() ?: "固件文件"
                    name to image
                }
                image.checkFor(device)
                confirmFirmwareUpdate(update, FirmwareSelection(name, image, device.versionCode))
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                finishFirmwareUpdate(error.message ?: "无法读取固件")
            }
        }
    }

    private fun confirmFirmwareUpdate(update: FirmwareUpdateState, selection: FirmwareSelection) {
        _state.update {
            it.copy(
                firmwareUpdate = update.copy(
                    phase = FirmwareUpdatePhase.CONFIRMING,
                    selection = selection,
                    downloadPercent = null,
                    message = null,
                ),
            )
        }
    }

    fun cancelFirmwareConfirmation() {
        if (_state.value.firmwareUpdate.phase == FirmwareUpdatePhase.CONFIRMING) finishFirmwareUpdate()
    }

    fun startFirmwareUpdate() {
        val update = _state.value.firmwareUpdate
        if (update.phase != FirmwareUpdatePhase.CONFIRMING) return
        val address = update.address ?: return
        val selection = update.selection ?: return
        _state.update {
            it.copy(firmwareUpdate = update.copy(phase = FirmwareUpdatePhase.UPDATING, message = "正在准备更新…"))
        }
        viewModelScope.launch {
            try {
                val running = ble.updateFirmware(
                    address = address,
                    image = selection.image,
                    onStatus = { message ->
                        _state.update { it.copy(firmwareUpdate = it.firmwareUpdate.copy(message = message)) }
                    },
                    onProgress = { written ->
                        _state.update { it.copy(firmwareUpdate = it.firmwareUpdate.copy(written = written)) }
                    },
                )
                finishFirmwareUpdate("更新完成，已确认设备启动（版本号 ${running.versionCode}）。")
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                finishFirmwareUpdate("更新未完成。${error.message ?: "请重新连接设备后重试。"}")
            }
        }
    }

    private fun finishFirmwareUpdate(message: String? = null) {
        _state.update { it.copy(firmwareUpdate = FirmwareUpdateState(message = message)) }
        lastActivityAt = SystemClock.elapsedRealtime()
        if (hostResumed) armIdleDisconnect() else onHostStop()
    }

    fun saveUpdateSource(source: UpdateSource, url: String): String? {
        val validated = try {
            updateSources.save(source, url)
        } catch (error: IllegalArgumentException) {
            return error.message ?: "更新地址无效"
        }
        applyUpdateSource(source, validated)
        return null
    }

    fun restoreUpdateSource(source: UpdateSource) {
        updateSources.reset(source)
        applyUpdateSource(source, source.defaultUrl)
    }

    private fun applyUpdateSource(source: UpdateSource, url: String) {
        _state.update {
            when (source) {
                UpdateSource.FIRMWARE -> if (it.firmwareSource == url) it else it.copy(
                    firmwareSource = url,
                    firmwareUpdate = it.firmwareUpdate.copy(message = null),
                )
                UpdateSource.APP -> if (it.appSource == url) it else it.copy(
                    appSource = url,
                    appUpdate = AppUpdateState(),
                )
            }
        }
    }

    fun checkAppUpdate() {
        val current = _state.value
        if (current.firmwareUpdate.active || current.appUpdate.checking) return
        _state.update { it.copy(appUpdate = AppUpdateState(checking = true, message = "正在检查应用更新…")) }
        viewModelScope.launch {
            try {
                val release = withContext(Dispatchers.IO) { UpdateDownloads.appRelease(current.appSource) }
                val downloaded = if (release.isNewerThan(BuildConfig.VERSION_NAME, BuildConfig.VERSION_CODE.toLong())) {
                    _state.update {
                        it.copy(appUpdate = it.appUpdate.copy(message = "正在下载应用…", downloadPercent = 0))
                    }
                    withContext(Dispatchers.IO) {
                        AppUpdates.download(getApplication(), release) { percent ->
                            _state.update { it.copy(appUpdate = it.appUpdate.copy(downloadPercent = percent)) }
                        }
                    }
                } else {
                    null
                }
                val message = if (downloaded != null) {
                    "已下载 FreeInk ${downloaded.version}。"
                } else {
                    "当前已是最新应用版本。"
                }
                _state.update { it.copy(appUpdate = AppUpdateState(downloaded = downloaded, message = message)) }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                _state.update { it.copy(appUpdate = AppUpdateState(message = onlineUpdateError(error))) }
            }
        }
    }

    fun installDownloadedApp(activity: Activity, requestPermission: ((Intent) -> Unit)? = null) {
        val current = _state.value
        if (!current.canInstallAppUpdate) return
        val downloaded = current.appUpdate.downloaded ?: return
        if (!downloaded.file.isFile) {
            _state.update { it.copy(appUpdate = AppUpdateState(message = "安装包已被清理，请重新检查更新。")) }
            return
        }
        try {
            if (activity.packageManager.canRequestPackageInstalls()) {
                activity.startActivity(AppUpdates.installIntent(activity, downloaded))
            } else if (requestPermission != null) {
                requestPermission(
                    Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${activity.packageName}")),
                )
            } else {
                showAppUpdateMessage("允许 FreeInk 安装应用后，即可继续。")
            }
        } catch (_: ActivityNotFoundException) {
            showAppUpdateMessage("系统安装程序不可用。")
        } catch (error: Exception) {
            showAppUpdateMessage(error.message ?: "无法打开应用安装程序")
        }
    }

    private fun showAppUpdateMessage(message: String) =
        _state.update { it.copy(appUpdate = it.appUpdate.copy(message = message)) }

    private fun onlineUpdateError(error: Exception): String = when (error) {
        is JSONException -> "更新清单格式不正确，请检查更新地址。"
        is IOException -> "无法获取更新文件，请检查网络和更新地址。"
        else -> error.message ?: "无法获取更新"
    }

    fun abort() {
        if (_state.value.firmwareUpdate.active) return
        val wasActive = _state.value.uploadActive
        uploadJob?.cancel()
        uploadJob = null
        _state.update {
            it.copy(
                uploadActive = false,
                uploadRefreshing = false,
                uploadSent = 0,
                uploadTotal = 0,
                uploadSource = null,
                status = "已取消传输",
            )
        }
        if (!wasActive) return
        viewModelScope.launch {
            runCatching { ble.abort() }
                .onFailure { error ->
                    _state.update { it.copy(status = error.message ?: "取消失败") }
                }
        }
    }

    fun loadImage(uri: Uri, useAsBackground: Boolean = false) {
        viewModelScope.launch {
            val bitmap = withContext(Dispatchers.IO) {
                val resolver = getApplication<Application>().contentResolver
                try {
                    // Keep enough detail for cropping while leaving room for the editor history.
                    val options = BitmapFactory.Options().apply { inJustDecodeBounds = true; inSampleSize = 1 }
                    resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) }
                    options.inJustDecodeBounds = false
                    while (maxOf(options.outWidth, options.outHeight) / options.inSampleSize > MAX_PHOTO_EDGE_PX) {
                        options.inSampleSize *= 2
                    }
                    resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) }
                } catch (_: IOException) {
                    null
                } catch (_: SecurityException) {
                    null
                }
            }
            if (bitmap == null) {
                showStatus("无法读取图片")
                return@launch
            }
            _state.update {
                it.copy(sourceBitmap = bitmap, previewBitmap = null, status = "图片已载入")
            }
            if (useAsBackground) editor.changePaper(editor.page.paper.withTemplate(TextCardTemplate.PHOTO))
            scheduleImagePreview()
        }
    }

    fun updateImageOptions(
        threshold: Float = _state.value.threshold,
        redThreshold: Float = _state.value.redThreshold,
        dither: Boolean = _state.value.dither,
        rotate: Int = _state.value.rotate,
        mirrorX: Boolean = _state.value.mirrorX,
        mirrorY: Boolean = _state.value.mirrorY,
        stretch: Boolean = _state.value.stretch,
    ) {
        _state.update {
            it.copy(
                threshold = threshold,
                redThreshold = redThreshold,
                dither = dither,
                rotate = rotate,
                mirrorX = mirrorX,
                mirrorY = mirrorY,
                stretch = stretch,
            )
        }
        scheduleImagePreview()
    }

    private fun scheduleImagePreview() {
        val snapshot = _state.value
        val source = snapshot.sourceBitmap
        imagePreviewGeneration += 1
        val generation = imagePreviewGeneration
        imagePreviewJob?.cancel()
        imagePreviewJob = null
        if (source == null) return
        _state.update { it.copy(preparingPhoto = true) }
        imagePreviewJob = viewModelScope.launch {
            val preview = withContext(Dispatchers.Default) {
                val board = snapshot.board
                val prepared = BwrQuantizer.prepareForPreview(
                    source = source,
                    width = board.visibleWidth,
                    height = board.visibleHeight,
                    rotate = snapshot.rotate,
                    mirrorX = snapshot.mirrorX,
                    mirrorY = snapshot.mirrorY,
                    stretch = snapshot.stretch,
                )
                BwrQuantizer.quantizePreview(
                    source = prepared,
                    threshold = snapshot.threshold.toInt(),
                    redThreshold = snapshot.redThreshold.toInt(),
                    dither = snapshot.dither,
                )
            }
            if (generation == imagePreviewGeneration) {
                _state.update { it.copy(previewBitmap = preview, preparingPhoto = false) }
            }
        }
    }

    fun selectStatusBoard(board: BoardType) {
        _state.update {
            it.copy(
                statusBoard = board,
                statusBitmap = null,
                statusBitmapBoard = null,
                statusLabel = null,
                status = "状态牌尺寸已切换为 ${board.label}",
            )
        }
    }

    fun generateStatusCard(kind: StatusCardKind) {
        val current = _state.value
        val board = current.statusBoard ?: current.board
        viewModelScope.launch {
            val bitmap = withContext(Dispatchers.Default) {
                StatusCardRenderer.render(board.visibleWidth, board.visibleHeight, kind)
            }
            _state.update {
                it.copy(
                    statusBitmap = bitmap,
                    statusBitmapBoard = board,
                    statusLabel = kind.title,
                    status = "已生成「${kind.title}」状态图（${board.label}）",
                )
            }
        }
    }

    fun generateStatusImage(card: StatusImageCard) {
        viewModelScope.launch {
            val bitmap = withContext(Dispatchers.Default) {
                BitmapFactory.decodeResource(
                    getApplication<Application>().resources,
                    card.resourceId,
                    BitmapFactory.Options().apply { inScaled = false },
                )
            }
            if (bitmap == null) {
                _state.update { it.copy(status = "无法读取「${card.title}」图片") }
                return@launch
            }
            _state.update {
                it.copy(
                    statusBoard = card.board,
                    statusBitmap = bitmap,
                    statusBitmapBoard = card.board,
                    statusLabel = card.title,
                    status = "已选择「${card.title}」图片状态牌（${card.board.label}）",
                )
            }
        }
    }

    fun previewTestCard() {
        val current = _state.value
        val board = current.statusBoard ?: current.board
        viewModelScope.launch {
            val bitmap = withContext(Dispatchers.Default) {
                TestCardGenerator.create(
                    board.visibleWidth,
                    board.visibleHeight,
                    board.advertisedName,
                )
            }
            _state.update {
                it.copy(
                    statusBoard = board,
                    statusBitmap = bitmap,
                    statusBitmapBoard = board,
                    statusLabel = "测试卡",
                    status = "已生成测试卡预览（${board.label}）",
                )
            }
        }
    }

    fun sendStatusPreview() {
        val current = _state.value
        val bitmap = current.statusBitmap ?: return
        val board = current.statusBitmapBoard ?: current.statusBoard ?: current.board
        sendBitmap(bitmap, board, sourceTag = "more")
    }

    fun editImage() {
        editor.changePaper(editor.page.paper.withTemplate(TextCardTemplate.PHOTO))
        selectScreen(AppScreen.CREATE)
    }

    fun sendImage() {
        val current = _state.value
        val preview = current.previewBitmap ?: return
        if (current.canSendCanvas && !current.preparingPhoto) sendArtwork(preview, current.board, AppScreen.IMAGE)
    }

    fun sendCanvas(base: Bitmap) {
        val current = _state.value
        if (!current.canSendCanvas || editor.hasActiveGesture || editor.board != current.board ||
            base.width != current.board.visibleWidth || base.height != current.board.visibleHeight
        ) return
        if (editor.page.paper.template == TextCardTemplate.PHOTO &&
            (current.preparingPhoto || current.previewBitmap == null)
        ) return
        sendArtwork(base, current.board, AppScreen.CREATE, editor.page)
    }

    fun sendCard(bitmap: Bitmap) {
        sendBitmap(bitmap, _state.value.board, sourceTag = "card")
    }

    private fun sendArtwork(
        bitmap: Bitmap,
        board: BoardType,
        source: AppScreen,
        document: CanvasDocument? = null,
    ) {
        val current = _state.value
        if (!current.displayAvailable) return
        val address = current.ble.address
        if (address == null || !ble.state.value.matchesArtwork(address, board)) {
            showStatus("墨水屏已切换。请确认画布尺寸后重新发送。")
            return
        }
        sendBitmap(bitmap, board, sourceTag = source.name, artworkTarget = address, document = document)
    }

    private fun BleState.matchesArtwork(target: String, board: BoardType): Boolean =
        phase == BlePhase.CONNECTED && address == target && boardFromInfo(this) == board &&
            info?.format == FreeInkProtocol.FORMAT_BWR && !inBootloader

    private fun sendBitmap(
        source: Bitmap,
        board: BoardType = _state.value.board,
        sourceTag: String? = null,
        artworkTarget: String? = null,
        document: CanvasDocument? = null,
    ) {
        val current = _state.value
        if (current.firmwareUpdate.active || current.clearing || current.uploadActive) return
        if (current.ble.inBootloader) {
            showStatus("设备处于固件恢复模式，请在「更多」中更新固件。")
            return
        }
        uploadJob?.cancel()
        _state.update {
            it.copy(
                uploadSource = sourceTag,
                uploadActive = true,
                uploadSent = 0,
                uploadTotal = 0,
                uploadRefreshing = false,
                status = "正在准备上传",
            )
        }
        uploadJob = viewModelScope.launch(Dispatchers.Default) {
            try {
                // Snapshot only the committed layers, off the UI thread, after the send guards.
                val frame = document?.render(source)
                val result = try {
                    BwrQuantizer.forPanel(frame ?: source, board)
                } finally {
                    frame?.recycle()
                }
                withContext(Dispatchers.Main) {
                    if (artworkTarget != null) {
                        check(ble.state.value.matchesArtwork(artworkTarget, board)) {
                            "目标墨水屏已断开或显示参数已变更，请确认后重新发送。"
                        }
                    }
                    _state.update { it.copy(status = "开始传输") }
                    ble.upload(result.wirePayload) { progress ->
                        _state.update {
                            it.copy(
                                uploadSent = progress.sent,
                                uploadTotal = progress.total,
                                uploadRefreshing = progress.refreshing,
                                status = progress.message.ifBlank { "正在传输" },
                            )
                        }
                    }
                    _state.update {
                        it.copy(
                            uploadActive = false,
                            uploadRefreshing = false,
                            status = "已发送到墨水屏",
                        )
                    }
                }
            } catch (exc: CancellationException) {
                withContext(NonCancellable + Dispatchers.Main) {
                    _state.update {
                        it.copy(
                            uploadActive = false,
                            uploadRefreshing = false,
                            status = "已取消传输",
                        )
                    }
                }
                throw exc
            } catch (exc: Exception) {
                withContext(NonCancellable + Dispatchers.Main) {
                    _state.update {
                        it.copy(
                            uploadActive = false,
                            uploadRefreshing = false,
                            status = exc.message ?: "发送失败",
                        )
                    }
                }
            }
        }
    }

    fun updateCalendarDate(value: String) {
        _state.update { it.copy(calendarDate = value) }
    }

    fun updateCalendarCity(value: String) {
        _state.update { it.copy(calendarCity = value) }
    }

    fun renderCalendar() {
        val current = _state.value
        val date = runCatching { LocalDate.parse(current.calendarDate) }.getOrNull()
        if (date == null) {
            _state.update { it.copy(status = "日期格式应为 YYYY-MM-DD") }
            return
        }
        viewModelScope.launch {
            _state.update { it.copy(status = "正在获取在线日历与中文天气") }
            val weatherDeferred = async { WeatherClient.fetch(current.calendarCity) }
            val onlineDeferred = async { CalendarOnlineClient.fetch(date) }
            val weather = weatherDeferred.await()
            val online = onlineDeferred.await()
            val bitmap = withContext(Dispatchers.Default) {
                if (current.board == BoardType.ZKC21V) {
                    CalendarCardRenderer.renderDaily(date, current.calendarCity, weather, online)
                } else {
                    CalendarCardRenderer.render(date, current.calendarCity, weather, online)
                }
            }
            _state.update {
                it.copy(
                    cardBitmap = bitmap,
                    status = if (online != null) {
                        "月历已生成（在线日历/天气）"
                    } else {
                        "月历已生成（离线农历，在线接口不可用）"
                    },
                )
            }
        }
    }

    private fun boardFromInfo(state: BleState): BoardType? =
        state.info?.let { BoardType.fromSize(it.width, it.height) }

    private fun presetNfcAddress(board: BoardType): String = when (board) {
        BoardType.ZKC21V -> "A5:5A:00:00:21:C0"
        BoardType.ZKC42V -> "A5:5A:00:00:42:C0"
    }

    override fun onCleared() {
        ble.disconnect()
        super.onCleared()
    }
}

class MainActivity : ComponentActivity() {
    private val viewModel by viewModels<FreeInkViewModel>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.getInsetsController(window, window.decorView).isAppearanceLightStatusBars = true
        if (savedInstanceState == null) viewModel.handleIntent(intent)
        setContent {
            FreeInkApp(viewModel, this)
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        viewModel.handleIntent(intent)
    }

    override fun onStart() {
        super.onStart()
        viewModel.onHostStart()
    }

    override fun onStop() {
        viewModel.cancelNfcReader(this)
        viewModel.onHostStop()
        super.onStop()
    }

    override fun onUserInteraction() {
        super.onUserInteraction()
        viewModel.noteUserActivity()
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun FreeInkApp(viewModel: FreeInkViewModel, activity: Activity) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val updating = state.firmwareUpdate.phase == FirmwareUpdatePhase.UPDATING
    DisposableEffect(activity, updating) {
        if (updating) activity.window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        onDispose {
            if (updating) activity.window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }
    val snackbar = remember { SnackbarHostState() }
    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) {
        viewModel.onBluetoothPermissionsResult(
            requiredPermissions().all { activity.checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED },
        )
    }
    LaunchedEffect(Unit) {
        val permissions = requiredPermissions()
            .filter { activity.checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }
        if (permissions.isNotEmpty()) {
            permissionLauncher.launch(permissions.toTypedArray())
        } else {
            viewModel.onBluetoothPermissionsResult(granted = true)
        }
    }
    LaunchedEffect(state.status) {
        if (state.status.isNotBlank() && state.status != "准备就绪") {
            snackbar.showSnackbar(state.status)
        }
    }
    var fullScreen by rememberSaveable(state.screen) { mutableStateOf(false) }
    val immersive = fullScreen && state.screen == AppScreen.CREATE
    MaterialTheme {
        Scaffold(
            topBar = {
                if (state.screen != AppScreen.CREATE) TopAppBar(
                    title = { Text("FreeInk") },
                    actions = {
                        if (state.ble.phase == BlePhase.CONNECTED) {
                            Icon(
                                imageVector = Icons.Default.Refresh,
                                contentDescription = "已连接",
                                modifier = Modifier.padding(end = 16.dp),
                            )
                        }
                    },
                )
            },
            bottomBar = {
                if (!immersive) NavigationBar {
                    NavigationBarItem(
                        selected = state.screen == AppScreen.HOME,
                        onClick = { viewModel.selectScreen(AppScreen.HOME) },
                        enabled = !state.firmwareUpdate.active,
                        icon = { Icon(Icons.Default.Home, null) },
                        label = { Text("设备") },
                    )
                    NavigationBarItem(
                        selected = state.screen == AppScreen.IMAGE,
                        onClick = { viewModel.selectScreen(AppScreen.IMAGE) },
                        enabled = !state.firmwareUpdate.active,
                        icon = { Icon(Icons.Default.Image, null) },
                        label = { Text("相册") },
                    )
                    NavigationBarItem(
                        selected = state.screen == AppScreen.CALENDAR,
                        onClick = { viewModel.selectScreen(AppScreen.CALENDAR) },
                        enabled = !state.firmwareUpdate.active,
                        icon = { Icon(Icons.Default.CalendarMonth, null) },
                        label = { Text("日历") },
                    )
                    NavigationBarItem(
                        selected = state.screen == AppScreen.CREATE,
                        onClick = { viewModel.selectScreen(AppScreen.CREATE) },
                        enabled = !state.firmwareUpdate.active,
                        icon = { Icon(Icons.Default.TextFields, null) },
                        label = { Text("创作") },
                    )
                    NavigationBarItem(
                        selected = state.screen == AppScreen.MORE,
                        onClick = { viewModel.selectScreen(AppScreen.MORE) },
                        enabled = !state.firmwareUpdate.active,
                        icon = { Icon(Icons.Default.MoreHoriz, null) },
                        label = { Text("更多") },
                    )
                }
            },
            snackbarHost = { SnackbarHost(snackbar) },
        ) { padding ->
            Surface(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding),
            ) {
                when (state.screen) {
                    AppScreen.HOME -> DeviceScreen(state, viewModel, activity)
                    AppScreen.IMAGE -> ImageScreen(state, viewModel)
                    AppScreen.CREATE -> CreationScreen(state, viewModel, activity, immersive) { fullScreen = it }
                    AppScreen.CALENDAR -> CalendarScreen(state, viewModel)
                    AppScreen.MORE -> MoreScreen(state, viewModel, activity)
                }
            }
        }
        if (state.deviceChoices.isNotEmpty()) {
            DeviceChoiceDialog(
                devices = state.deviceChoices,
                onSelect = viewModel::selectDevice,
                onNfc = { viewModel.startNfcWake(activity) },
                onDismiss = viewModel::dismissDeviceChoices,
            )
        }
    }
}

private fun requiredPermissions(): List<String> =
    if (Build.VERSION.SDK_INT >= 31) {
        listOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT)
    } else {
        listOf(
            Manifest.permission.ACCESS_FINE_LOCATION,
            Manifest.permission.ACCESS_COARSE_LOCATION,
        )
    }

@Composable
private fun DeviceScreen(state: UiState, viewModel: FreeInkViewModel, activity: Activity) {
    val waitingForNfc = state.nfcAction == NfcAction.WAKE
    val canStartConnection = !state.connectionBusy && state.nfcAction == NfcAction.NONE
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Card(modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    state.ble.name ?: "未连接墨水屏",
                    style = MaterialTheme.typography.titleLarge,
                )
                Text(
                    when (state.ble.phase) {
                        BlePhase.CONNECTED -> {
                            val info = state.ble.info
                            "已连接 · ${state.ble.address.orEmpty()} · " +
                                "${info?.width ?: state.board.width}×${info?.height ?: state.board.height}"
                        }
                        BlePhase.SCANNING -> "正在扫描附近的墨水屏…"
                        BlePhase.CONNECTING -> "正在建立蓝牙连接…"
                        BlePhase.ERROR -> state.ble.error ?: "连接错误"
                        BlePhase.DISCONNECTED -> "未连接"
                    },
                )
            }
        }

        Card(modifier = Modifier.fillMaxWidth()) {
            Column(
                Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text("目标板型", style = MaterialTheme.typography.titleMedium)
                Text(
                    "${state.board.label} · ${state.board.visibleWidth}×${state.board.visibleHeight}",
                    style = MaterialTheme.typography.bodyMedium,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    BoardType.entries.forEach { board ->
                        FilterChip(
                            selected = state.board == board,
                            enabled = !state.connectionBusy && state.ble.phase != BlePhase.CONNECTED,
                            onClick = { viewModel.selectBoard(board) },
                            label = { Text(board.label) },
                        )
                    }
                }
            }
        }

        Button(
            onClick = {
                if (waitingForNfc) viewModel.cancelNfcReader(activity) else viewModel.startNfcWake(activity)
            },
            enabled = canStartConnection || waitingForNfc,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Icon(Icons.Default.Nfc, null)
            Spacer(Modifier.width(8.dp))
            Text(if (waitingForNfc) "取消 NFC 唤醒" else "NFC 贴近唤醒并连接")
        }
        Text(
            "墨水屏平时处于休眠省电状态。用手机 NFC 贴近唤醒，读到标签后移开。连接后 2 分钟无操作或离开 App 约 1 分钟会自动断开。",
            style = MaterialTheme.typography.bodySmall,
        )
        OutlinedButton(
            onClick = { viewModel.scanBluetooth(autoConnect = true) },
            enabled = canStartConnection,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text("自动扫描并连接")
        }
        OutlinedButton(
            onClick = { viewModel.scanBluetooth(autoConnect = false) },
            enabled = canStartConnection,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text("扫描蓝牙列表")
        }
        if (state.connectionBusy) {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        }
        if (state.ble.phase == BlePhase.CONNECTED || state.connectionBusy) {
            FilledTonalButton(
                onClick = { viewModel.disconnect() },
                modifier = Modifier.align(Alignment.End),
            ) {
                Text(if (state.ble.phase == BlePhase.CONNECTED) "断开连接" else "取消连接")
            }
        }
        Text(state.status, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun DeviceChoiceDialog(
    devices: List<BleDeviceCandidate>,
    onSelect: (BleDeviceCandidate) -> Unit,
    onNfc: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("发现 ${devices.size} 台墨水屏") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("请选择要连接的设备。不确定是哪台？用 NFC 轻贴产品后移开，即可自动连接已写入设备地址的墨水屏。")
                LazyColumn(Modifier.heightIn(max = 224.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    items(devices, key = { it.address }) { device ->
                        FilledTonalButton(
                            onClick = { onSelect(device) },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(Modifier.fillMaxWidth()) {
                                Text(device.name, style = MaterialTheme.typography.bodyLarge)
                                Text(device.address, style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { Button(onClick = onNfc) { Text("使用 NFC") } },
        dismissButton = { FilledTonalButton(onClick = onDismiss) { Text("取消") } },
    )
}

@Composable
private fun ImageScreen(state: UiState, viewModel: FreeInkViewModel) {
    val picker = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia(),
    ) { uri ->
        viewModel.setExternalFlowActive(false)
        uri?.let { viewModel.loadImage(it) }
    }
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = {
                viewModel.setExternalFlowActive(true)
                picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
            }) {
                Icon(Icons.Default.Image, null)
                Spacer(Modifier.width(6.dp))
                Text("选择图片")
            }
            OutlinedButton(
                onClick = viewModel::sendImage,
                enabled = state.canSendCanvas && state.previewBitmap != null && !state.preparingPhoto,
            ) {
                Icon(Icons.AutoMirrored.Filled.Send, null)
                Spacer(Modifier.width(6.dp))
                Text("发送")
            }
        }
        BitmapPreview(state.previewBitmap)
        if (state.previewBitmap != null) {
            OutlinedButton(onClick = viewModel::editImage, enabled = !state.preparingPhoto) {
                Text("在创作中编辑")
            }
        }
        PhotoOptions(state, viewModel)
        if (state.uploadSource == AppScreen.IMAGE.name) UploadStatus(state, viewModel)
        if (state.ble.phase != BlePhase.CONNECTED) {
            Text("连接墨水屏后才能发送，当前图片可以先预览。")
        }
    }
}

@Composable
private fun CalendarScreen(state: UiState, viewModel: FreeInkViewModel) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        OutlinedTextField(
            value = state.calendarDate,
            onValueChange = viewModel::updateCalendarDate,
            label = { Text("日期 YYYY-MM-DD") },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text),
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = state.calendarCity,
            onValueChange = viewModel::updateCalendarCity,
            label = { Text("城市") },
            modifier = Modifier.fillMaxWidth(),
        )
        Button(onClick = { viewModel.renderCalendar() }) {
            Text("生成月历卡")
        }
        BitmapPreview(state.cardBitmap)
        Button(
            onClick = { state.cardBitmap?.let(viewModel::sendCard) },
            enabled = state.cardBitmap != null,
        ) {
            Text("发送到墨水屏")
        }
        UploadStatus(state, viewModel)
        Text("农历/黄历优先在线获取，失败自动回退离线算法；天气在线获取并显示中文。")
    }
}

@Composable
internal fun UploadStatus(
    state: UiState,
    viewModel: FreeInkViewModel,
) {
    if (!state.uploadActive)
        return
    if (state.uploadTotal > 0) {
        LinearProgressIndicator(
            progress = {
                state.uploadSent.toFloat() / state.uploadTotal.coerceAtLeast(1)
            },
            modifier = Modifier.fillMaxWidth(),
        )
    } else {
        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
    }
    Text(
        when {
            state.uploadRefreshing -> "墨水屏刷新中，约 15–30 秒…"
            state.uploadTotal > 0 -> "${state.uploadSent}/${state.uploadTotal}"
            else -> "准备上传…"
        },
    )
    OutlinedButton(onClick = { viewModel.abort() }) {
        Text("取消传输")
    }
}

@Composable
private fun BitmapPreview(bitmap: Bitmap?) {
    if (bitmap == null) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(180.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text("暂无预览")
        }
    } else {
        Image(
            bitmap = bitmap.asImageBitmap(),
            contentDescription = "三色预览",
            contentScale = ContentScale.Fit,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 360.dp),
        )
    }
}
