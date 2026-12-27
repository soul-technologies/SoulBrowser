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
        versionCode = 10
        versionName = "1.6.0"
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

// ---------------------------------------------------------------------------------------------
// The extractor jar, patched before it is dexed.
//
// NewPipe Extractor's Utils class encodes and decodes URLs with the Charset overloads of
// URLEncoder/URLDecoder, and Android only added those in version 13. Library desugaring does not
// cover java.net at all, so on Android 9-12 that class throws NoSuchMethodError. The class is
// rebuilt from the library's own source (GPLv3, same licence as this app) with the plain-string
// overloads, and swapped into the jar.
// ---------------------------------------------------------------------------------------------
val extractorBase = configurations.create("extractorBase") {
    isTransitive = false
    isCanBeConsumed = false
}

dependencies {
    add("extractorBase", "com.github.TeamNewPipe:NewPipeExtractor:v0.27.2")
}

val patchedUtilsClasses = layout.buildDirectory.dir("patched-utils")

val compilePatchedUtils = tasks.register<org.gradle.api.tasks.compile.JavaCompile>("compilePatchedUtils") {
    source = fileTree("patched-utils")
    classpath = extractorBase
    destinationDirectory.set(patchedUtilsClasses)
    options.encoding = "UTF-8"
    sourceCompatibility = "17"
    targetCompatibility = "17"
}

val patchedExtractorJar = tasks.register<org.gradle.api.tasks.bundling.Jar>("patchedExtractorJar") {
    dependsOn(compilePatchedUtils)
    from({ zipTree(extractorBase.singleFile) }) {
        exclude("org/schabi/newpipe/extractor/utils/Utils.class")
    }
    from(patchedUtilsClasses)
    archiveFileName.set("newpipe-extractor-android.jar")
    destinationDirectory.set(layout.buildDirectory.dir("patched-extractor"))
    duplicatesStrategy = DuplicatesStrategy.EXCLUDE
}

dependencies {
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.appcompat:appcompat:1.7.0")

    // The YouTube mode: streams resolved by NewPipe Extractor (GPLv3) and played by Media3.
    // The patched jar has no POM, so the extractor's own dependencies are listed here.
    implementation(files(patchedExtractorJar))
    implementation("org.jetbrains.kotlin:kotlin-stdlib:2.5.0")
    implementation("com.github.TeamNewPipe:nanojson:e9d656ddb49a412a5a0a5d5ef20ca7ef09549996")
    implementation("org.jsoup:jsoup:1.24.1")
    implementation("com.google.code.findbugs:jsr305:3.0.2")
    implementation("com.google.protobuf:protobuf-javalite:4.37.0")
    implementation("org.mozilla:rhino:1.8.1")
    implementation("org.mozilla:rhino-engine:1.8.1")
    implementation("androidx.media3:media3-exoplayer:1.9.0")
    implementation("androidx.media3:media3-ui:1.9.0")
    implementation("androidx.media3:media3-session:1.9.0")

    coreLibraryDesugaring("com.android.tools:desugar_jdk_libs:2.1.5")

    testImplementation("junit:junit:4.13.2")
}
