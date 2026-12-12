plugins {
    alias(libs.plugins.kotlin.multiplatform)
    alias(libs.plugins.ktfmt)
}

base { archivesName.set("d3mons-quadtree") }

kotlin {
    explicitApi()
    jvmToolchain(21)
    jvm()

    sourceSets {
        commonMain.dependencies { api(project(":geometry")) }
        commonTest.dependencies { implementation(kotlin("test")) }
    }
}

ktfmt { kotlinLangStyle() }
