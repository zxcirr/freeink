package com.freeink.app.nfc

import android.nfc.NdefMessage
import android.nfc.NdefRecord
import android.nfc.Tag
import android.nfc.NfcAdapter
import android.nfc.tech.Ndef
import android.nfc.tech.NdefFormatable
import android.net.Uri
import android.os.Parcelable
import android.content.Intent

object NfcTagContract {
    const val ANDROID_PACKAGE = "com.freeink.app"
    const val SCHEME = "freeink"
    const val HOST = "tag"

    data class TagLaunchInfo(
        val address: String?,
        val name: String?,
        val width: Int?,
        val height: Int?,
    )

    fun buildUri(
        address: String,
        name: String,
        width: Int? = null,
        height: Int? = null,
    ): Uri = Uri.Builder()
        .scheme(SCHEME)
        .authority(HOST)
        .appendQueryParameter("v", "1")
        .appendQueryParameter("addr", address.uppercase())
        .appendQueryParameter("name", name)
        .apply {
            if (width != null && height != null) {
                appendQueryParameter("w", width.toString())
                appendQueryParameter("h", height.toString())
            }
        }
        .build()

    fun buildNdefMessage(
        address: String,
        name: String,
        width: Int? = null,
        height: Int? = null,
    ): NdefMessage {
        val uriRecord = NdefRecord.createUri(buildUri(address, name, width, height))
        val aarRecord = NdefRecord.createApplicationRecord(ANDROID_PACKAGE)
        return NdefMessage(arrayOf(uriRecord, aarRecord))
    }

    fun parseIntent(intent: Intent?): TagLaunchInfo? {
        if (intent?.action != NfcAdapter.ACTION_NDEF_DISCOVERED) {
            return null
        }
        val uri = intent.data ?: return null
        if (uri.scheme != SCHEME || uri.host != HOST) {
            return null
        }
        return TagLaunchInfo(
            address = uri.getQueryParameter("addr")?.uppercase(),
            name = uri.getQueryParameter("name"),
            width = uri.getQueryParameter("w")?.toIntOrNull(),
            height = uri.getQueryParameter("h")?.toIntOrNull(),
        )
    }

    fun writeToTag(tag: Tag, message: NdefMessage): Result<Unit> = runCatching {
        val ndef = Ndef.get(tag)
        if (ndef != null) {
            ndef.connect()
            try {
                check(ndef.isWritable) { "NFC 标签为只读，无法写入" }
                check(message.toByteArray().size <= ndef.maxSize) {
                    "标签容量不足 (${message.toByteArray().size} > ${ndef.maxSize})"
                }
                ndef.writeNdefMessage(message)
            } finally {
                ndef.close()
            }
        } else {
            val formatable = NdefFormatable.get(tag) ?: error("不支持 NDEF 格式的标签")
            formatable.connect()
            try {
                formatable.format(message)
            } finally {
                formatable.close()
            }
        }
    }

    fun readLaunchInfo(tag: Tag): TagLaunchInfo? {
        val ndef = Ndef.get(tag) ?: return null
        return runCatching {
            ndef.connect()
            try {
                val message = ndef.ndefMessage ?: ndef.cachedNdefMessage
                    ?: return@runCatching null
                message.records.mapNotNull { record ->
                    runCatching { record.toUri() }.getOrNull()
                }.firstOrNull { uri ->
                    uri.scheme == SCHEME && uri.host == HOST
                }?.let { uri ->
                    TagLaunchInfo(
                        address = uri.getQueryParameter("addr")?.uppercase(),
                        name = uri.getQueryParameter("name"),
                        width = uri.getQueryParameter("w")?.toIntOrNull(),
                        height = uri.getQueryParameter("h")?.toIntOrNull(),
                    )
                }
            } finally {
                ndef.close()
            }
        }.getOrNull()
    }

    fun parseRawNdefIntent(intent: Intent?): TagLaunchInfo? {
        val messages = intent?.parcelableArray<Parcelable>(NfcIntentKeys.EXTRA_NDEF_MESSAGES)
            ?: return null
        for (parcelable in messages) {
            val message = parcelable as? android.nfc.NdefMessage ?: continue
            for (record in message.records) {
                val uri = runCatching { record.toUri() }.getOrNull() ?: continue
                if (uri.scheme == SCHEME && uri.host == HOST) {
                    return TagLaunchInfo(
                        address = uri.getQueryParameter("addr")?.uppercase(),
                        name = uri.getQueryParameter("name"),
                        width = uri.getQueryParameter("w")?.toIntOrNull(),
                        height = uri.getQueryParameter("h")?.toIntOrNull(),
                    )
                }
            }
        }
        return null
    }
}

private object NfcIntentKeys {
    const val EXTRA_NDEF_MESSAGES = "android.nfc.extra.NDEF_MESSAGES"
}

private inline fun <reified T : Parcelable> Intent.parcelableArray(key: String): Array<T>? {
    @Suppress("DEPRECATION")
    val value = getParcelableArrayExtra(key) ?: return null
    @Suppress("UNCHECKED_CAST")
    return value as? Array<T>
}
