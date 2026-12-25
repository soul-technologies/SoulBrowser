plugins {
    id("com.android.application") version "8.7.3"
    id("org.jetbrains.kotlin.android") version "2.0.21"
}

android {
    namespace = "com.soultechnologies.soulbrowser"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.soultechnologies.soulbrowser"
        // His phone: Redmi Note 7, Android 10 (API 29).
        minSdk = 26
        targetSdk = 35
        versionCode = 8
        versionName = "1.5.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            isShrinkResources = false
            // No key in the tree: CI signs with AGP's injected signing properties.
        }
        debug {
            applicationIdSuffix = ".debug"
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
        // The extractor calls Java 9+ library methods (List.of, Map.of, URLEncoder.encode with a
        // charset) that Android only grew in later versions. Desugaring brings them down to
        // Android 9, the oldest phone this app is for; without it the YouTube mode throws
        // NoSuchMethodError there.
        isCoreLibraryDesugaringEnabled = true
    }
    kotlinOptions {
        jvmTarget = "17"
        // The extractor is compiled with a newer Kotlin than this project uses. Its own code is
        // Java, so reading its metadata is safe; without this the build refuses to look at it.
        freeCompilerArgs = freeCompilerArgs + "-Xskip-metadata-version-check"
    }
    buildFeatures {
        buildConfig = true
    }
    packaging {
        resources {
            excludes += setOf("META-INF/LICENSE*", "META-INF/NOTICE*", "META-INF/DEPENDENCIES", "META-INF/*.kotlin_module")
        }
    }
    testOptions {
        unitTests.isReturnDefaultValues = true
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.appcompat:appcompat:1.7.0")

    // The YouTube mode: streams resolved by NewPipe Extractor (GPLv3) and played by Media3.
    implementation("com.github.TeamNewPipe:NewPipeExtractor:v0.27.2")
    implementation("androidx.media3:media3-exoplayer:1.9.0")
    implementation("androidx.media3:media3-ui:1.9.0")
    implementation("androidx.media3:media3-session:1.9.0")

    coreLibraryDesugaring("com.android.tools:desugar_jdk_libs:2.1.5")

    testImplementation("junit:junit:4.13.2")
}
