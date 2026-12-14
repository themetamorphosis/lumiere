import kotlinx.kover.gradle.plugin.dsl.CoverageUnit

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kover)
    alias(libs.plugins.ktlint)
}

// The TMDB key comes from the environment or the repo's .env, which is not in git. Without one,
// the app asks for it under More. Anyone holding the APK can read a key built into it.
val tmdbKey: String =
    providers
        .environmentVariable("TMDB_API_KEY")
        .orElse(
            providers.fileContents(rootProject.layout.projectDirectory.file("../.env")).asText.map { env ->
                env
                    .lineSequence()
                    .firstOrNull { it.startsWith("TMDB_API_KEY=") }
                    ?.substringAfter('=')
                    .orEmpty()
            },
        ).getOrElse("")
        .filter { it.isLetterOrDigit() }

// The Lumière server to sign in to and look titles up on: make android-apk API=https://…/api/v1.
// Debug builds without one use the stack on the computer running the emulator (make up).
val apiBaseUrl: String = providers.gradleProperty("lumiere.apiBaseUrl").getOrElse("")
val debugApiBaseUrl: String = apiBaseUrl.ifEmpty { "http://10.0.2.2:8000/api/v1" }

// Where the web app is, so its password reset and share links open the app: make android-apk WEB=lumiere.example.com
val webHost: String = providers.gradleProperty("lumiere.webHost").getOrElse("lumiere.example.com")

// A signing key, given only to make android-release: a path and passwords in the
// environment, never in git. Without it the release APK stays unsigned.
val releaseKeystore = providers.environmentVariable("LUMIERE_KEYSTORE")

android {
    namespace = "app.lumiere"
    buildToolsVersion = "37.0.0"
    compileSdk {
        version = release(37) { minorApiLevel = 2 }
    }

    defaultConfig {
        applicationId = "com.lumiere.app"
        minSdk = 26
        targetSdk = 37
        // Set by make android-release from scripts/android-version.sh.
        versionCode = providers.gradleProperty("lumiere.versionCode").map(String::toInt).getOrElse(1)
        versionName = providers.gradleProperty("lumiere.versionName").getOrElse("0.1.0-dev")
        buildConfigField("String", "TMDB_API_KEY", "\"$tmdbKey\"")
        buildConfigField("String", "API_BASE_URL", "\"$apiBaseUrl\"")
        buildConfigField("String", "WEB_HOST", "\"$webHost\"")
        manifestPlaceholders["webHost"] = webHost
    }

    signingConfigs {
        if (releaseKeystore.isPresent) {
            create("release") {
                storeFile = file(releaseKeystore.get())
                storePassword = providers.environmentVariable("LUMIERE_KEYSTORE_PASSWORD").get()
                keyAlias = providers.environmentVariable("LUMIERE_KEY_ALIAS").get()
                keyPassword = providers.environmentVariable("LUMIERE_KEY_PASSWORD").get()
            }
        }
    }

    buildTypes {
        debug {
            applicationIdSuffix = ".debug"
            buildConfigField("String", "API_BASE_URL", "\"$debugApiBaseUrl\"")
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
            if (releaseKeystore.isPresent) signingConfig = signingConfigs.getByName("release")
        }
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    // The tests of :core have a Telegram on this machine, which the app's screens are tested against too.
    sourceSets.getByName("test").kotlin.directories += "../core/src/sharedTest/kotlin"

    testOptions {
        unitTests {
            isIncludeAndroidResources = true
            all { it.maxHeapSize = "3g" }
        }
    }

    lint {
        abortOnError = true
        warningsAsErrors = true
        checkDependencies = true
        // Versions are pinned on purpose and updated by hand; these only say a newer one exists.
        disable += setOf("GradleDependency", "NewerVersionAvailable", "AndroidGradlePluginVersion")
    }

    packaging {
        resources.excludes += setOf("/META-INF/{AL2.0,LGPL2.1}", "/META-INF/LICENSE*.md")
    }
}

kotlin {
    compilerOptions {
        allWarningsAsErrors.set(true)
        optIn.addAll(
            "androidx.compose.material3.ExperimentalMaterial3Api",
            "androidx.compose.material3.ExperimentalMaterial3ExpressiveApi",
        )
    }
}

composeCompiler {
    stabilityConfigurationFiles.add(layout.projectDirectory.file("compose-stability.conf"))
}

ktlint {
    version.set(libs.versions.ktlint)
    android.set(true)
}

dependencies {
    implementation(project(":core"))
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.material3)
    implementation(libs.compose.material3.navigation.suite)
    implementation(libs.activity.compose)
    implementation(libs.core.ktx)
    implementation(libs.lifecycle.runtime.compose)
    implementation(libs.navigation3.runtime)
    implementation(libs.navigation3.ui)
    implementation(libs.datastore.preferences)
    implementation(libs.coroutines.android)
    implementation(libs.backdrop)
    implementation(libs.sqlite.bundled)
    implementation(libs.work.runtime)

    testImplementation(libs.junit)
    testImplementation(libs.work.testing)
    testImplementation(libs.okhttp.mockwebserver)
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.test.core)
    testImplementation(libs.coroutines.test)
    testImplementation(platform(libs.compose.bom))
    testImplementation(libs.compose.ui.test.junit4)
    debugImplementation(libs.compose.ui.test.manifest)
}

// Unit tests run on this machine's Java, so they need SQLite built for it rather than for Android.
configurations.matching { it.name.endsWith("UnitTestRuntimeClasspath") }.configureEach {
    resolutionStrategy.dependencySubstitution {
        substitute(module("androidx.sqlite:sqlite-bundled-android"))
            .using(module("androidx.sqlite:sqlite-bundled-jvm:${libs.versions.sqlite.get()}"))
    }
}

// Every line of the app runs in a test. Only code the build generates is left out.
kover {
    reports {
        filters {
            excludes {
                classes(
                    "app.lumiere.BuildConfig",
                    "app.lumiere.R",
                    "app.lumiere.R$*",
                    "*.ComposableSingletons$*",
                )
            }
        }
        verify {
            rule {
                bound {
                    minValue.set(100)
                    coverageUnits.set(CoverageUnit.LINE)
                }
            }
        }
    }
}
