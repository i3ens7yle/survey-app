package th.go.bangphut.beltlevelsurvey.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.util.AttributeSet
import android.view.View
import th.go.bangphut.beltlevelsurvey.sensor.TiltState
import java.util.Locale
import kotlin.math.min

class BubbleLevelView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    private var tilt = TiltState()
    var maxTiltDeg: Float = 5.0f

    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#0F172A")
        style = Paint.Style.FILL
    }
    private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#475569")
        style = Paint.Style.STROKE
        strokeWidth = 3f
    }
    private val targetPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#38BDF8")
        style = Paint.Style.STROKE
        strokeWidth = 2f
    }
    private val bubblePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#22C55E")
        style = Paint.Style.FILL
    }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textSize = 28f
        textAlign = Paint.Align.CENTER
        isFakeBoldText = true
    }

    fun updateTilt(state: TiltState) {
        tilt = state
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        val cx = w / 2f
        val cy = (h - 28f) / 2f
        val radius = min(cx, cy) - 8f
        if (radius <= 10f) return

        canvas.drawCircle(cx, cy, radius, bgPaint)
        canvas.drawCircle(cx, cy, radius, ringPaint)
        canvas.drawCircle(cx, cy, radius * 0.35f, targetPaint)

        // เส้นเล็งกากบาท
        canvas.drawLine(cx - radius, cy, cx + radius, cy, ringPaint)
        canvas.drawLine(cx, cy - radius, cx, cy + radius, ringPaint)

        val maxRange = 18f
        val dx = (-tilt.rollDeg / maxRange).coerceIn(-0.82f, 0.82f) * radius
        val dy = (tilt.pitchDeg / maxRange).coerceIn(-0.82f, 0.82f) * radius

        val ok = tilt.totalTiltDeg <= maxTiltDeg
        val warn = tilt.totalTiltDeg <= maxTiltDeg + 3f
        bubblePaint.color = when {
            ok -> Color.parseColor("#22C55E")
            warn -> Color.parseColor("#F59E0B")
            else -> Color.parseColor("#EF4444")
        }
        canvas.drawCircle(cx + dx, cy + dy, radius * 0.24f, bubblePaint)

        textPaint.color = bubblePaint.color
        textPaint.textSize = (h * 0.14f).coerceIn(22f, 34f)
        val statusTxt = if (ok) "ราบ %.1f°".format(Locale.US, tilt.totalTiltDeg)
        else "เอียง %.1f°!".format(Locale.US, tilt.totalTiltDeg)
        canvas.drawText(statusTxt, cx, h - 6f, textPaint)
    }
}
