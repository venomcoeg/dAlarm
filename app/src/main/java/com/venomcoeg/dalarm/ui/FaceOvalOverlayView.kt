package com.venomcoeg.dalarm.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RectF
import android.util.AttributeSet
import android.view.View

/**
 * Dims the camera preview everywhere except a centered portrait oval that guides
 * the user's face into position. Uses a software layer + CLEAR so the hole is
 * truly transparent and reveals the live PreviewView underneath.
 */
class FaceOvalOverlayView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    private val density = resources.displayMetrics.density
    private val ovalRect = RectF()

    private val dimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#A6000000")
        style = Paint.Style.FILL
    }

    private val clearPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.TRANSPARENT
        style = Paint.Style.FILL
        xfermode = PorterDuffXfermode(PorterDuff.Mode.CLEAR)
    }

    private val outlinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#38BDF8")
        style = Paint.Style.STROKE
        strokeWidth = 3f * density
        strokeCap = Paint.Cap.ROUND
        pathEffect = DashPathEffect(floatArrayOf(10f * density, 7f * density), 0f)
    }

    private val subtleRingPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#40FFFFFF")
        style = Paint.Style.STROKE
        strokeWidth = 6f * density
    }

    init {
        setLayerType(LAYER_TYPE_SOFTWARE, null)
        setWillNotDraw(false)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        updateOvalRect(w.toFloat(), h.toFloat())
    }

    private fun updateOvalRect(width: Float, height: Float) {
        val ovalWidth = width * OVAL_WIDTH_RATIO
        val ovalHeight = height * OVAL_HEIGHT_RATIO
        val left = (width - ovalWidth) / 2f
        val top = (height - ovalHeight) / 2f
        ovalRect.set(left, top, left + ovalWidth, top + ovalHeight)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (ovalRect.isEmpty) return

        // Draw the dim layer off-screen, punch the oval hole with CLEAR, then
        // composite it back so the preview shows cleanly through the opening.
        val checkpoint = canvas.saveLayer(
            0f,
            0f,
            width.toFloat(),
            height.toFloat(),
            null
        )
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), dimPaint)
        canvas.drawOval(ovalRect, clearPaint)
        canvas.restoreToCount(checkpoint)

        canvas.drawOval(ovalRect, subtleRingPaint)
        canvas.drawOval(ovalRect, outlinePaint)
    }

    companion object {
        private const val OVAL_WIDTH_RATIO = 0.62f
        private const val OVAL_HEIGHT_RATIO = 0.44f
    }
}
