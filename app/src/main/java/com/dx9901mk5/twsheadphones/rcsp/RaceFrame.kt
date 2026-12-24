package com.dx9901mk5.twsheadphones.rcsp

/**
 * 達發（Airoha）RACE 封包：05 | type | length(LE16) | id(LE16) | payload，length = 2 + payload 長度。
 * 格式依公開的互通性文件自行實作，未使用任何廠商程式庫。
 */
class RaceFrame(val type: Int, val id: Int, val payload: ByteArray) {

    fun u8(i: Int): Int = if (i < payload.size) payload[i].toInt() and 0xFF else -1

    fun encode(): ByteArray {
        val len = payload.size + 2
        return byteArrayOf(
            0x05, type.toByte(),
            (len and 0xFF).toByte(), (len shr 8).toByte(),
            (id and 0xFF).toByte(), (id shr 8).toByte(),
        ) + payload
    }

    override fun toString(): String =
        "%02X %04X [%s]".format(type, id, payload.joinToString(" ") { "%02X".format(it) })

    companion object {
        const val CMD = 0x5A
        const val RSP = 0x5B
        const val IND = 0x5D

        fun command(id: Int, vararg bytes: Int) =
            RaceFrame(CMD, id, ByteArray(bytes.size) { bytes[it].toByte() })
    }
}

/** 把 RFCOMM 位元組流切成完整封包；遇到雜訊會逐位元組重新對齊。 */
class RaceParser {
    private var buf = ByteArray(0)

    fun feed(data: ByteArray, count: Int): List<RaceFrame> {
        buf += data.copyOf(count)
        val out = ArrayList<RaceFrame>()
        var pos = 0
        while (buf.size - pos >= 6) {
            val b0 = buf[pos].toInt() and 0x0F
            val type = buf[pos + 1].toInt() and 0xFF
            val len = (buf[pos + 2].toInt() and 0xFF) or ((buf[pos + 3].toInt() and 0xFF) shl 8)
            if (b0 != 0x05 || type !in 0x5A..0x5D || len !in 2..MAX_LEN) {
                pos++
                continue
            }
            if (buf.size - pos < 4 + len) break
            val id = (buf[pos + 4].toInt() and 0xFF) or ((buf[pos + 5].toInt() and 0xFF) shl 8)
            out += RaceFrame(type, id, buf.copyOfRange(pos + 6, pos + 4 + len))
            pos += 4 + len
        }
        buf = buf.copyOfRange(pos, buf.size)
        return out
    }

    private companion object {
        const val MAX_LEN = 4096
    }
}
