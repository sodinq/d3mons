plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.ktfmt)
}

base { archivesName.set("d3mons-force") }

kotlin {
    explicitApi()
    jvmToolchain(21)
    jvm()

    sourceSets {
        commonMain.dependencies {
            api(project(":random"))
            implementation(project(":quadtree"))
        }
        commonTest.dependencies { implementation(kotlin("test")) }
    }
}

ktfmt { kotlinLangStyle() }
