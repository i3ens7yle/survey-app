package th.go.bangphut.beltlevelsurvey.sensor

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Handler
import android.os.Looper
import th.go.bangphut.beltlevelsurvey.model.CalibrationMode
import th.go.bangphut.beltlevelsurvey.model.SurveyConfig
import kotlin.random.Random

class BarometerRecorder(
    context: Context,
    private val onLivePressure: (Float) -> Unit
) : SensorEventListener {

    private val sensorManager = context.getSystemService(Context.SENSOR_SERVICE) as SensorManager
    private val pressureSensor: Sensor? = sensorManager.getDefaultSensor(Sensor.TYPE_PRESSURE)
    private val handler = Handler(Looper.getMainLooper())

    val hasHardwareBarometer: Boolean = pressureSensor != null

    @Volatile
    var latestPressureHpa: Float = 1013.25f
        private set

    var baselinePressureHpa: Double? = null
        private set

    private var isCapturing = false
    private val captureSamples = mutableListOf<Double>()
    private var simBasePressure = 1010.50

    fun start() {
        pressureSensor?.let {
            sensorManager.registerListener(this, it, SensorManager.SENSOR_DELAY_GAME)
        }
    }

    fun stop() {
        sensorManager.unregisterListener(this)
    }

    fun resetBaseline() {
        baselinePressureHpa = null
    }

    fun setBaseline(pressureHpa: Double) {
        baselinePressureHpa = pressureHpa
    }

    override fun onSensorChanged(event: SensorEvent) {
        if (event.sensor.type != Sensor.TYPE_PRESSURE) return
        val p = event.values[0]
        latestPressureHpa = p
        if (isCapturing) {
            captureSamples.add(p.toDouble())
        }
        onLivePressure(p)
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

    /**
     * หน่วงเวลา [durationMs] มิลลิวินาที (ค่าเริ่มต้น 1.8 วินาที) เพื่อเก็บตัวอย่างความกดอากาศ
     * แล้วคำนวณ Trimmed Mean (ตัดค่าสูงสุด/ต่ำสุด 20% กันลมกระโชก)
     */
    fun captureAveragedPressure(
        useSimulation: Boolean,
        durationMs: Long = 1800L,
        onProgress: (Int) -> Unit,
        onFinished: (avgPressureHpa: Double) -> Unit
    ) {
        if (isCapturing) return
        isCapturing = true
        captureSamples.clear()

        val startTime = System.currentTimeMillis()
        val tickInterval = 150L

        val runnable = object : Runnable {
            override fun run() {
                val elapsed = System.currentTimeMillis() - startTime
                val pct = ((elapsed * 100) / durationMs).toInt().coerceIn(0, 100)
                onProgress(pct)

                if (useSimulation || !hasHardwareBarometer) {
                    // จำลองความกดอากาศที่ค่อยๆ เปลี่ยนเล็กน้อยตามระยะเดิน
                    val simVal = simBasePressure + Random.nextDouble(-0.015, 0.015)
                    captureSamples.add(simVal)
                    latestPressureHpa = simVal.toFloat()
                    onLivePressure(latestPressureHpa)
                }

                if (elapsed < durationMs) {
                    handler.postDelayed(this, tickInterval)
                } else {
                    isCapturing = false
                    if (useSimulation || !hasHardwareBarometer) {
                        // ขยับความดันจำลองเล็กน้อยสำหรับจุดถัดไปให้เห็นความลาดชันบนกราฟ
                        simBasePressure += Random.nextDouble(-0.08, 0.08)
                    }
                    val avg = computeTrimmedMean(captureSamples, latestPressureHpa.toDouble())
                    onProgress(100)
                    onFinished(avg)
                }
            }
        }
        handler.post(runnable)
    }

    private fun computeTrimmedMean(samples: List<Double>, fallback: Double): Double {
        if (samples.isEmpty()) return fallback
        if (samples.size < 5) return samples.average()
        val sorted = samples.sorted()
        val trim = (sorted.size * 0.20).toInt().coerceAtLeast(1)
        val middle = sorted.subList(trim, (sorted.size - trim).coerceAtLeast(trim + 1))
        return if (middle.isNotEmpty()) middle.average() else sorted.average()
    }

    /**
     * แปลงค่าความกดอากาศเฉลี่ยเป็นค่าระดับผิวดินจริง (Ground Elevation)
     * โดยหักลบความสูงระดับเข็มขัด (Belt Offset) อัตโนมัติตามโหมดที่ตั้งค่า
     */
    fun computeGroundElevation(avgPressureHpa: Double, config: SurveyConfig): Double {
        val refP = baselinePressureHpa ?: avgPressureHpa.also { baselinePressureHpa = it }

        // ใช้สูตรบรรยากาศมาตรฐานสากลผ่าน Android SensorManager
        val altNow = SensorManager.getAltitude(
            SensorManager.PRESSURE_STANDARD_ATMOSPHERE,
            avgPressureHpa.toFloat()
        ).toDouble()
        val altRef = SensorManager.getAltitude(
            SensorManager.PRESSURE_STANDARD_ATMOSPHERE,
            refP.toFloat()
        ).toDouble()
        val deltaH = altNow - altRef

        val zPhoneAtRef = when (config.calibrationMode) {
            CalibrationMode.BELT_OVER_BM -> config.startBmElev + config.beltOffsetM
            CalibrationMode.DIRECT_ON_BM -> config.startBmElev
        }
        val zPhoneNow = zPhoneAtRef + deltaH
        return zPhoneNow - config.beltOffsetM
    }
}
