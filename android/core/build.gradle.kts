import kotlinx.kover.gradle.plugin.dsl.CoverageUnit

plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kover)
    alias(libs.plugins.ktlint)
}

kotlin {
    jvmToolchain(21)
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
        allWarningsAsErrors.set(true)
    }
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

// The Telegram that answers in tests is also the app tests' one.
sourceSets.test {
    kotlin.srcDir("src/sharedTest/kotlin")
}

ktlint {
    version.set(libs.versions.ktlint)
}

dependencies {
    implementation(libs.sqlite.bundled)
    implementation(libs.serialization.json)
    implementation(libs.coroutines.core)
    // api: the app hands in the client's settings.
    api(libs.okhttp)
    implementation(libs.okhttp.coroutines)

    testImplementation(libs.junit)
    testImplementation(libs.coroutines.test)
    testImplementation(libs.okhttp.mockwebserver)
}

// Pure logic: every line and every branch is tested.
kover {
    reports {
        verify {
            rule {
                bound {
                    minValue.set(100)
                    coverageUnits.set(CoverageUnit.LINE)
                }
                bound {
                    minValue.set(100)
                    coverageUnits.set(CoverageUnit.BRANCH)
                }
            }
        }
    }
}
