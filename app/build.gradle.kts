import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.kotlin.plugin.serialization")
}

android {
    namespace = "dev.alge.mikage"
    compileSdk = 36
    buildToolsVersion = "36.0.0"

    defaultConfig {
        applicationId = "dev.alge.mikage"
        minSdk = 26
        targetSdk = 36
        versionCode = 19
        versionName = "4.0.3"

        // Lab is a separate, experimental project that isn't shipped with Mikage yet. With it off,
        // the Get Lab / Open in Lab buttons are hidden and nothing can download Lab's APK.
        buildConfigField("boolean", "LAB_ENABLED", "false")
    }

    // Release key: keystore.properties next to the project, in ~/.mikage-signing/, or MIKAGE_KEYSTORE_* env vars.
    // Never committed. Without it, release builds fall back to the debug key.
    val keyProps = Properties().apply {
        listOf(rootProject.file("keystore.properties"), File(System.getProperty("user.home"), ".mikage-signing/keystore.properties"))
            .firstOrNull { it.exists() }?.inputStream()?.use { load(it) }
        System.getenv("MIKAGE_KEYSTORE_FILE")?.let {
            this["storeFile"] = it
            this["storePassword"] = System.getenv("MIKAGE_KEYSTORE_PASSWORD")
            this["keyAlias"] = System.getenv("MIKAGE_KEY_ALIAS") ?: "mikage"
            this["keyPassword"] = System.getenv("MIKAGE_KEY_PASSWORD") ?: System.getenv("MIKAGE_KEYSTORE_PASSWORD")
        }
    }
    signingConfigs {
        if (keyProps["storeFile"] != null) {
            create("release") {
                storeFile = file(keyProps["storeFile"] as String)
                storePassword = keyProps["storePassword"] as String
                keyAlias = keyProps["keyAlias"] as String
                keyPassword = keyProps["keyPassword"] as String
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.findByName("release") ?: signingConfigs.getByName("debug")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
        aidl = true
        buildConfig = true
    }

    packaging {
        resources {
            excludes += setOf(
                "META-INF/versions/9/OSGI-INF/MANIFEST.MF",
                "META-INF/LICENSE*",
                "META-INF/NOTICE*",
                "META-INF/DEPENDENCIES",
                "META-INF/INDEX.LIST",
                "META-INF/*.kotlin_module",
            )
        }
    }

    testOptions {
        unitTests.isReturnDefaultValues = true
    }

    lint {
        abortOnError = false
        disable += setOf("QueryAllPackagesPermission", "RequestInstallPackagesPolicy")
    }

    // One APK per architecture (app-<abi>-release.apk) alongside the universal build, so each phone
    // gets only its own native libraries. Mikage has little native code of its own, but the few
    // libraries that ship some would otherwise stow every ABI in one APK.
    splits {
        abi {
            isEnable = true
            reset()
            include("armeabi-v7a", "arm64-v8a", "x86", "x86_64")
            isUniversalApk = true
        }
    }
}

// Any JDK 17 or newer may compile (a newer one targeting Java 17 is fine; see compileOptions).
kotlin {
    jvmToolchain {
        languageVersion.set(JavaLanguageVersion.of(17))
    }
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2025.10.00")
    implementation(composeBom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    debugImplementation("androidx.compose.ui:ui-tooling")

    implementation("androidx.core:core-ktx:1.17.0")
    // System splash on every Android version, handed over to the themed opening animation
    implementation("androidx.core:core-splashscreen:1.0.1")
    // Per-app language picker (works back to Android 8 via AppCompat)
    implementation("androidx.appcompat:appcompat:1.7.1")
    implementation("androidx.activity:activity-compose:1.11.0")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.9.4")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.9.4")
    implementation("androidx.work:work-runtime-ktx:2.10.5")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.9.0")

    // APK engine: binary manifest/resources editing (ARSCLib, stubs stripped) + Google's apksig signer
    implementation(files("libs/arsclib-1.4.0-android.jar"))
    implementation("com.android.tools.build:apksig:8.13.2")
    implementation("org.bouncycastle:bcpkix-jdk18on:1.82")

    // Optional silent installs
    implementation("dev.rikka.shizuku:api:13.1.5")
    implementation("dev.rikka.shizuku:provider:13.1.5")

    testImplementation("junit:junit:4.13.2")
}

tasks.withType<Test>().configureEach {
    // Forward the engine test inputs (see CloneEngineTest)
    listOf("MIKAGE_TEST_APKS", "MIKAGE_TEST_PKG").forEach { k -> System.getenv(k)?.let { environment(k, it) } }
    testLogging { showStandardStreams = true; events("passed", "failed", "skipped") }
    outputs.upToDateWhen { false }
}
