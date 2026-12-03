package th.go.bangphut.beltlevelsurvey.model

import java.util.Locale
import kotlin.math.floor

enum class PointCode(val code: String, val labelTh: String) {
    CL("CL", "กึ่งกลางทาง (CL)"),
    EL("EL", "ขอบทาง (EL)"),
    DITCH("DITCH", "ร่องระบายน้ำ (DITCH)"),
    BM("BM", "หมุดหลักฐาน (BM)")
}

enum class CalibrationMode {
    /** ทาบมือถือระดับเข็มขัดเหนือหมุด Start BM (หักลบ Belt Offset คืนอัตโนมัติ) */
    BELT_OVER_BM,
    /** วางมือถือบนหมุด Start BM โดยตรง แล้วเดินทาบระดับเข็มขัด */
    DIRECT_ON_BM
}

data class SurveyConfig(
    var projectName: String = "สายทางสำรวจ 1",
    var startBmElev: Double = 100.000,
    var beltOffsetM: Double = 0.95,
    var startStationM: Double = 0.0,
    var stepLengthM: Double = 0.70,
    var maxTiltDeg: Double = 5.0,
    var calibrationMode: CalibrationMode = CalibrationMode.BELT_OVER_BM,
    var simulationMode: Boolean = false
)

data class SurveyPoint(
    val seq: Int,
    val pointId: String,
    val distanceM: Double,
    val stationStr: String,
    val eastingX: Double,
    val northingY: Double,
    val rawPressureHpa: Double,
    val rawGroundElevM: Double,
    var groundElevM: Double,
    val code: PointCode,
    val timestampMs: Long,
    val tiltDeg: Double,
    var isDriftCorrected: Boolean = false
)

object StationFormatter {
    fun format(distanceM: Double): String {
        val s = if (distanceM < 0.0) 0.0 else distanceM
        var km = floor((s + 1e-7) / 1000.0).toInt()
        var rem = s - km * 1000.0
        if (rem >= 999.995) {
            km += 1
            rem = 0.0
        }
        return String.format(Locale.US, "%d+%06.2f", km, rem)
    }
}
