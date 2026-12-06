import org.jetbrains.compose.desktop.application.dsl.TargetFormat

plugins {
    kotlin("jvm") version "2.0.21"
    id("org.jetbrains.kotlin.plugin.compose") version "2.0.21"
    id("org.jetbrains.compose") version "1.7.3"
}

kotlin { jvmToolchain(21) }

dependencies {
    implementation(compose.desktop.currentOs)
    implementation(compose.material3)
    implementation(compose.materialIconsExtended)
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.8.1")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-swing:1.8.1")
    implementation("org.xerial:sqlite-jdbc:3.46.1.3")
}

// Android 앱의 순수 JVM 소스를 복사해 두지 않고 빌드 때마다 동기화해서 쓴다 (Android 앱은 수정하지 않음).
// JNI 함수명이 com.example.nukedsc55.* 로 고정이라 패키지명을 유지한다.
val sharedOut = layout.buildDirectory.dir("shared-src")
val syncShared by tasks.registering(Sync::class) {
    from("../app/src/main/java/com/example/nukedsc55") {
        include("IEngine.kt", "MidiFilePlayer.kt", "SmfParser.kt", "Transposer.kt")
        into("com/example/nukedsc55")
    }
    from("../app/src/main/java/com/example/eraysing/data") {
        include("FileNameParser.kt", "Hangul.kt", "LyricsIndex.kt", "LyricsLoader.kt", "OkmFile.kt")
        into("com/example/eraysing/data")
    }
    from("../app/src/main/java/com/example/eraysing/ui") {
        include("SyncedLyricsView.kt")
        into("com/example/eraysing/ui")
    }
    into(sharedOut)
}
sourceSets.main { kotlin.srcDir(sharedOut) }
tasks.named("compileKotlin") { dependsOn(syncShared) }

compose.desktop {
    application {
        mainClass = "com.example.eraysing.desktop.MainKt"
        jvmArgs += listOf("-Dfile.encoding=UTF-8", "-Xmx1g")
        nativeDistributions {
            targetFormats(TargetFormat.Msi, TargetFormat.Exe)
            packageName = "E-raySing"
            // jlink 최소 런타임에 빠지기 쉬운 모듈 (SQLite JDBC 는 java.sql 필요)
            modules("java.sql", "java.naming", "jdk.unsupported", "java.management")
            packageVersion = "1.1.0"
            appResourcesRootDir.set(project.layout.projectDirectory.dir("resources"))
            windows { menuGroup = "E-raySing"; shortcut = true }
        }
    }
}

// 화면 없이 앱 클래스들을 점검: gradlew checkApp -Pengine=emu88|smu2000
tasks.register<JavaExec>("checkApp") {
    group = "verification"
    classpath = sourceSets.main.get().runtimeClasspath
    mainClass.set("com.example.eraysing.desktop.HeadlessCheckKt")
    args(project.findProperty("engine")?.toString() ?: "emu88")
    jvmArgs("-Dfile.encoding=UTF-8", "-Dstdout.encoding=UTF-8", "-Djava.awt.headless=true")
}

// OKM/OKW 지원 점검: gradlew checkOkm -Pengine=smu2000|emu88 -Pdir=<.okm 폴더>
tasks.register<JavaExec>("checkOkm") {
    group = "verification"
    classpath = sourceSets.main.get().runtimeClasspath
    mainClass.set("com.example.eraysing.desktop.OkmCheckKt")
    args(project.findProperty("engine")?.toString() ?: "smu2000", project.findProperty("dir")?.toString() ?: "")
    jvmArgs("-Dfile.encoding=UTF-8", "-Dstdout.encoding=UTF-8", "-Djava.awt.headless=true")
}