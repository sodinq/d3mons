plugins {
    id("org.jetbrains.kotlin.jvm")
    alias(libs.plugins.ktfmt)
    application
}

base { archivesName.set("d3mons-examples") }

kotlin { jvmToolchain(21) }

application {
    mainClass.set("io.hugouwu.d3mons.examples.ExamplesKt")
    applicationDefaultJvmArgs = listOf("-Dfile.encoding=UTF-8")
}

tasks.named<JavaExec>("run") { workingDir = projectDir }

val skikoVersion = libs.versions.skiko.get()
val hostOs = System.getProperty("os.name").lowercase()
val hostArch = System.getProperty("os.arch").lowercase()
val skikoRuntime =
    when {
        hostOs.contains("win") && hostArch.contains("aarch64") -> "skiko-awt-runtime-windows-arm64"
        hostOs.contains("win") -> "skiko-awt-runtime-windows-x64"
        hostOs.contains("mac") && hostArch.contains("aarch64") -> "skiko-awt-runtime-macos-arm64"
        hostOs.contains("mac") -> "skiko-awt-runtime-macos-x64"
        hostArch.contains("aarch64") -> "skiko-awt-runtime-linux-arm64"
        else -> "skiko-awt-runtime-linux-x64"
    }

dependencies {
    implementation(project(":shape"))
    implementation(project(":chord"))
    implementation(project(":sankey"))
    implementation(project(":delaunay"))
    implementation(project(":contour"))
    implementation(project(":axis"))
    implementation(project(":backend-svg"))
    implementation(project(":backend-skiko"))
    implementation(project(":samples"))
    runtimeOnly("org.jetbrains.skiko:$skikoRuntime:$skikoVersion")
    implementation(project(":interpolate"))
    implementation(project(":format"))
}

ktfmt { kotlinLangStyle() }
