package com.flexnote.core.domain.serialization

import com.flexnote.core.domain.model.DrawingTool
import com.flexnote.core.domain.model.StrokeSample
import com.flexnote.core.domain.model.StrokeStyle
import com.flexnote.core.domain.model.VectorStrokeRecord
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

class StrokeBinaryCodecTest {

    @Test
    fun roundTripAndNegativeZeroCanonicalizationAreBitIdentical() {
        val samplesA = listOf(
            StrokeSample(xPt = -0.0f, yPt = 12.5f, pressure = 0.72f, tiltRadians = 0.1f, orientationRadians = -0.0f, elapsedMillis = 0L),
            StrokeSample(xPt = 42.25f, yPt = 98.75f, pressure = 0.85f, tiltRadians = 0.2f, orientationRadians = 0.3f, elapsedMillis = 8L),
        )
        val samplesB = listOf(
            StrokeSample(xPt = +0.0f, yPt = 12.5f, pressure = 0.72f, tiltRadians = 0.1f, orientationRadians = +0.0f, elapsedMillis = 0L),
            StrokeSample(xPt = 42.25f, yPt = 98.75f, pressure = 0.85f, tiltRadians = 0.2f, orientationRadians = 0.3f, elapsedMillis = 8L),
        )
        val style = StrokeStyle(DrawingTool.HIGHLIGHTER, 0xFFFFEB3B.toInt(), sizePt = 18f, opacity = 0.35f)
        val strokeA = VectorStrokeRecord(
            strokeId = "st-1",
            documentId = "doc-1",
            pageIndex = 3,
            style = style,
            boundingBoxPt = VectorStrokeRecord.computeBoundingBox(samplesA, 18f),
            samples = samplesA,
            createdAtEpochMs = 1_700_000_000_000L,
            zIndex = 7L,
        )
        val strokeB = strokeA.copy(samples = samplesB, boundingBoxPt = VectorStrokeRecord.computeBoundingBox(samplesB, 18f))

        val bytesA = StrokeBinaryCodec.encode(strokeA)
        val bytesB = StrokeBinaryCodec.encode(strokeB)
        assertArrayEquals(bytesA, bytesB)

        val decoded = StrokeBinaryCodec.decode(bytesA)
        assertEquals(strokeB, decoded)
    }

    @Test(expected = StrokeSerializationException::class)
    fun corruptedPayloadFailsCrcVerification() {
        val samples = listOf(StrokeSample(1f, 2f, 0.5f, 0f, 0f, 0L))
        val stroke = VectorStrokeRecord(
            strokeId = "st-corrupt",
            documentId = "doc-1",
            pageIndex = 0,
            style = StrokeStyle(DrawingTool.PEN, 0xFF000000.toInt(), 2f),
            boundingBoxPt = VectorStrokeRecord.computeBoundingBox(samples, 2f),
            samples = samples,
            createdAtEpochMs = 1L,
            zIndex = 0L,
        )
        val bytes = StrokeBinaryCodec.encode(stroke)
        bytes[bytes.size / 2] = (bytes[bytes.size / 2].toInt() xor 0xFF).toByte()
        StrokeBinaryCodec.decode(bytes)
    }

    @Test(expected = StrokeSerializationException::class)
    fun nanCoordinateIsRejectedDuringEncode() {
        val samples = listOf(StrokeSample(Float.NaN, 2f, 0.5f, 0f, 0f, 0L))
        val stroke = VectorStrokeRecord(
            strokeId = "st-nan",
            documentId = "doc-1",
            pageIndex = 0,
            style = StrokeStyle(DrawingTool.PEN, 0xFF000000.toInt(), 2f),
            boundingBoxPt = VectorStrokeRecord.computeBoundingBox(samples, 2f),
            samples = samples,
            createdAtEpochMs = 1L,
            zIndex = 0L,
        )
        StrokeBinaryCodec.encode(stroke)
    }
}
