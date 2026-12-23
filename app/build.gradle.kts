import java.util.Properties
import java.io.FileInputStream
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

val keystoreProps = Properties().apply {
    val f = rootProject.file("keystore.properties")
    if (f.exists()) FileInputStream(f).use { load(it) }
}

// See keystore.properties.example. Absent on a fresh clone and in CI, which is
// fine: only release builds need it, and they refuse to run without it below.
val hasReleaseSigning = keystoreProps["storeFile"] != null

val geckoViewVersion = providers.gradleProperty("geckoViewVersion").get()
val geckoViewAbis = providers.gradleProperty("geckoViewAbis").get()
    .split(",").map { it.trim() }.filter { it.isNotEmpty() }

android {
    namespace = "sleepy.haven.browser"
    // GeckoView 161 needs the 37.2 platform (Gradle downloads it when the SDK licences are accepted).
    compileSdk {
        version = release(37) {
            minorApiLevel = 2
        }
    }

    defaultConfig {
        applicationId = "sleepy.haven.browser"
        minSdk = 26
        targetSdk = 36
        versionCode = 15
        versionName = "1.7.2"
        // Shown at the bottom of Settings. Change both with every build handed over.
        buildConfigField("int", "BUILD_NUMBER", "35")
        buildConfigField("String", "BUILD_DATE", "\"2026-12-23\"")
        vectorDrawables { useSupportLibrary = true }
        // GeckoView ships a large native library per ABI: build only the ones listed.
        ndk { abiFilters += geckoViewAbis }
        // false: pages run on WebView, as before. true: pages run on GeckoView (work in progress).
        buildConfigField("boolean", "USE_GECKO", providers.gradleProperty("useGecko").getOrElse("false"))
    }

    signingConfigs {
        if (hasReleaseSigning) {
            create("release") {
                storeFile = rootProject.file(keystoreProps["storeFile"] as String)
                storePassword = keystoreProps["storePassword"] as String
                keyAlias = keystoreProps["keyAlias"] as String
                keyPassword = keystoreProps["keyPassword"] as String
            }
        }
    }

    buildTypes {
        release {
            // AGP 9.3+: R8 shrinking, optimization, and obfuscation, plus
            // resource shrinking. Default Android keep rules are included.
            // Play requires each DEX score at or above 25% once DEX exceeds 10 MB.
            optimization {
                enable = true
            }
            if (hasReleaseSigning) {
                signingConfig = signingConfigs.getByName("release")
            }
        }
        // The release build (R8, no debugging) signed with the debug key, so it
        // installs over a debug build and needs no keystore. Use it to judge how
        // fast the app really is: a debug build of a Compose app runs several
        // times slower than anything a reader would get.
        create("fast") {
            initWith(getByName("release"))
            signingConfig = signingConfigs.getByName("debug")
            matchingFallbacks += listOf("release")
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
    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
    testOptions {
        unitTests.isReturnDefaultValues = true
    }
    sourceSets {
        getByName("test") {
            // Leaf dirs so JSON lands at the classpath root (loaders use basename).
            resources.srcDir(rootProject.file("../shared/contract/fixtures/crypto"))
            resources.srcDir(rootProject.file("../shared/contract/fixtures/wire"))
            resources.srcDir(rootProject.file("../shared/contract/fixtures/auth"))
            resources.srcDir(rootProject.file("../shared/contract/http"))
        }
    }
}

kotlin {
    compilerOptions {
        jvmTarget = JvmTarget.JVM_17
    }
}

// Without a signing config, assembleRelease and bundleRelease still "succeed"
// and quietly write an unsigned APK/AAB that no device and no Play upload will
// accept. Fail before anything is compiled, so those artifacts can never be
// produced by accident. This also fails a plain "gradle build", which pulls in
// assembleRelease. Escape hatch: ZSYNC_ALLOW_UNSIGNED=1
val allowUnsignedRelease =
    providers.environmentVariable("ZSYNC_ALLOW_UNSIGNED").orNull == "1"

gradle.taskGraph.whenReady {
    val unsignedRelease = allTasks.filter {
        it.name == "assembleRelease" || it.name == "bundleRelease"
    }
    if (unsignedRelease.isNotEmpty() && !hasReleaseSigning && !allowUnsignedRelease) {
        throw GradleException(
            """
            Release signing is not configured, so ${unsignedRelease.joinToString { it.name }} would
            write an unsigned artifact that nothing will install.
            Copy android/keystore.properties.example to android/keystore.properties and point
            storeFile at the release keystore, or add ZSYNC_ALLOW_UNSIGNED=1 to build an
            unsigned artifact on purpose.
            """.trimIndent()
        )
    }
}

dependencies {
    constraints {
        implementation("androidx.fragment:fragment:1.9.1")
    }

    val composeBom = platform("androidx.compose:compose-bom:2026.09.00")
    implementation(composeBom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.foundation:foundation")
    // Ahead of the BOM, which only lists stable releases: 1.5 brings Material 3
    // Expressive. Back to the BOM entry once it ships 1.5.
    implementation("androidx.compose.material3:material3:1.5.0-rc01")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.compose.animation:animation")
    implementation("androidx.compose.ui:ui-tooling-preview")
    debugImplementation("androidx.compose.ui:ui-tooling")

    implementation("androidx.core:core-ktx:1.19.0")
    implementation("androidx.activity:activity-compose:1.13.0")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.11.0")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.11.0")
    implementation("androidx.security:security-crypto:1.1.0")
    implementation("com.google.mlkit:genai-prompt:1.0.0")
    implementation("com.k2fsa.sherpa.onnx:sherpa-onnx:1.13.8@aar")
    // Unpacks the natural voice downloads (.tar.bz2).
    implementation("org.apache.commons:commons-compress:1.27.1")
    implementation("com.google.ai.edge.litertlm:litertlm-android:0.18.0")
    implementation("com.google.android.play:review-ktx:2.0.2")
    implementation("com.caverock:androidsvg-aar:1.4")
    // The browser engine (release channel, one artifact per ABI).
    geckoViewAbis.forEach { abi ->
        implementation("org.mozilla.geckoview:geckoview-$abi:$geckoViewVersion")
    }
    // Adds the cookie banner script before a page's own scripts run.
    // Leaves with the WebView path once the Gecko swap is finished.
    implementation("androidx.webkit:webkit:1.18.0")
    // The page's pull-to-refresh indicator.
    implementation("androidx.swiperefreshlayout:swiperefreshlayout:1.1.0")
    // Installs the baseline profile (src/main/baseline-prof.txt) for sideloaded
    // and debug installs too; Play applies it by itself.
    implementation("androidx.profileinstaller:profileinstaller:1.4.1")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20260814")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.11.0")
}
