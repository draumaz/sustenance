import java.io.FileInputStream
import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

// Optional release signing. Provide keystore.properties (gitignored) or env vars in CI.
// When absent, `assembleRelease` produces an unsigned APK — F-Droid signs its own builds.
val keystorePropsFile = rootProject.file("keystore.properties")
val keystoreProps = Properties().apply {
    if (keystorePropsFile.exists()) load(FileInputStream(keystorePropsFile))
}
fun signingValue(prop: String, env: String): String? =
    keystoreProps.getProperty(prop) ?: System.getenv(env)

val hasSigning = signingValue("storeFile", "SUSTENANCE_STORE_FILE") != null

android {
    namespace = "xyz.draumaz.sustenance"
    compileSdk {
        version = release(37) { minorApiLevel = 2 }
    }

    defaultConfig {
        applicationId = "xyz.draumaz.sustenance"
        minSdk = 30
        targetSdk = 37
        versionCode = 19
        versionName = "1.9.9"
        vectorDrawables { useSupportLibrary = true }
    }

    androidResources {
        localeFilters += listOf("en", "ru")
    }

    signingConfigs {
        if (hasSigning) {
            create("release") {
                storeFile = file(signingValue("storeFile", "SUSTENANCE_STORE_FILE")!!)
                storePassword = signingValue("storePassword", "SUSTENANCE_STORE_PASSWORD")
                keyAlias = signingValue("keyAlias", "SUSTENANCE_KEY_ALIAS")
                keyPassword = signingValue("keyPassword", "SUSTENANCE_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            manifestPlaceholders["tabletkaPackage"] = "xyz.draumaz.tabletka"
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
            if (hasSigning) signingConfig = signingConfigs.getByName("release")
        }
        debug {
            manifestPlaceholders["tabletkaPackage"] = "xyz.draumaz.tabletka.debug"
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
        }
    }

    // Reproducible builds: strip Google's signed (and nondeterministic) dependency-metadata
    // block from the APK. Also required for F-Droid reproducible-build verification.
    dependenciesInfo {
        includeInApk = false
        includeInBundle = false
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlin {
        compilerOptions {
            jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
        }
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    testOptions {
        unitTests.isIncludeAndroidResources = true
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
}

// Lock transitive dependency versions for reproducible builds. Regenerate after dependency
// changes with: ./gradlew :app:dependencies --write-locks
dependencyLocking {
    lockAllConfigurations()
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.core.splashscreen)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.activity.compose)

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.ui)
    implementation(libs.androidx.ui.graphics)
    implementation(libs.androidx.ui.tooling.preview)
    implementation(libs.androidx.material3)
    implementation(libs.material.color.utilities)
    implementation(libs.androidx.material.icons.extended)
    implementation(libs.androidx.navigation.compose)
    // Folds and hinges, so the two-pane layout splits at the crease rather than across it.
    implementation(libs.androidx.window)
    debugImplementation(libs.androidx.ui.tooling)

    implementation(libs.androidx.health.connect)
    implementation(libs.androidx.glance.appwidget)
    implementation(libs.androidx.glance.material3)
    implementation(libs.androidx.work.runtime.ktx)
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.kotlinx.coroutines.android)

    implementation(libs.androidx.camera.camera2)
    implementation(libs.androidx.camera.lifecycle)
    implementation(libs.androidx.camera.view)
    implementation(libs.mlkit.text)
    implementation(libs.mlkit.barcode)

    // Pushes today's summary to the Wear OS companion (`:wear`) over the Data Layer.
    implementation(libs.play.services.wearable)
    implementation(libs.kotlinx.coroutines.play.services)

    // Widget layout tests: Glance renders content at a given size on the JVM, and Robolectric
    // supplies the resources (strings, colors) the widgets read.
    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.test.core)
    testImplementation(libs.androidx.glance.appwidget.testing)
}
