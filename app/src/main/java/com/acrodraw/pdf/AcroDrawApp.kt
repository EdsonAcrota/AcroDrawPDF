package com.acrodraw.pdf

import android.app.Application
import android.os.Build
import com.acrodraw.pdf.ui.CrashLog
import dagger.hilt.android.HiltAndroidApp

@HiltAndroidApp
class AcroDrawApp : Application() {
    override fun onCreate() {
        super.onCreate()
        // Guarda el detalle de un cierre inesperado para mostrarlo al volver a abrir la app.
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            runCatching {
                val info = "AcroDrawPDF ${runCatching { packageManager.getPackageInfo(packageName, 0).versionName }.getOrNull()} · ${Build.MANUFACTURER} ${Build.MODEL} · Android ${Build.VERSION.RELEASE}"
                CrashLog.file(this).writeText(info + "\n\n" + error.stackTraceToString())
            }
            previous?.uncaughtException(thread, error)
        }
    }
}
