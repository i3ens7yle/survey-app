package th.go.bangphut.beltlevelsurvey.export

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.FileProvider
import th.go.bangphut.beltlevelsurvey.model.SurveyConfig
import th.go.bangphut.beltlevelsurvey.model.SurveyPoint
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class ExportResult(
    val fileName: String,
    val savedLocationText: String,
    val shareUri: Uri
)

object CsvExporter {

    fun buildCsvContent(points: List<SurveyPoint>): String {
        val sb = StringBuilder()
        // ใส่ UTF-8 BOM เพื่อให้ Excel เปิดภาษาไทยได้สวยงาม และโปรแกรมเขียนงานทางอ่านได้ตรง
        sb.append('\uFEFF')
        sb.append("Point_ID,Station,Distance_m,Easting (X),Northing (Y),Ground_Elev_m,Code\r\n")
        for (p in points) {
            sb.append(
                String.format(
                    Locale.US,
                    "%s,%s,%.2f,%.3f,%.3f,%.3f,%s\r\n",
                    p.pointId,
                    p.stationStr,
                    p.distanceM,
                    p.eastingX,
                    p.northingY,
                    p.groundElevM,
                    p.code.code
                )
            )
        }
        return sb.toString()
    }

    fun exportAndPrepareShare(
        context: Context,
        config: SurveyConfig,
        points: List<SurveyPoint>
    ): ExportResult {
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val safeProj = config.projectName
            .replace(Regex("[\\\\/:*?\"<>|\\s]+"), "_")
            .trim('_')
            .ifEmpty { "survey" }
        val fileName = "BeltSurvey_${safeProj}_$stamp.csv"
        val csvText = buildCsvContent(points)
        val bytes = csvText.toByteArray(Charsets.UTF_8)

        // 1) เขียนลงโฟลเดอร์ cache สำหรับ Share Intent ผ่าน FileProvider
        val shareDir = File(context.cacheDir, "exports").apply { mkdirs() }
        val shareFile = File(shareDir, fileName)
        FileOutputStream(shareFile).use { it.write(bytes) }
        val shareUri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            shareFile
        )

        // 2) บันทึกลง Downloads/BeltLevelSurvey ให้ผู้ใช้หยิบใช้ได้ทันที
        var savedLoc = "โฟลเดอร์แอป (${shareFile.name})"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, fileName)
                put(MediaStore.Downloads.MIME_TYPE, "text/csv")
                put(MediaStore.Downloads.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/BeltLevelSurvey")
            }
            val resolver = context.contentResolver
            val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
            if (uri != null) {
                resolver.openOutputStream(uri)?.use { it.write(bytes) }
                savedLoc = "Downloads/BeltLevelSurvey/$fileName"
            }
        } else {
            @Suppress("DEPRECATION")
            val dlDir = File(
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
                "BeltLevelSurvey"
            ).apply { mkdirs() }
            val outFile = File(dlDir, fileName)
            FileOutputStream(outFile).use { it.write(bytes) }
            savedLoc = outFile.absolutePath
        }

        return ExportResult(fileName, savedLoc, shareUri)
    }

    fun createShareIntent(uri: Uri, fileName: String): Intent {
        return Intent(Intent.ACTION_SEND).apply {
            type = "text/csv"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, "ข้อมูลสำรวจค่าระดับ: $fileName")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }
}
