package com.flexnote.core.domain.geometry

import com.flexnote.core.domain.model.DrawingTool
import com.flexnote.core.domain.model.StrokeSample
import com.flexnote.core.domain.model.VectorStrokeRecord

/** Splits ink whose width changes along the line into round-capped lines of one width each. */
object VariableWidthInk {

    fun interface LineSink {
        fun line(x0: Float, y0: Float, x1: Float, y1: Float, width: Float)
    }

    /** Returns false, without drawing anything, for tools that write with a constant width. */
    fun draw(stroke: VectorStrokeRecord, sink: LineSink): Boolean {
        when (stroke.style.tool) {
            DrawingTool.PREMIUM_PEN -> drawPremium(stroke.samples, stroke.style.sizePt, sink)
            DrawingTool.FOUNTAIN_PEN -> FountainNib.forEachPiece(stroke.samples, stroke.style.sizePt, sink::line)
            else -> return false
        }
        return true
    }

    private fun drawPremium(samples: List<StrokeSample>, sizePt: Float, sink: LineSink) {
        PremiumNib.segmentWidths(samples, sizePt).forEachIndexed { i, width ->
            val from = samples[i]
            val to = samples.getOrElse(i + 1) { from }
            sink.line(from.xPt, from.yPt, to.xPt, to.yPt, width)
        }
    }
}
