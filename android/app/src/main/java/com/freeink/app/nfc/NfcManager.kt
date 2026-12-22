package com.freeink.app.nfc

import android.app.Activity
import android.nfc.NfcAdapter
import android.nfc.Tag
import android.os.Bundle

class NfcManager(context: android.content.Context) {
    private val adapter = NfcAdapter.getDefaultAdapter(context)

    val isAvailable: Boolean
        get() = adapter != null

    val isEnabled: Boolean
        get() = adapter?.isEnabled == true

    fun enableReaderMode(activity: Activity, onTag: (Tag) -> Unit) {
        val nfc = adapter ?: error("当前设备没有 NFC")
        check(nfc.isEnabled) { "请先打开系统 NFC" }
        val flags = NfcAdapter.FLAG_READER_NFC_A or
            NfcAdapter.FLAG_READER_NFC_V or
            NfcAdapter.FLAG_READER_NO_PLATFORM_SOUNDS
        nfc.enableReaderMode(
            activity,
            { tag -> onTag(tag) },
            flags,
            Bundle(),
        )
    }

    fun disableReaderMode(activity: Activity) {
        adapter?.disableReaderMode(activity)
    }
}
