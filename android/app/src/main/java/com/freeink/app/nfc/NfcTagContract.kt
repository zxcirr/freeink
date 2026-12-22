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

    private class NonRetryableNfcException(message: String) : Exception(message)

    private fun writeOnce(tag: Tag, message: NdefMessage) {
        val messageSize = message.toByteArray().size
        val ndef = Ndef.get(tag)
        if (ndef != null) {
            ndef.connect()
            try {
                if (!ndef.isWritable) {
                    throw NonRetryableNfcException("NFC 标签为只读（可能已锁定），无法写入")
                }
                if (messageSize > ndef.maxSize) {
                    throw NonRetryableNfcException(
                        "标签容量不足（需要 $messageSize 字节，标签可用 ${ndef.maxSize} 字节）",
                    )
                }
                ndef.writeNdefMessage(message)
            } finally {
                runCatching { ndef.close() }
            }
            return
        }
        val formatable = NdefFormatable.get(tag)
            ?: throw NonRetryableNfcException(
                "该 NFC 芯片不支持 NDEF 写入（类型：${tag.techList.joinToString("/") { it.substringAfterLast('.') }}）",
            )
        formatable.connect()
        try {
            formatable.format(message)
        } finally {
            runCatching { formatable.close() }
        }
    }

    private fun describeFailure(tag: Tag, error: Throwable): String {
        val base = error.message?.takeIf { it.isNotBlank() } ?: error.javaClass.simpleName
        val techs = tag.techList.joinToString("/") { it.substringAfterLast('.') }
        return "$base（${error.javaClass.simpleName}，tech=$techs）"
    }

    fun writeToTag(tag: Tag, message: NdefMessage): Result<Unit> = runCatching {
        var lastError: Throwable? = null
        for (attempt in 1..3) {
            try {
                writeOnce(tag, message)
                return@runCatching
            } catch (error: NonRetryableNfcException) {
                throw error
            } catch (error: Exception) {
                lastError = error
                if (attempt < 3) Thread.sleep(180)
            }
        }
        val error = lastError ?: IllegalStateException("未知错误")
        throw IllegalStateException(describeFailure(tag, error), error)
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

    @Suppress("DEPRECATION")
    fun parseTechIntent(intent: Intent?): TagLaunchInfo? {
        if (intent?.action != NfcAdapter.ACTION_TECH_DISCOVERED &&
            intent?.action != NfcAdapter.ACTION_TAG_DISCOVERED
        ) {
            return null
        }
        val tag: Tag = intent.getParcelableExtra(NfcAdapter.EXTRA_TAG) ?: return null
        return readLaunchInfo(tag) ?: TagLaunchInfo(null, null, null, null)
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
