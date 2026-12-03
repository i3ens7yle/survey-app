package th.go.bangphut.beltlevelsurvey.sensor

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.tan

data class UtmCoord(
    val easting: Double,
    val northing: Double,
    val zone: Int
)

object UtmConverter {
    private const val A = 6378137.0
    private const val F = 1.0 / 298.257223563
    private const val K0 = 0.9996

    fun toUtm(latDeg: Double, lonDeg: Double): UtmCoord {
        val zone = (floor((lonDeg + 180.0) / 6.0).toInt() + 1).coerceIn(1, 60)
        val e2 = F * (2.0 - F)
        val ep2 = e2 / (1.0 - e2)
        val lon0 = (zone - 1) * 6.0 - 180.0 + 3.0

        val phi = latDeg * PI / 180.0
        val lambda = (lonDeg - lon0) * PI / 180.0
        val sinPhi = sin(phi)
        val cosPhi = cos(phi)
        val tanPhi = tan(phi)

        val nVal = A / kotlin.math.sqrt(1.0 - e2 * sinPhi * sinPhi)
        val tVal = tanPhi * tanPhi
        val cVal = ep2 * cosPhi * cosPhi
        val aVal = cosPhi * lambda

        val mVal = A * (
            (1.0 - e2 / 4.0 - 3.0 * e2 * e2 / 64.0 - 5.0 * e2.pow(3) / 256.0) * phi -
                (3.0 * e2 / 8.0 + 3.0 * e2 * e2 / 32.0 + 45.0 * e2.pow(3) / 1024.0) * sin(2.0 * phi) +
                (15.0 * e2 * e2 / 256.0 + 45.0 * e2.pow(3) / 1024.0) * sin(4.0 * phi) -
                (35.0 * e2.pow(3) / 3072.0) * sin(6.0 * phi)
            )

        val easting = K0 * nVal * (
            aVal +
                (1.0 - tVal + cVal) * aVal.pow(3) / 6.0 +
                (5.0 - 18.0 * tVal + tVal * tVal + 72.0 * cVal - 58.0 * ep2) * aVal.pow(5) / 120.0
            ) + 500000.0

        var northing = K0 * (
            mVal + nVal * tanPhi * (
                aVal * aVal / 2.0 +
                    (5.0 - tVal + 9.0 * cVal + 4.0 * cVal * cVal) * aVal.pow(4) / 24.0 +
                    (61.0 - 58.0 * tVal + tVal * tVal + 600.0 * cVal - 330.0 * ep2) * aVal.pow(6) / 720.0
                )
            )
        if (latDeg < 0.0) northing += 1e7

        return UtmCoord(easting, northing, zone)
    }
}
