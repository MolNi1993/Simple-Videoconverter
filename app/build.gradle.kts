import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

// ---------------------------------------------------------------------------
// Optionale, nicht versionierte Dateien (siehe .gitignore):
//   private-flavor.properties               – Angaben der privaten Ausgabe
//   Signaturschluessel/privat-signing.properties
//   Signaturschluessel/github-signing.properties
// Fehlen sie, entsteht trotzdem eine lauffähige App (Debug-Signatur).
// ---------------------------------------------------------------------------
fun loadProps(path: String): Properties? {
    val f = rootProject.file(path)
    if (!f.exists()) return null
    return Properties().apply { f.inputStream().use { load(it) } }
}

val privateFlavor = loadProps("private-flavor.properties") ?: Properties()
val privatSigning = loadProps("Signaturschluessel/privat-signing.properties")
val githubSigning = loadProps("Signaturschluessel/github-signing.properties")

android {
    namespace = "app.vidconvert"
    compileSdk = 36

    defaultConfig {
        applicationId = "app.vidconvert"
        minSdk = 26
        targetSdk = 36
        versionCode = 2
        versionName = "2.0"
    }

    signingConfigs {
        privatSigning?.let { p ->
            create("privat") {
                storeFile = rootProject.file("Signaturschluessel/" + p.getProperty("storeFile"))
                storePassword = p.getProperty("storePassword")
                keyAlias = p.getProperty("keyAlias")
                keyPassword = p.getProperty("keyPassword")
                enableV1Signing = false
                enableV2Signing = true
                enableV3Signing = true
            }
        }
        githubSigning?.let { p ->
            create("github") {
                storeFile = rootProject.file("Signaturschluessel/" + p.getProperty("storeFile"))
                storePassword = p.getProperty("storePassword")
                keyAlias = p.getProperty("keyAlias")
                keyPassword = p.getProperty("keyPassword")
                enableV1Signing = false
                enableV2Signing = true
                enableV3Signing = true
            }
        }
    }

    flavorDimensions += "edition"
    productFlavors {
        create("privat") {
            dimension = "edition"
            applicationId = privateFlavor.getProperty("applicationId", "app.vidconvert.privat")
            resValue("string", "app_name", privateFlavor.getProperty("appName", "Videokonverter"))
            buildConfigField("String", "DEFAULT_LANGUAGE", "\"" + privateFlavor.getProperty("defaultLanguage", "de") + "\"")
            buildConfigField("boolean", "LANGUAGE_PICKER_ON_FIRST_START", "false")
            buildConfigField("String", "LEGACY_PREFS", "\"" + privateFlavor.getProperty("legacyPrefs", "") + "\"")
            signingConfig = signingConfigs.findByName("privat") ?: signingConfigs.getByName("debug")
        }
        create("github") {
            dimension = "edition"
            applicationId = "app.vidconvert"
            resValue("string", "app_name", "Vidconvert")
            buildConfigField("String", "DEFAULT_LANGUAGE", "\"en\"")
            buildConfigField("boolean", "LANGUAGE_PICKER_ON_FIRST_START", "true")
            buildConfigField("String", "LEGACY_PREFS", "\"\"")
            signingConfig = signingConfigs.findByName("github") ?: signingConfigs.getByName("debug")
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android.txt"), "proguard-rules.pro")
        }
        debug {
            isMinifyEnabled = false
        }
    }

    splits {
        abi {
            isEnable = true
            reset()
            include("arm64-v8a", "armeabi-v7a")
            isUniversalApk = false
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
        buildConfig = true
        resValues = true
    }

    packaging {
        jniLibs {
            useLegacyPackaging = true
            keepDebugSymbols += listOf("**/libavcodec.so", "**/libavformat.so", "**/libavfilter.so")
        }
        resources {
            excludes += setOf(
                "/META-INF/{AL2.0,LGPL2.1}",
                "/META-INF/DEPENDENCY",
                "/META-INF/LICENSE*",
                "/META-INF/NOTICE*"
            )
        }
    }

    testOptions {
        unitTests.isReturnDefaultValues = true
        unitTests.isIncludeAndroidResources = true
    }

    lint {
        abortOnError = false
        checkReleaseBuilds = false
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    implementation("androidx.lifecycle:lifecycle-service:2.8.7")
    implementation("androidx.documentfile:documentfile:1.0.1")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")

    val composeBom = platform("androidx.compose:compose-bom:2025.12.01")
    implementation(composeBom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.compose.ui:ui-tooling-preview")
    debugImplementation("androidx.compose.ui:ui-tooling")

    // FFmpeg 8.1 "full-gpl" für Android (gepflegter Fork von arthenica/ffmpeg-kit)
    implementation("com.antonkarpenko:ffmpeg-kit-full-gpl:2.2.1")

    testImplementation("junit:junit:4.13.2")
    // Oberflächentests ohne Gerät
    testImplementation("org.robolectric:robolectric:4.18.1")
    testImplementation(composeBom)
    testImplementation("androidx.compose.ui:ui-test-junit4")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
}
