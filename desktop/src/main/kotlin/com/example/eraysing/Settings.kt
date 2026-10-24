package com.example.eraysing

import java.io.File
import java.util.Properties

/** 앱 데이터 위치: %APPDATA%\E-raySing */
object AppDirs {
    val root: File = File(System.getenv("APPDATA") ?: System.getProperty("user.home"), "E-raySing").apply { mkdirs() }
    /** Android 의 filesDir 에 해당 (예약/플레이리스트용 임시·영구 복사본) */
    val filesDir: File = File(root, "files").apply { mkdirs() }
}

/**
 * SharedPreferences 와 같은 사용법의 설정 저장소 (UTF-8 .properties 파일).
 * Android 코드(getString/getInt/getBoolean, edit().putX().apply())를 그대로 옮겨 쓰기 위한 것.
 */
class SettingsStore(private val file: File) {
    private val props = Properties()

    init {
        runCatching { if (file.isFile) file.reader(Charsets.UTF_8).use { props.load(it) } }
    }

    @Synchronized fun getString(key: String, def: String?): String? = props.getProperty(key) ?: def
    @Synchronized fun getInt(key: String, def: Int): Int = props.getProperty(key)?.toIntOrNull() ?: def
    @Synchronized fun getBoolean(key: String, def: Boolean): Boolean = props.getProperty(key)?.toBooleanStrictOrNull() ?: def

    fun edit(): Editor = Editor()

    inner class Editor {
        private val ops = ArrayList<(Properties) -> Unit>()
        fun putString(k: String, v: String?) = apply { ops.add { if (v == null) it.remove(k) else it.setProperty(k, v) } }
        fun putInt(k: String, v: Int) = apply { ops.add { it.setProperty(k, v.toString()) } }
        fun putBoolean(k: String, v: Boolean) = apply { ops.add { it.setProperty(k, v.toString()) } }
        fun remove(k: String) = apply { ops.add { it.remove(k) } }
        fun apply() {
            synchronized(this@SettingsStore) {
                ops.forEach { it(props) }
                runCatching {
                    file.parentFile?.mkdirs()
                    file.writer(Charsets.UTF_8).use { props.store(it, "E-raySing settings") }
                }
            }
        }
    }
}

/** 앱 전역 설정 (Android 의 getSharedPreferences("settings") 대응) */
val Prefs: SettingsStore by lazy { SettingsStore(File(AppDirs.root, "settings.properties")) }
