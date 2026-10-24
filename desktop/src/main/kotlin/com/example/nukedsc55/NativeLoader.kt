package com.example.nukedsc55

import java.io.File

/**
 * JNI DLL 로더. 후보 위치를 순서대로 찾는다:
 *  1) 환경변수/시스템 속성 eray.native.dir
 *  2) 설치본의 리소스 폴더 (compose.application.resources.dir)
 *  3) 개발 중: 작업 폴더의 native-out, 그 상위의 native-out, desktop/native-out
 *  4) java.library.path (System.loadLibrary)
 */
object NativeLoader {
    private val loaded = HashSet<String>()

    @Synchronized
    fun load(name: String) {
        if (name in loaded) return
        val file = "$name.dll"
        val dirs = buildList {
            System.getProperty("eray.native.dir")?.let { add(File(it)) }
            System.getenv("ERAY_NATIVE_DIR")?.let { add(File(it)) }
            System.getProperty("compose.application.resources.dir")?.let { add(File(it)) }
            val cwd = File(System.getProperty("user.dir"))
            add(File(cwd, "native-out")); add(File(cwd.parentFile, "native-out")); add(File(cwd, "desktop/native-out"))
        }
        for (d in dirs) {
            val f = File(d, file)
            if (f.isFile) {
                System.load(f.absolutePath)
                loaded.add(name)
                return
            }
        }
        System.loadLibrary(name) // 마지막 시도 (실패하면 UnsatisfiedLinkError)
        loaded.add(name)
    }
}
