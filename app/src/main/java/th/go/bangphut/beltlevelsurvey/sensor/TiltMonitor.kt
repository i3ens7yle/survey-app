package th.go.bangphut.beltlevelsurvey.sensor

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import kotlin.math.PI
import kotlin.math.acos
import kotlin.math.atan2
import kotlin.math.sqrt

data class TiltState(
    val rollDeg: Float = 0f,
    val pitchDeg: Float = 0f,
    val totalTiltDeg: Float = 0f
)

class TiltMonitor(
    context: Context,
    private val onTiltChanged: (TiltState) -> Unit
) : SensorEventListener {

    private val sensorManager = context.getSystemService(Context.SENSOR_SERVICE) as SensorManager
    private val accelerometer: Sensor? = sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)

    private var gx = 0f
    private var gy = 0f
    private var gz = 9.81f
    private var initialized = false

    @Volatile
    var latestTilt: TiltState = TiltState()
        private set

    fun start() {
        accelerometer?.let {
            sensorManager.registerListener(this, it, SensorManager.SENSOR_DELAY_UI)
        }
    }

    fun stop() {
        sensorManager.unregisterListener(this)
    }

    override fun onSensorChanged(event: SensorEvent) {
        if (event.sensor.type != Sensor.TYPE_ACCELEROMETER) return
        val alpha = 0.2f
        if (!initialized) {
            gx = event.values[0]
            gy = event.values[1]
            gz = event.values[2]
            initialized = true
        } else {
            gx += alpha * (event.values[0] - gx)
            gy += alpha * (event.values[1] - gy)
            gz += alpha * (event.values[2] - gz)
        }

        val norm = sqrt(gx * gx + gy * gy + gz * gz).coerceAtLeast(0.01f)
        val nx = (gx / norm).coerceIn(-1f, 1f)
        val ny = (gy / norm).coerceIn(-1f, 1f)
        val nz = (gz / norm).coerceIn(-1f, 1f)

        val totalTilt = (acos(nz.toDouble()) * 180.0 / PI).toFloat()
        val roll = (atan2(nx.toDouble(), nz.toDouble()) * 180.0 / PI).toFloat()
        val pitch = (atan2(ny.toDouble(), nz.toDouble()) * 180.0 / PI).toFloat()

        val state = TiltState(roll, pitch, totalTilt)
        latestTilt = state
        onTiltChanged(state)
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
}
