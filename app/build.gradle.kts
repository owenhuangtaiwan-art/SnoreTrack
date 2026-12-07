import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

// Upload key for Google Play: create keystore.properties in the project root (never commit it):
//   storeFile=/path/to/snoretrack-upload.jks
//   storePassword=...
//   keyAlias=upload
//   keyPassword=...
// Without it, release builds are signed with the debug key (fine for testing, rejected by Play).
// Paths may be absolute or relative to the project root; on Windows use / or \\ in the path.
val keystoreFile = rootProject.file("keystore.properties")
val keystoreProps = Properties().apply {
    if (keystoreFile.isFile) keystoreFile.inputStream().use { load(it) }
}
if (keystoreFile.isFile) {
    val missing = listOf("storeFile", "storePassword", "keyAlias", "keyPassword")
        .filter { keystoreProps.getProperty(it).isNullOrBlank() }
    require(missing.isEmpty()) { "keystore.properties is missing: $missing" }
}

android {
    namespace = "tw.owenstudio.snoretrack"
    compileSdk {
        version = release(37) { minorApiLevel = 2 }
    }

    defaultConfig {
        applicationId = "tw.owenstudio.snoretrack"
        minSdk = 26
        targetSdk = 37
        versionCode = 2
        versionName = "1.0.1"
    }

    signingConfigs {
        if (keystoreFile.isFile) {
            create("upload") {
                storeFile = rootProject.file(keystoreProps.getProperty("storeFile"))
                storePassword = keystoreProps.getProperty("storePassword")
                keyAlias = keystoreProps.getProperty("keyAlias")
                keyPassword = keystoreProps.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.findByName("upload") ?: signingConfigs.getByName("debug")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    androidResources {
        generateLocaleConfig = true
        // only the five languages the app is translated into (drops library translations)
        localeFilters += listOf("en", "zh-rTW", "zh-rCN", "ja", "ko")
    }

    // In-app language switching needs every language in the base APK.
    bundle {
        language { enableSplit = false }
    }

    testOptions {
        unitTests.isIncludeAndroidResources = true
        unitTests.all {
            // store screenshots are rendered only with: ./gradlew :app:testDebugUnitTest -Pscreenshots=true
            it.systemProperty("screenshots", project.findProperty("screenshots") ?: "false")
            it.systemProperty("screenshotDir", rootProject.file("store/raw").absolutePath)
            it.maxHeapSize = "2g"
            if (project.findProperty("screenshots") != "true") it.exclude("**/StoreScreenshots*")
            // optional: pre-downloaded Robolectric runtime jars (avoids its own downloader)
            (project.findProperty("robolectricDeps") as String?)?.let { dir ->
                it.systemProperty("robolectric.offline", "true")
                it.systemProperty("robolectric.dependency.dir", dir)
            }
        }
    }

    lint {
        // count strings are phrased as "Label: %d", and day options are always 7 or more
        disable += "PluralsCandidate"
    }

    packaging {
        resources.excludes += setOf("META-INF/*.version", "META-INF/**/LICENSE*", "kotlin/**", "DebugProbesKt.bin")
    }
}

dependencies {
    val bom = platform("androidx.compose:compose-bom:2026.12.00")
    implementation(bom)
    implementation("androidx.activity:activity-compose:1.13.0")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.11.1")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.material3:material3")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.robolectric:robolectric:4.18.1")
    testImplementation("androidx.test:core:1.7.0")
}
