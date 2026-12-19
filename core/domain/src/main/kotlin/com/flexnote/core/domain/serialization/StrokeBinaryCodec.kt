package com.flexnote.core.domain.serialization

import com.flexnote.core.domain.model.DrawingTool
import com.flexnote.core.domain.model.PdfRect
import com.flexnote.core.domain.model.StrokeSample
import com.flexnote.core.domain.model.StrokeStyle
import com.flexnote.core.domain.model.VectorStrokeRecord
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.ByteArrayInputStream
import java.nio.charset.StandardCharsets
import java.util.zip.CRC32

class StrokeSerializationException(message: String, cause: Throwable? = null) : RuntimeException(message, cause)

/**
 * Deterministic big-endian binary serializer (`FXSK` v1) for [VectorStrokeRecord].
 *
 * Binary layout:
 * - Magic: 4 bytes (`0x4658534B` = `"FXSK"`)
 * - Version: 1 byte (`1`)
 * - `strokeId` (uint16 len + UTF-8), `documentId` (uint16 len + UTF-8)
 * - `pageIndex` (int32), `zIndex` (int64), `createdAtEpochMs` (int64)
 * - `tool` ordinal (uint8), `colorArgb` (int32), `sizePt` (float32), `opacity` (float32)
 * - `boundingBoxPt`: 4x float32 (`leftPt`, `topPt`, `rightPt`, `bottomPt`)
 * - `sampleCount` (int32) followed by packed samples:
 *   (`xPt`, `yPt`, `pressure`, `tiltRadians`, `orientationRadians` as float32; `elapsedMillis` as int64)
 * - Footer: `CRC32` checksum (int32) over all preceding bytes.
 *
 * Canonicalizes `-0.0f` to `+0.0f` so logically identical strokes always produce bit-identical blobs.
 */
object StrokeBinaryCodec {

    const val MAGIC: Int = 0x4658534B // "FXSK"
    const val FORMAT_VERSION: Int = 1

    fun encode(stroke: VectorStrokeRecord): ByteArray {
        val bodyStream = ByteArrayOutputStream(128 + stroke.samples.size * 28)
        DataOutputStream(bodyStream).use { out ->
            out.writeInt(MAGIC)
            out.writeByte(FORMAT_VERSION)
            writeString(out, stroke.strokeId)
            writeString(out, stroke.documentId)
            out.writeInt(stroke.pageIndex)
            out.writeLong(stroke.zIndex)
            out.writeLong(stroke.createdAtEpochMs)
            out.writeByte(stroke.style.tool.ordinal)
            out.writeInt(stroke.style.colorArgb)
            writeCanonicalFloat(out, stroke.style.sizePt)
            writeCanonicalFloat(out, stroke.style.opacity)
            writeCanonicalFloat(out, stroke.boundingBoxPt.leftPt)
            writeCanonicalFloat(out, stroke.boundingBoxPt.topPt)
            writeCanonicalFloat(out, stroke.boundingBoxPt.rightPt)
            writeCanonicalFloat(out, stroke.boundingBoxPt.bottomPt)
            out.writeInt(stroke.samples.size)
            for (sample in stroke.samples) {
                writeCanonicalFloat(out, sample.xPt)
                writeCanonicalFloat(out, sample.yPt)
                writeCanonicalFloat(out, sample.pressure)
                writeCanonicalFloat(out, sample.tiltRadians)
                writeCanonicalFloat(out, sample.orientationRadians)
                out.writeLong(sample.elapsedMillis)
            }
            out.flush()
        }

        val payload = bodyStream.toByteArray()
        val crc = CRC32().apply { update(payload) }.value.toInt()
        val finalStream = ByteArrayOutputStream(payload.size + 4)
        finalStream.write(payload)
        finalStream.write((crc ushr 24) and 0xFF)
        finalStream.write((crc ushr 16) and 0xFF)
        finalStream.write((crc ushr 8) and 0xFF)
        finalStream.write(crc and 0xFF)
        return finalStream.toByteArray()
    }

