package com.freeink.app.editor

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Color
import androidx.compose.ui.unit.IntOffset
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.lifecycle.viewModelScope
import com.freeink.app.FreeInkViewModel
import com.freeink.app.ble.BlePhase
import com.freeink.app.ble.BleState
import com.freeink.app.ble.FreeInkBleManager
import com.freeink.app.ble.FreeInkProtocol
import com.freeink.app.ble.UploadProgress
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class CanvasSendTest {
    private class TestLink(app: Application) : FreeInkBleManager(app) {
        override val state = MutableStateFlow(BleState())
        val uploads = mutableListOf<ByteArray>()

        override suspend fun upload(payload: ByteArray, onProgress: (UploadProgress) -> Unit) {
            uploads += payload
        }
    }

    @Test
    fun sendChecksTheLivePanelBeforeAndAfterCompositing() = runBlocking {
        val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as Application
        val link = TestLink(app)
        val vm = withContext(Dispatchers.Main) { FreeInkViewModel(app, link) }
        val info = FreeInkProtocol.DeviceInfo(1, 400, 300, FreeInkProtocol.FORMAT_BWR, 240)
        val target = BleState(phase = BlePhase.CONNECTED, address = "test", info = info)
        val base = Bitmap.createBitmap(400, 300, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.WHITE) }
        suspend fun connect(state: BleState) {
            link.state.value = state
            withTimeout(5000) { vm.state.first { it.ble == state } }
        }
        try {
            for (invalid in listOf(info.copy(height = 200), info.copy(maxChunk = 0), info.copy(format = 1))) {
                connect(target.copy(info = invalid))
                withContext(Dispatchers.Main) {
                    vm.sendCanvas(base)
                    assertFalse(vm.state.value.uploadActive)
                }
            }
            connect(target)
            // The main dispatcher cannot start the upload until this block returns.
            withContext(Dispatchers.Main) {
                vm.sendCanvas(base)
                assertTrue(vm.state.value.uploadActive)
                link.state.value = target.copy(info = info.copy(maxChunk = 0))
            }
            withTimeout(5000) { vm.state.first { !it.uploadActive } }
            assertTrue(link.uploads.isEmpty())

            connect(target)
            withContext(Dispatchers.Main) {
                vm.editor.use(Tool.PEN)
                vm.editor.begin(IntOffset(20, 20), base)
                vm.sendCanvas(base)
                assertFalse(vm.state.value.uploadActive)
                vm.editor.finish()
                vm.sendCanvas(base)
                assertTrue(vm.state.value.uploadActive)
                vm.editor.clear()
            }
            withTimeout(5000) { vm.state.first { !it.uploadActive } }
            val data = link.uploads.single()
            assertEquals(30000, data.size)
            val byteIndex = 20 * (400 / 8) + 20 / 8
            assertEquals(0, data[byteIndex].toInt() and (0x80 shr (20 % 8)))
            assertFalse(base.isRecycled)
            assertEquals(Color.WHITE, base.getPixel(20, 20))
        } finally {
            vm.viewModelScope.cancel()
            base.recycle()
        }
    }
}
