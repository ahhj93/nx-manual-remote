// The app for the iPhone. The Android app does not need this: see app/build.sh.
plugins {
    kotlin("multiplatform") version "2.4.21"
    kotlin("plugin.compose") version "2.4.21"
}

val compose = "1.12.2"

repositories {
    mavenCentral()
    google()
}

kotlin {
    listOf(iosArm64(), iosSimulatorArm64()).forEach {
        it.binaries.executable {
            baseName = "NXManualRemote"
            entryPoint = "io.github.ahhj93.nxmanualremote.main"
        }
    }
    macosArm64() // only for the tests: a Mac has the same sockets, threads and files

    compilerOptions {
        freeCompilerArgs.add("-Xexpect-actual-classes")
    }

    sourceSets {
        commonMain {
            kotlin.srcDir("../shared/src/commonMain/kotlin")
            dependencies {
                implementation("org.jetbrains.compose.runtime:runtime:$compose")
            }
        }
        appleMain {
            kotlin.srcDir("../shared/src/appleMain/kotlin")
        }
        iosMain {
            dependencies {
                implementation("org.jetbrains.compose.foundation:foundation:$compose")
                implementation("org.jetbrains.compose.ui:ui:$compose")
            }
        }
        appleTest {
            kotlin.srcDir("../shared/src/appleTest/kotlin")
        }
        commonTest {
            kotlin.srcDir("../shared/src/commonTest/kotlin")
            dependencies {
                implementation(kotlin("test"))
            }
        }
    }
}

tasks.withType<AbstractTestTask>().configureEach {
    testLogging {
        showStandardStreams = true
        events("passed", "failed")
        exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
    }
}