    fun decode(bytes: ByteArray): VectorStrokeRecord {
        if (bytes.size < 9) {
            throw StrokeSerializationException("FXSK payload too short (${bytes.size} bytes)")
        }
        val payloadLength = bytes.size - 4
        val expectedCrc = ((bytes[payloadLength].toInt() and 0xFF) shl 24) or
            ((bytes[payloadLength + 1].toInt() and 0xFF) shl 16) or
            ((bytes[payloadLength + 2].toInt() and 0xFF) shl 8) or
            (bytes[payloadLength + 3].toInt() and 0xFF)

        val actualCrc = CRC32().apply { update(bytes, 0, payloadLength) }.value.toInt()
        if (actualCrc != expectedCrc) {
            throw StrokeSerializationException("FXSK checksum mismatch (expected=$expectedCrc, actual=$actualCrc)")
        }

        return try {
            DataInputStream(ByteArrayInputStream(bytes, 0, payloadLength)).use { input ->
                val magic = input.readInt()
                if (magic != MAGIC) {
                    throw StrokeSerializationException("Invalid FXSK magic header: 0x${magic.toString(16)}")
                }
                val version = input.readUnsignedByte()
                if (version != FORMAT_VERSION) {
                    throw StrokeSerializationException("Unsupported FXSK format version: $version")
                }

                val strokeId = readString(input)
                val documentId = readString(input)
                val pageIndex = input.readInt()
                val zIndex = input.readLong()
                val createdAtEpochMs = input.readLong()
                val toolOrdinal = input.readUnsignedByte()
                val tool = DrawingTool.entries.getOrNull(toolOrdinal)
                    ?: throw StrokeSerializationException("Unknown DrawingTool ordinal: $toolOrdinal")
                val colorArgb = input.readInt()
                val sizePt = input.readFloat()
                val opacity = input.readFloat()
                val bbox = PdfRect(
                    leftPt = input.readFloat(),
                    topPt = input.readFloat(),
                    rightPt = input.readFloat(),
                    bottomPt = input.readFloat(),
                )
                val sampleCount = input.readInt()
                if (sampleCount <= 0 || sampleCount > MAX_SAMPLES_PER_STROKE) {
                    throw StrokeSerializationException("Invalid sample count: $sampleCount")
                }
                val samples = ArrayList<StrokeSample>(sampleCount)
                repeat(sampleCount) {
                    samples.add(
                        StrokeSample(
                            xPt = input.readFloat(),
                            yPt = input.readFloat(),
                            pressure = input.readFloat(),
                            tiltRadians = input.readFloat(),
                            orientationRadians = input.readFloat(),
                            elapsedMillis = input.readLong(),
                        ),
                    )
                }

                VectorStrokeRecord(
                    strokeId = strokeId,
                    documentId = documentId,
                    pageIndex = pageIndex,
                    style = StrokeStyle(
                        tool = tool,
                        colorArgb = colorArgb,
                        sizePt = sizePt,
                        opacity = opacity,
                    ),
                    boundingBoxPt = bbox,
                    samples = samples,
                    createdAtEpochMs = createdAtEpochMs,
                    zIndex = zIndex,
                )
            }
        } catch (e: StrokeSerializationException) {
            throw e
        } catch (e: Exception) {
            throw StrokeSerializationException("Failed to decode FXSK payload", e)
        }
    }

    private fun writeCanonicalFloat(out: DataOutputStream, value: Float) {
        if (value.isNaN() || value.isInfinite()) {
            throw StrokeSerializationException("Cannot serialize non-finite float value: $value")
        }
        val canonical = if (value == 0f) 0f else value
        out.writeFloat(canonical)
    }

    private fun writeString(out: DataOutputStream, value: String) {
        val utf8 = value.toByteArray(StandardCharsets.UTF_8)
        if (utf8.size > 65535) {
            throw StrokeSerializationException("String exceeds UTF-8 length limit: ${utf8.size}")
        }
        out.writeShort(utf8.size)
        out.write(utf8)
    }

    private fun readString(input: DataInputStream): String {
        val length = input.readUnsignedShort()
        val buf = ByteArray(length)
        input.readFully(buf)
        return String(buf, StandardCharsets.UTF_8)
    }

    private const val MAX_SAMPLES_PER_STROKE = 200_000
}
