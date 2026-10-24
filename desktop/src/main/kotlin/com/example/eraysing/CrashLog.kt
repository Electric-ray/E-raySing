package com.example.eraysing

import java.io.File
import java.io.PrintWriter
import java.text.SimpleDateFormat
import java.util.Date

/** 처리되지 않은 예외를 %APPDATA%\E-raySing\error.log 에 남긴다 (콘솔이 없는 설치본 진단용). */
object CrashLog {
    private val file = File(AppDirs.root, "error.log")
    @Volatile private var installed = false

    fun install() {
        if (installed) return
        installed = true
        val old = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            write("스레드 ${t.name}", e)
            old?.uncaughtException(t, e)
        }
    }

    fun write(where: String, e: Throwable) {
        runCatching {
            if (file.length() > 512 * 1024) file.delete()
            PrintWriter(java.io.OutputStreamWriter(java.io.FileOutputStream(file, true), Charsets.UTF_8)).use { w ->
                w.println("[${SimpleDateFormat("yyyy-MM-dd HH:mm:ss").format(Date())}] $where")
                e.printStackTrace(w)
                w.println()
            }
        }
    }
}
