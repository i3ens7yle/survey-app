package th.go.bangphut.beltlevelsurvey.sensor

import android.annotation.SuppressLint
import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Bundle
import kotlin.math.hypot
import kotlin.math.sqrt

data class DistanceState(
    val distanceM: Double = 0.0,
    val utmEasting: Double = 0.0,
    val northing: Double = 0.0,
    val utmZone: Int = 47,
    val gpsAccuracyM: Float? = null,
    val stepCount: Int = 0,
    val gpsLocked: Boolean = false
)

class DistanceTracker(
    context: Context,
    private val onStateChanged: (DistanceState) -> Unit
) : SensorEventListener, LocationListener {

    private val sensorManager = context.getSystemService(Context.SENSOR_SERVICE) as SensorManager
    private val stepDetector: Sensor? = sensorManager.getDefaultSensor(Sensor.TYPE_STEP_DETECTOR)
    private val accelerometer: Sensor? = sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
    private val locationManager = context.getSystemService(Context.LOCATION_SERVICE) as LocationManager

    var stepLengthM: Double = 0.70

    private var cumulativeDistanceM: Double = 0.0
    private var distanceAtLastGpsAnchor: Double = 0.0
    private var lastAnchorUtm: UtmCoord? = null
    private var currentUtm: UtmCoord = UtmCoord(0.0, 0.0, 47)
    private var gpsAccuracyM: Float? = null
    private var gpsLocked: Boolean = false
    private var stepCount: Int = 0

    // ตัวตรวจจับก้าวสำรองจาก Accelerometer กรณีเครื่องไม่มี TYPE_STEP_DETECTOR
    private var lastStepPeakMs = 0L
    private var gravityMag = 9.81f

    val currentState: DistanceState
        get() = DistanceState(
            distanceM = cumulativeDistanceM,
            utmEasting = currentUtm.easting,
            northing = currentUtm.northing,
            utmZone = currentUtm.zone,
            gpsAccuracyM = gpsAccuracyM,
            stepCount = stepCount,
            gpsLocked = gpsLocked
        )

    @SuppressLint("MissingPermission")
    fun start(hasLocationPermission: Boolean) {
        if (stepDetector != null) {
            sensorManager.registerListener(this, stepDetector, SensorManager.SENSOR_DELAY_NORMAL)
        } else if (accelerometer != null) {
            sensorManager.registerListener(this, accelerometer, SensorManager.SENSOR_DELAY_GAME)
        }

        if (hasLocationPermission) {
            try {
                locationManager.getLastKnownLocation(LocationManager.GPS_PROVIDER)?.let { onLocationChanged(it) }
                locationManager.requestLocationUpdates(
                    LocationManager.GPS_PROVIDER,
                    1000L,
                    1.0f,
                    this
                )
            } catch (_: SecurityException) {
            } catch (_: IllegalArgumentException) {
            }
        }
    }

    fun stop() {
        sensorManager.unregisterListener(this)
        try {
            locationManager.removeUpdates(this)
        } catch (_: SecurityException) {
        }
    }

    fun reset(startStationM: Double) {
        cumulativeDistanceM = startStationM
        distanceAtLastGpsAnchor = startStationM
        lastAnchorUtm = if (gpsLocked) currentUtm else null
        stepCount = 0
        emit()
    }

    fun setDistance(distanceM: Double) {
        cumulativeDistanceM = distanceM
        distanceAtLastGpsAnchor = distanceM
        if (gpsLocked) lastAnchorUtm = currentUtm
        emit()
    }

    override fun onSensorChanged(event: SensorEvent) {
        when (event.sensor.type) {
            Sensor.TYPE_STEP_DETECTOR -> {
                stepCount += 1
                cumulativeDistanceM += stepLengthM
                emit()
            }
            Sensor.TYPE_ACCELEROMETER -> {
                val x = event.values[0]
                val y = event.values[1]
                val z = event.values[2]
                val mag = sqrt(x * x + y * y + z * z)
                gravityMag = 0.9f * gravityMag + 0.1f * mag
                val lin = mag - gravityMag
                val now = System.currentTimeMillis()
                if (lin > 2.2f && now - lastStepPeakMs > 380L) {
                    lastStepPeakMs = now
                    stepCount += 1
                    cumulativeDistanceM += stepLengthM
                    emit()
                }
            }
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

    override fun onLocationChanged(location: Location) {
        val utm = UtmConverter.toUtm(location.latitude, location.longitude)
        currentUtm = utm
        gpsAccuracyM = location.accuracy
        gpsLocked = true

        val anchor = lastAnchorUtm
        if (anchor == null) {
            if (location.accuracy <= 15f) {
                lastAnchorUtm = utm
                distanceAtLastGpsAnchor = cumulativeDistanceM
            }
        } else if (location.accuracy <= 10f && anchor.zone == utm.zone) {
            val gpsDelta = hypot(utm.easting - anchor.easting, utm.northing - anchor.northing)
            val stepDelta = cumulativeDistanceM - distanceAtLastGpsAnchor
            // ผสานระยะ GPS กับระยะก้าวเมื่อเดินเกิน 12 ม. เพื่อลดความคลาดเคลื่อนสะสมระยะยาว
            // แต่คงความนิ่งจากการนับก้าวในช่วงเดินสั้นๆ
            if (gpsDelta >= 12.0) {
                val fusedDelta = if (stepDelta > 1.0) 0.60 * stepDelta + 0.40 * gpsDelta else gpsDelta
                cumulativeDistanceM = distanceAtLastGpsAnchor + fusedDelta
                distanceAtLastGpsAnchor = cumulativeDistanceM
                lastAnchorUtm = utm
            }
        }
        emit()
    }

    @Deprecated("Deprecated in Java")
    override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) = Unit

    private fun emit() {
        onStateChanged(currentState)
    }
}
