package com.freeink.app.ble

import java.util.UUID
import java.util.zip.CRC32

object FreeInkProtocol {
    val serviceUuid: UUID = UUID.fromString("6e400001-b5a3-f393-e0a9-e50e24dcca9e")
    val commandUuid: UUID = UUID.fromString("6e400002-b5a3-f393-e0a9-e50e24dcca9e")
    val dataUuid: UUID = UUID.fromString("6e400003-b5a3-f393-e0a9-e50e24dcca9e")

    val oldServiceUuid: UUID = UUID.fromString("6e400001-a3b5-93f3-e0a9-e50e24dcca9e")
    val oldCommandUuid: UUID = UUID.fromString("6e400002-a3b5-93f3-e0a9-e50e24dcca9e")
    val oldDataUuid: UUID = UUID.fromString("6e400003-a3b5-93f3-e0a9-e50e24dcca9e")

    const val FORMAT_BWR = 2
    const val CMD_INFO = 0x01
    const val CMD_BEGIN = 0x02
    const val CMD_COMMIT = 0x03
    const val CMD_ABORT = 0x04
    const val CMD_CLEAR = 0x05
    const val EVT_DONE = 0xE2
    const val EVT_ERROR = 0xE6

    const val STATUS_OK = 0x00

    data class Reply(
        val opcode: Int,
        val sequence: Int,
        val status: Int,
        val payload: ByteArray,
    ) {
        fun requireOk(): Reply {
            check(status == STATUS_OK) {
                val command = (opcode and 0x7F).toString(16)
                "设备拒绝命令 0x$command：${statusName(status)}"
            }
            return this
        }
    }

    data class DeviceInfo(
        val version: Int,
        val width: Int,
        val height: Int,
        val format: Int,
        val maxChunk: Int,
    )

    fun frame(opcode: Int, sequence: Int, payload: ByteArray = byteArrayOf()): ByteArray =
        byteArrayOf(opcode.toByte(), sequence.toByte()) + payload

    fun parseReply(data: ByteArray): Reply? {
        if (data.size < 3) {
            return null
        }
        return Reply(
            opcode = data[0].toInt() and 0xFF,
            sequence = data[1].toInt() and 0xFF,
            status = data[2].toInt() and 0xFF,
            payload = data.copyOfRange(3, data.size),
        )
    }

    fun crc32(data: ByteArray, offset: Int = 0, length: Int = data.size - offset): Long {
        val crc = CRC32()
        crc.update(data, offset, length)
        return crc.value
    }

    fun u16(value: Int): ByteArray = byteArrayOf(
        (value and 0xFF).toByte(),
        ((value ushr 8) and 0xFF).toByte(),
    )

    fun u32(value: Long): ByteArray = byteArrayOf(
        (value and 0xFF).toByte(),
        ((value ushr 8) and 0xFF).toByte(),
        ((value ushr 16) and 0xFF).toByte(),
        ((value ushr 24) and 0xFF).toByte(),
    )

    fun readU16(data: ByteArray, offset: Int): Int =
        (data[offset].toInt() and 0xFF) or
            ((data[offset + 1].toInt() and 0xFF) shl 8)

    fun readU32(data: ByteArray, offset: Int): Long =
        (data[offset].toLong() and 0xFF) or
            ((data[offset + 1].toLong() and 0xFF) shl 8) or
            ((data[offset + 2].toLong() and 0xFF) shl 16) or
            ((data[offset + 3].toLong() and 0xFF) shl 24)

    fun statusName(status: Int): String = when (status) {
        0x00 -> "OK"
        0x01 -> "INVALID"
        0x02 -> "BUSY"
        0x03 -> "CRC"
        0x04 -> "SIZE"
        0x05 -> "STATE"
        0x06 -> "FLASH"
        else -> "0x${status.toString(16).uppercase()}"
    }
}

internal open class BleTransportException(message: String) : IllegalStateException(message)

internal class BleReplyTimeout : BleTransportException("等待设备响应超时")
