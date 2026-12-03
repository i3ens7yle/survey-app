package th.go.bangphut.beltlevelsurvey.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.util.AttributeSet
import android.view.View
import th.go.bangphut.beltlevelsurvey.model.PointCode
import th.go.bangphut.beltlevelsurvey.model.SurveyPoint
import java.util.Locale
import kotlin.math.max

class MiniProfileView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    private var points: List<SurveyPoint> = emptyList()

    private val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#334155")
        strokeWidth = 1.5f
        pathEffect = DashPathEffect(floatArrayOf(8f, 8f), 0f)
    }
    private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#38BDF8")
        style = Paint.Style.STROKE
        strokeWidth = 5f
    }
    private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#E2E8F0")
        textSize = 26f
        textAlign = Paint.Align.CENTER
    }
    private val slopePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#FBBF24")
        textSize = 24f
        textAlign = Paint.Align.CENTER
        isFakeBoldText = true
    }
    private val emptyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#64748B")
        textSize = 32f
        textAlign = Paint.Align.CENTER
    }

    fun setPoints(allPoints: List<SurveyPoint>) {
        points = if (allPoints.size <= 5) allPoints else allPoints.takeLast(5)
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (points.isEmpty()) {
            canvas.drawText("ยังไม่มีข้อมูล — กด ติ๊กบันทึก หรือปุ่มลดเสียง เพื่อเริ่มเก็บจุด", w / 2f, h / 2f + 10f, emptyPaint)
            return
        }

        val padL = 54f
        val padR = 54f
        val padT = 46f
        val padB = 56f
        val plotW = (w - padL - padR).coerceAtLeast(40f)
        val plotH = (h - padT - padB).coerceAtLeast(40f)

        // เส้นกริดแนวนอน
        for (i in 0..2) {
            val gy = padT + plotH * i / 2f
            canvas.drawLine(padL, gy, w - padR, gy, gridPaint)
        }

        val minE = points.minOf { it.groundElevM }
        val maxE = points.maxOf { it.groundElevM }
        val spanE = max(0.30, (maxE - minE) * 1.35)
        val midE = (minE + maxE) / 2.0
        val lowE = midE - spanE / 2.0
        val highE = midE + spanE / 2.0

        val minD = points.first().distanceM
        val maxD = points.last().distanceM
        val spanD = max(1.0, maxD - minD)

        val coords = points.mapIndexed { idx, p ->
            val x = if (points.size == 1) {
                w / 2f
            } else if (maxD > minD + 0.05) {
                padL + ((p.distanceM - minD) / spanD).toFloat() * plotW
            } else {
                padL + (idx.toFloat() / (points.size - 1)) * plotW
            }
            val yRatio = ((p.groundElevM - lowE) / (highE - lowE)).toFloat().coerceIn(0f, 1f)
            val y = padT + plotH * (1f - yRatio)
            Pair(x, y)
        }

        if (coords.size >= 2) {
            val path = Path()
            coords.forEachIndexed { idx, (x, y) ->
                if (idx == 0) path.moveTo(x, y) else path.lineTo(x, y)
            }
            canvas.drawPath(path, linePaint)

            // แสดง % ความลาดชันระหว่างจุด
            for (i in 1 until points.size) {
                val p1 = points[i - 1]
                val p2 = points[i]
                val dd = p2.distanceM - p1.distanceM
                if (dd >= 0.5) {
                    val slopePct = ((p2.groundElevM - p1.groundElevM) / dd) * 100.0
                    val mx = (coords[i - 1].first + coords[i].first) / 2f
                    val my = (coords[i - 1].second + coords[i].second) / 2f - 14f
                    canvas.drawText(String.format(Locale.US, "%+.1f%%", slopePct), mx, my, slopePaint)
                }
            }
        }

        points.forEachIndexed { idx, p ->
            val (x, y) = coords[idx]
            dotPaint.color = when (p.code) {
                PointCode.BM -> Color.parseColor("#F97316")
                PointCode.CL -> Color.parseColor("#22C55E")
                PointCode.EL -> Color.parseColor("#38BDF8")
                PointCode.DITCH -> Color.parseColor("#A855F7")
            }
            canvas.drawCircle(x, y, 10f, dotPaint)

            labelPaint.color = Color.WHITE
            canvas.drawText(String.format(Locale.US, "%.2f", p.groundElevM), x, y - 16f, labelPaint)
            labelPaint.color = Color.parseColor("#94A3B8")
            canvas.drawText("${p.pointId} (${p.code.code})", x, h - 14f, labelPaint)
        }
    }
}
