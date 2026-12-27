// The shared code for the iPhone. The Android app does not need this: see app/build.sh.
plugins {
    kotlin("multiplatform") version "2.4.21"
}

repositories {
    mavenCentral()
}

kotlin {
    iosArm64()
    iosSimulatorArm64()
    macosArm64() // only for the tests: a Mac has the same sockets, threads and files

    compilerOptions {
        freeCompilerArgs.add("-Xexpect-actual-classes")
    }

    sourceSets {
        commonMain {
            kotlin.srcDir("../shared/src/commonMain/kotlin")
        }
        appleMain {
            kotlin.srcDir("../shared/src/appleMain/kotlin")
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
