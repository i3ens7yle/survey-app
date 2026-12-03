package th.go.bangphut.beltlevelsurvey

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.view.KeyEvent
import android.widget.CheckBox
import android.widget.EditText
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import th.go.bangphut.beltlevelsurvey.databinding.ActivityMainBinding
import th.go.bangphut.beltlevelsurvey.export.CsvExporter
import th.go.bangphut.beltlevelsurvey.model.CalibrationMode
import th.go.bangphut.beltlevelsurvey.model.PointCode
import th.go.bangphut.beltlevelsurvey.model.StationFormatter
import th.go.bangphut.beltlevelsurvey.model.SurveyConfig
import th.go.bangphut.beltlevelsurvey.model.SurveyPoint
import th.go.bangphut.beltlevelsurvey.sensor.BarometerRecorder
import th.go.bangphut.beltlevelsurvey.sensor.DistanceState
import th.go.bangphut.beltlevelsurvey.sensor.DistanceTracker
import th.go.bangphut.beltlevelsurvey.sensor.TiltMonitor
import java.util.Locale

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding

    private val config = SurveyConfig()
    private val points = mutableListOf<SurveyPoint>()
    private var selectedCode: PointCode = PointCode.CL
    private var isCapturing = false

    private lateinit var barometer: BarometerRecorder
    private lateinit var distanceTracker: DistanceTracker
    private lateinit var tiltMonitor: TiltMonitor

    private var toneGenerator: ToneGenerator? = null
    private val handler = Handler(Looper.getMainLooper())
    private var lastPulseProgress = -1

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { _ ->
        distanceTracker.start(hasLocationPermission())
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        toneGenerator = try {
            ToneGenerator(AudioManager.STREAM_NOTIFICATION, 85)
        } catch (_: Exception) {
            null
        }

        barometer = BarometerRecorder(this) { pressure ->
            runOnUiThread { updateSensorText(pressure) }
        }
        distanceTracker = DistanceTracker(this) { distState ->
            runOnUiThread { updateDistanceUi(distState) }
        }
        tiltMonitor = TiltMonitor(this) { tilt ->
            runOnUiThread { binding.bubbleLevel.updateTilt(tilt) }
        }

        if (!barometer.hasHardwareBarometer) {
            config.simulationMode = true
            Toast.makeText(
                this,
                "ไม่พบเซ็นเซอร์ Barometer ในเครื่อง — เปิดโหมดจำลองให้อัตโนมัติ",
                Toast.LENGTH_LONG
            ).show()
        }

        setupListeners()
        refreshHeaderAndButtons()
        requestNeededPermissions()
    }

    override fun onResume() {
        super.onResume()
        barometer.start()
        tiltMonitor.start()
        distanceTracker.stepLengthM = config.stepLengthM
        distanceTracker.start(hasLocationPermission())
    }

    override fun onPause() {
        super.onPause()
        barometer.stop()
        tiltMonitor.stop()
        distanceTracker.stop()
    }

    override fun onDestroy() {
        super.onDestroy()
        toneGenerator?.release()
        toneGenerator = null
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        if (keyCode == KeyEvent.KEYCODE_VOLUME_DOWN) {
            // ใช้ปุ่มลดเสียงแทนการจิ้มจอ ไม่ให้เครื่องขยับตอนทาบระดับเข็มขัด
            triggerRecordPoint()
            return true
        }
        if (keyCode == KeyEvent.KEYCODE_VOLUME_UP) {
            // กดปุ่มเพิ่มเสียงเพื่อสลับ Code จุดสำรวจ CL -> EL -> DITCH -> BM
            cyclePointCode()
            return true
        }
        return super.onKeyDown(keyCode, event)
    }

    private fun setupListeners() {
        binding.authorBadge.setOnClickListener { showAboutDialog() }
        binding.btnSetup.setOnClickListener { showSetupDialog() }
        binding.btnRecord.setOnClickListener { triggerRecordPoint() }
        binding.btnPoints.setOnClickListener { showPointsDialog() }
        binding.btnDrift.setOnClickListener { showDriftDialog() }
        binding.btnExport.setOnClickListener { exportCsv() }

        binding.codeGroup.setOnCheckedStateChangeListener { _, checkedIds ->
            val id = checkedIds.firstOrNull() ?: return@setOnCheckedStateChangeListener
            selectedCode = when (id) {
                R.id.chipEl -> PointCode.EL
                R.id.chipDitch -> PointCode.DITCH
                R.id.chipBm -> PointCode.BM
                else -> PointCode.CL
            }
        }
    }

    private fun cyclePointCode() {
        val order = listOf(PointCode.CL, PointCode.EL, PointCode.DITCH, PointCode.BM)
        val next = order[(order.indexOf(selectedCode) + 1) % order.size]
        selectedCode = next
        val chipId = when (next) {
            PointCode.CL -> R.id.chipCl
            PointCode.EL -> R.id.chipEl
            PointCode.DITCH -> R.id.chipDitch
            PointCode.BM -> R.id.chipBm
        }
        binding.codeGroup.check(chipId)
        vibrateMs(40L)
        Toast.makeText(this, "เปลี่ยน Code เป็น ${next.code}", Toast.LENGTH_SHORT).show()
    }

    private fun triggerRecordPoint() {
        if (isCapturing) return

        val tilt = tiltMonitor.latestTilt.totalTiltDeg
        if (tilt > config.maxTiltDeg) {
            vibratePattern(longArrayOf(0, 90, 60, 90))
            playTone(ToneGenerator.TONE_PROP_NACK, 200)
            binding.tvLastSaved.text = String.format(
                Locale.US,
                "⚠ เครื่องเอียง %.1f° (ต้องไม่เกิน %.1f°) — วางแนวระนาบก่อนบันทึก",
                tilt,
                config.maxTiltDeg
            )
            return
        }

        isCapturing = true
        lastPulseProgress = -1
        binding.btnRecord.isEnabled = false
        binding.btnRecord.text = "กำลังอ่านค่า Barometer (1.8 วิ)..."
        binding.captureProgress.progress = 0
        binding.tvLastSaved.text = "นิ่งไว้ 1.8 วินาที กำลังเฉลี่ยความกดอากาศ..."
        vibrateMs(55L)

        barometer.captureAveragedPressure(
            useSimulation = config.simulationMode,
            durationMs = 1800L,
            onProgress = { pct ->
                binding.captureProgress.progress = pct
                if (pct in 30..90 && pct / 25 != lastPulseProgress) {
                    lastPulseProgress = pct / 25
                    vibrateMs(25L)
                }
            },
            onFinished = { avgHpa ->
                isCapturing = false
                binding.btnRecord.isEnabled = true
                binding.btnRecord.text = "✓ ติ๊กบันทึกจุด  (หรือกดปุ่มลดเสียง ▼)"

                // จุดแรกตั้งเป็นความดันอ้างอิง Start BM อัตโนมัติ
                if (points.isEmpty() && barometer.baselinePressureHpa == null) {
                    barometer.setBaseline(avgHpa)
                }

                val groundElev = barometer.computeGroundElevation(avgHpa, config)
                val dist = distanceTracker.currentState
                val seq = points.size + 1
                val ptId = String.format(Locale.US, "P%03d", seq)
                val sta = StationFormatter.format(dist.distanceM)

                val pt = SurveyPoint(
                    seq = seq,
                    pointId = ptId,
                    distanceM = dist.distanceM,
                    stationStr = sta,
                    eastingX = dist.utmEasting,
                    northingY = dist.northing,
                    rawPressureHpa = avgHpa,
                    rawGroundElevM = groundElev,
                    groundElevM = groundElev,
                    code = selectedCode,
                    timestampMs = System.currentTimeMillis(),
                    tiltDeg = tilt.toDouble()
                )
                points.add(pt)

                // เสียง "ติ๊ด" + สั่นยืนยันเมื่อบันทึกสำเร็จ
                playTone(ToneGenerator.TONE_PROP_BEEP, 180)
                vibratePattern(longArrayOf(0, 80, 50, 120))

                binding.tvLastSaved.text = String.format(
                    Locale.US,
                    "✓ บันทึก %s [%s] กม. %s • ค่าระดับ %.3f ม.",
                    pt.pointId,
                    pt.code.code,
                    pt.stationStr,
                    pt.groundElevM
                )
                refreshHeaderAndButtons()
            }
        )
    }

    private fun updateDistanceUi(state: DistanceState) {
        binding.tvStation.text = "กม. ${StationFormatter.format(state.distanceM)}"
        binding.tvUtmCoord.text = if (state.gpsLocked) {
            String.format(
                Locale.US,
                "UTM Zone %dN • E: %.2f  N: %.2f",
                state.utmZone,
                state.utmEasting,
                state.northing
            )
        } else {
            "UTM: รอพิกัดดาวเทียม GPS..."
        }
        updateSensorText(barometer.latestPressureHpa)
    }

    private fun updateSensorText(pressureHpa: Float) {
        val st = distanceTracker.currentState
        val gpsTxt = st.gpsAccuracyM?.let { String.format(Locale.US, "±%.1f ม.", it) } ?: "รอสัญญาณ"
        val pTxt = String.format(Locale.US, "%.2f hPa", pressureHpa)
        val simTxt = if (config.simulationMode) " [จำลอง]" else ""
        binding.tvSensorMeta.text = "ก้าว: ${st.stepCount} • GPS: $gpsTxt • ความดัน: $pTxt$simTxt"

        val estElev = if (barometer.baselinePressureHpa != null) {
            barometer.computeGroundElevation(pressureHpa.toDouble(), config)
        } else {
            config.startBmElev
        }
        binding.tvElevLive.text = String.format(Locale.US, "ระดับดินคาดการณ์: %.3f ม.", estElev)
    }

    private fun refreshHeaderAndButtons() {
        binding.tvProjectSub.text = String.format(
            Locale.US,
            "%s • BM %.3f • Belt %.2f ม.",
            config.projectName,
            config.startBmElev,
            config.beltOffsetM
        )
        binding.bubbleLevel.maxTiltDeg = config.maxTiltDeg.toFloat()
        binding.btnPoints.text = "รายการ (${points.size})"
        binding.miniProfile.setPoints(points)
    }

    private fun showSetupDialog() {
        val view = layoutInflater.inflate(R.layout.dialog_setup, null)
        val etProj = view.findViewById<EditText>(R.id.etProjectName)
        val etBm = view.findViewById<EditText>(R.id.etStartBm)
        val etBelt = view.findViewById<EditText>(R.id.etBeltOffset)
        val etSta = view.findViewById<EditText>(R.id.etStartStation)
        val etStep = view.findViewById<EditText>(R.id.etStepLen)
        val rgMode = view.findViewById<RadioGroup>(R.id.rgCalMode)
        val rbBelt = view.findViewById<RadioButton>(R.id.rbBeltOverBm)
        val rbDirect = view.findViewById<RadioButton>(R.id.rbDirectOnBm)
        val cbSim = view.findViewById<CheckBox>(R.id.cbSimMode)
        val btnReset = view.findViewById<android.widget.Button>(R.id.btnResetSurvey)

        etProj.setText(config.projectName)
        etBm.setText(String.format(Locale.US, "%.3f", config.startBmElev))
        etBelt.setText(String.format(Locale.US, "%.2f", config.beltOffsetM))
        etSta.setText(String.format(Locale.US, "%.2f", config.startStationM))
        etStep.setText(String.format(Locale.US, "%.2f", config.stepLengthM))
        if (config.calibrationMode == CalibrationMode.BELT_OVER_BM) rbBelt.isChecked = true else rbDirect.isChecked = true
        cbSim.isChecked = config.simulationMode
        if (!barometer.hasHardwareBarometer) {
            cbSim.isEnabled = false
            cbSim.text = "โหมดจำลอง Barometer (เครื่องนี้ไม่มีเซ็นเซอร์ Barometer)"
        }

        val dlg = MaterialAlertDialogBuilder(this)
            .setTitle("ตั้งค่าเริ่มต้นสำรวจ")
            .setView(view)
            .setPositiveButton("บันทึก") { _, _ ->
                config.projectName = etProj.text.toString().trim().ifEmpty { "สายทางสำรวจ 1" }
                config.startBmElev = etBm.text.toString().toDoubleOrNull() ?: config.startBmElev
                config.beltOffsetM = (etBelt.text.toString().toDoubleOrNull() ?: config.beltOffsetM).coerceIn(0.0, 2.5)
                val newSta = (etSta.text.toString().toDoubleOrNull() ?: config.startStationM).coerceAtLeast(0.0)
                config.stepLengthM = (etStep.text.toString().toDoubleOrNull() ?: config.stepLengthM).coerceIn(0.2, 1.5)
                config.calibrationMode = if (rgMode.checkedRadioButtonId == R.id.rbDirectOnBm) {
                    CalibrationMode.DIRECT_ON_BM
                } else {
                    CalibrationMode.BELT_OVER_BM
                }
                if (barometer.hasHardwareBarometer) {
                    config.simulationMode = cbSim.isChecked
                }
                distanceTracker.stepLengthM = config.stepLengthM
                if (points.isEmpty() && newSta != config.startStationM) {
                    distanceTracker.reset(newSta)
                }
                config.startStationM = newSta
                refreshHeaderAndButtons()
            }
            .setNegativeButton("ยกเลิก", null)
            .create()

        btnReset.setOnClickListener {
            points.clear()
            barometer.resetBaseline()
            distanceTracker.reset(config.startStationM)
            binding.captureProgress.progress = 0
            binding.tvLastSaved.text = "ล้างข้อมูลแล้ว — พร้อมเริ่มสำรวจสายใหม่"
            refreshHeaderAndButtons()
            dlg.dismiss()
        }
        dlg.show()
    }

    private fun showDriftDialog() {
        if (points.size < 2) {
            Toast.makeText(this, "ต้องมีจุดสำรวจอย่างน้อย 2 จุดก่อนปรับแก้ Drift", Toast.LENGTH_SHORT).show()
            return
        }
        val last = points.last()
        val view = layoutInflater.inflate(R.layout.dialog_drift, null)
        val tvInfo = view.findViewById<TextView>(R.id.tvDriftInfo)
        val etEnd = view.findViewById<EditText>(R.id.etEndBmKnown)
        val rgBasis = view.findViewById<RadioGroup>(R.id.rgDriftBasis)

        tvInfo.text = String.format(
            Locale.US,
            "จุดปิดท้าย: %s (กม. %s)\nระดับที่วัดได้: %.3f ม.",
            last.pointId,
            last.stationStr,
            last.rawGroundElevM
        )
        etEnd.setText(String.format(Locale.US, "%.3f", last.groundElevM))

        MaterialAlertDialogBuilder(this)
            .setTitle("ปรับแก้ค่าคลาดเคลื่อนตอนจบ (Drift Correction)")
            .setView(view)
            .setPositiveButton("ปรับแก้ทั้งสาย") { _, _ ->
                val knownEnd = etEnd.text.toString().toDoubleOrNull()
                if (knownEnd == null) {
                    Toast.makeText(this, "กรุณากรอกตัวเลขค่าระดับหมุดปลายทาง", Toast.LENGTH_SHORT).show()
                    return@setPositiveButton
                }
                val closingError = last.rawGroundElevM - knownEnd
                val byTime = rgBasis.checkedRadioButtonId == R.id.rbDriftTime

                val t0 = points.first().timestampMs
                val tSpan = (last.timestampMs - t0).coerceAtLeast(1L).toDouble()
                val d0 = points.first().distanceM
                val dSpan = (last.distanceM - d0).coerceAtLeast(0.01)

                for (p in points) {
                    val ratio = if (byTime) {
                        ((p.timestampMs - t0).toDouble() / tSpan).coerceIn(0.0, 1.0)
                    } else {
                        ((p.distanceM - d0) / dSpan).coerceIn(0.0, 1.0)
                    }
                    p.groundElevM = p.rawGroundElevM - closingError * ratio
                    p.isDriftCorrected = true
                }
                refreshHeaderAndButtons()
                binding.tvLastSaved.text = String.format(
                    Locale.US,
                    "✓ ปรับแก้ Drift %.3f ม. เรียบร้อย (%d จุด)",
                    -closingError,
                    points.size
                )
            }
            .setNegativeButton("ยกเลิก", null)
            .show()
    }

    private fun showPointsDialog() {
        val view = layoutInflater.inflate(R.layout.dialog_points, null)
        val tvSum = view.findViewById<TextView>(R.id.tvPointsSummary)
        val tvList = view.findViewById<TextView>(R.id.tvPointsList)

        tvSum.text = "ทั้งหมด ${points.size} จุด • รูปแบบพร้อมส่งออก CSV"
        tvList.text = if (points.isEmpty()) {
            "ยังไม่มีจุดสำรวจ"
        } else {
            points.joinToString("\n") { p ->
                val mark = if (p.isDriftCorrected) "*" else ""
                String.format(
                    Locale.US,
                    "%-4s %-8s %7.3f%s [%-5s] (%.1f, %.1f)",
                    p.pointId,
                    p.stationStr,
                    p.groundElevM,
                    mark,
                    p.code.code,
                    p.eastingX,
                    p.northingY
                )
            }
        }

        val dlg = MaterialAlertDialogBuilder(this)
            .setTitle("รายการจุดสำรวจที่บันทึกแล้ว")
            .setView(view)
            .setPositiveButton("ปิด", null)
        if (points.isNotEmpty()) {
            dlg.setNeutralButton("ลบจุดล่าสุด") { _, _ ->
                val removed = points.removeAt(points.lastIndex)
                if (points.isEmpty()) barometer.resetBaseline()
                refreshHeaderAndButtons()
                Toast.makeText(this, "ลบจุด ${removed.pointId} แล้ว", Toast.LENGTH_SHORT).show()
            }
        }
        dlg.show()
    }

    private fun showAboutDialog() {
        val view = layoutInflater.inflate(R.layout.dialog_about, null)
        MaterialAlertDialogBuilder(this)
            .setTitle("ผู้จัดทำโปรแกรม")
            .setView(view)
            .setPositiveButton("ตกลง", null)
            .show()
    }

    private fun exportCsv() {
        if (points.isEmpty()) {
            Toast.makeText(this, "ยังไม่มีจุดสำรวจให้ส่งออก", Toast.LENGTH_SHORT).show()
            return
        }
        try {
            val res = CsvExporter.exportAndPrepareShare(this, config, points)
            Toast.makeText(this, "บันทึกไฟล์แล้ว: ${res.savedLocationText}", Toast.LENGTH_LONG).show()
            val share = CsvExporter.createShareIntent(res.shareUri, res.fileName)
            startActivity(android.content.Intent.createChooser(share, "ส่งออกไฟล์ CSV ไปยังเขียนงานทาง"))
        } catch (e: Exception) {
            AlertDialog.Builder(this)
                .setTitle("ส่งออกไม่สำเร็จ")
                .setMessage(e.message ?: "เกิดข้อผิดพลาดระหว่างเขียนไฟล์ CSV")
                .setPositiveButton("ตกลง", null)
                .show()
        }
    }

    private fun hasLocationPermission(): Boolean {
        return ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
    }

    private fun requestNeededPermissions() {
        val req = mutableListOf(Manifest.permission.ACCESS_FINE_LOCATION)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            req.add(Manifest.permission.ACTIVITY_RECOGNITION)
        }
        val missing = req.filter {
            ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED
        }
        if (missing.isNotEmpty()) {
            permissionLauncher.launch(missing.toTypedArray())
        }
    }

    private fun playTone(tone: Int, durationMs: Int) {
        try {
            toneGenerator?.startTone(tone, durationMs)
        } catch (_: Exception) {
        }
    }

    private fun vibrateMs(ms: Long) {
        val v = getVibrator() ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            v.vibrate(VibrationEffect.createOneShot(ms, VibrationEffect.DEFAULT_AMPLITUDE))
        } else {
            @Suppress("DEPRECATION")
            v.vibrate(ms)
        }
    }

    private fun vibratePattern(pattern: LongArray) {
        val v = getVibrator() ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            v.vibrate(VibrationEffect.createWaveform(pattern, -1))
        } else {
            @Suppress("DEPRECATION")
            v.vibrate(pattern, -1)
        }
    }

    private fun getVibrator(): Vibrator? {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val vm = getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
            vm?.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
        }
    }
}
