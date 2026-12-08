package dev.hnesslink

import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.content.FileProvider
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Builds the survey report from the live app state and hands it to the share sheet as a .txt file. */
object Export {
    private val clock = SimpleDateFormat("HH:mm:ss.SSS", Locale.US)

    fun buildInput(context: Context): SurveyInput {
        val version = runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull()
        val s = AppState.settings.value
        val media = AppState.media.value
        return SurveyInput(
            generatedAt = SimpleDateFormat("yyyy-MM-dd HH:mm:ss Z", Locale.US).format(Date()),
            app = "HnessLink ${version ?: "?"}",
            phone = "${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT}), ${Build.DISPLAY}",
            bikeName = AppState.deviceName.value,
            phase = AppState.phase.value.label,
            vehicleInfo = AppState.vehicleInfo.value,
            facts = AppState.facts.value,
            dump = AppState.gattDump.value,
            buttonMap = AppState.buttonMap.value.serialize(),
            rawCounts = AppState.rawCounts.value,
            settings = "explore=${s.explore} registerColours=${s.registerColours} requestPhoneScreen=${s.requestPhoneScreen}",
            navRaw = AppState.nav.value.raw,
            media = media.app?.let { "$it: ${media.title ?: ""} playing=${media.playing}" },
            log = AppState.log.value.map { "${clock.format(Date(it.time))} ${if (it.isError) "!! " else ""}${it.text}" },
        )
    }

    fun share(context: Context) {
        val text = SurveyReport.build(buildInput(context))
        val dir = File(context.cacheDir, "reports").apply { mkdirs() }
        dir.listFiles()?.sortedByDescending { it.lastModified() }?.drop(4)?.forEach { it.delete() }
        val file = File(dir, "hness-survey-${SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())}.txt")
        file.writeText(text)
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)
        val send = Intent(Intent.ACTION_SEND)
            .setType("text/plain")
            .putExtra(Intent.EXTRA_STREAM, uri)
            .putExtra(Intent.EXTRA_SUBJECT, "HnessLink survey report")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        context.startActivity(Intent.createChooser(send, "Share survey report").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}
