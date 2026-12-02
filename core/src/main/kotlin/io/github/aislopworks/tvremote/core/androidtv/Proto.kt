package io.github.aislopworks.tvremote.core.androidtv

import java.io.ByteArrayOutputStream
import java.io.EOFException
import java.io.IOException
import java.io.InputStream

/**
 * Just enough Protocol Buffers to talk to Android TV: varints, nested messages, strings and bytes.
 * Avoids pulling in the protobuf runtime for a handful of tiny messages.
 */
internal class ProtoWriter {
    private val out = ByteArrayOutputStream()

    fun int(field: Int, value: Long): ProtoWriter = apply {
        tag(field, 0)
        varint(value)
    }

    fun int(field: Int, value: Int): ProtoWriter = int(field, value.toLong())

    fun bytes(field: Int, value: ByteArray): ProtoWriter = apply {
        tag(field, 2)
        varint(value.size.toLong())
        out.write(value)
    }

    fun string(field: Int, value: String): ProtoWriter = bytes(field, value.toByteArray(Charsets.UTF_8))

    fun message(field: Int, build: ProtoWriter.() -> Unit): ProtoWriter = bytes(field, ProtoWriter().apply(build).toByteArray())

    fun toByteArray(): ByteArray = out.toByteArray()

    private fun tag(field: Int, wireType: Int) = varint(((field shl 3) or wireType).toLong())

    private fun varint(value: Long) {
        var v = value
        while (true) {
            if (v and 0x7F.inv().toLong() == 0L) {
                out.write(v.toInt())
                return
            }
            out.write(((v and 0x7F) or 0x80).toInt())
            v = v ushr 7
        }
    }

    companion object {
        /** Prefixes a message with its length as a varint, as both Android TV services expect. */
        fun frame(message: ByteArray): ByteArray {
            val w = ProtoWriter()
            w.varint(message.size.toLong())
            w.out.write(message)
            return w.toByteArray()
        }
    }
}

/** A decoded message: field number to the values seen (varints as Long, length-delimited as ByteArray). */
internal class ProtoMessage(private val fields: Map<Int, List<Any>>) {
    fun has(field: Int) = fields.containsKey(field)
    fun long(field: Int): Long? = fields[field]?.firstOrNull() as? Long
    fun bytes(field: Int): ByteArray? = fields[field]?.firstOrNull() as? ByteArray
    fun message(field: Int): ProtoMessage? = bytes(field)?.let(::parse)

    companion object {
        fun parse(data: ByteArray): ProtoMessage {
            val fields = mutableMapOf<Int, MutableList<Any>>()
            var i = 0
            fun readVarint(): Long {
                var result = 0L
                var shift = 0
                while (true) {
                    if (i >= data.size) throw IOException("Truncated varint")
                    val b = data[i++].toInt() and 0xFF
                    result = result or ((b and 0x7F).toLong() shl shift)
                    if (b and 0x80 == 0) return result
                    shift += 7
                    if (shift > 63) throw IOException("Varint too long")
                }
            }
            while (i < data.size) {
                val key = readVarint()
                val field = (key ushr 3).toInt()
                when ((key and 7).toInt()) {
                    0 -> fields.getOrPut(field) { mutableListOf() }.add(readVarint())
                    2 -> {
                        val len = readVarint().toInt()
                        if (len < 0 || i + len > data.size) throw IOException("Bad length")
                        fields.getOrPut(field) { mutableListOf() }.add(data.copyOfRange(i, i + len))
                        i += len
                    }
                    1 -> i += 8
                    5 -> i += 4
                    else -> throw IOException("Unsupported wire type")
                }
            }
            return ProtoMessage(fields)
        }

        /** Reads one varint-length-prefixed message from a stream. */
        fun readFramed(input: InputStream, maxBytes: Int = 64 * 1024): ProtoMessage {
            var len = 0
            var shift = 0
            while (true) {
                val b = input.read()
                if (b < 0) throw EOFException("Connection closed")
                len = len or ((b and 0x7F) shl shift)
                if (b and 0x80 == 0) break
                shift += 7
                if (shift > 28) throw IOException("Bad frame length")
            }
            if (len > maxBytes) throw IOException("Frame too large")
            val buf = ByteArray(len)
            var read = 0
            while (read < len) {
                val n = input.read(buf, read, len - read)
                if (n < 0) throw EOFException("Connection closed")
                read += n
            }
            return parse(buf)
        }
    }
}
