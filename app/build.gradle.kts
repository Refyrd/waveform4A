import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import java.io.File
import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

val rustDir = rootProject.file("rust")
val rustJniLibsDir = layout.buildDirectory.dir("rustJniLibs")

val buildRustLibs by tasks.registering(Exec::class) {
    workingDir(rustDir)
    val isWindows = System.getProperty("os.name").lowercase().contains("windows")
    val exeSuffix = if (isWindows) ".exe" else ""
    val localTools = rootProject.file(".tools")
    val localCargo = File(localTools, "cargo/bin/cargo$exeSuffix")
    val homeCargo = File(System.getProperty("user.home"), ".cargo/bin/cargo$exeSuffix")
    val cargoBin = when {
        localCargo.exists() -> localCargo.absolutePath
        homeCargo.exists() -> homeCargo.absolutePath
        else -> "cargo"
    }

    doFirst {
        val ndkHome = resolveNdkDir()
        environment("ANDROID_NDK_HOME", ndkHome.absolutePath)
        if (localCargo.exists()) {
            val cargoHome = File(localTools, "cargo")
            val rustupHome = File(localTools, "rustup")
            val binDir = File(cargoHome, "bin").absolutePath
            environment("CARGO_HOME", cargoHome.absolutePath)
            environment("RUSTUP_HOME", rustupHome.absolutePath)
            environment("PATH", "$binDir${File.pathSeparator}${System.getenv("PATH") ?: ""}")
        }
    }

    commandLine(
        cargoBin, "ndk",
        "-t", "arm64-v8a",
        "-t", "armeabi-v7a",
        "-t", "x86_64",
        "-o", rustJniLibsDir.get().asFile.absolutePath,
        "build", "--release",
    )
}

fun resolveNdkDir(): File {
    System.getenv("ANDROID_NDK_HOME")?.let { File(it) }?.takeIf { it.isDirectory }?.let { return it }
    val localProps = rootProject.file("local.properties")
    val sdkFromProps = if (localProps.exists()) {
        Properties().apply { localProps.inputStream().use(::load) }.getProperty("sdk.dir")
    } else null
    val sdkDir = listOfNotNull(
        sdkFromProps,
        System.getenv("ANDROID_HOME"),
        System.getenv("ANDROID_SDK_ROOT"),
        rootProject.file(".tools/android-sdk").absolutePath,
    ).map(::File).firstOrNull { it.isDirectory }
        ?: error("Android SDK directory not found; set ANDROID_HOME or sdk.dir in local.properties")

    val ndkRoot = File(sdkDir, "ndk")
    return ndkRoot.listFiles()?.filter { it.isDirectory }?.maxByOrNull { it.name }
        ?: error("Android NDK not found under ${ndkRoot.absolutePath}")
}

android {
    namespace = "dev.waveform4a"
    compileSdk {
        version = release(37) {
            minorApiLevel = 1
        }
    }

    defaultConfig {
        applicationId = "dev.waveform4a"
        minSdk = 26
        targetSdk = 37
        versionCode = (System.getenv("VERSION_CODE")?.toIntOrNull()) ?: 1
        versionName = System.getenv("RELEASE_VERSION")?.removePrefix("v")?.ifBlank { null } ?: "0.1.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        ndk {
            abiFilters += listOf("arm64-v8a", "armeabi-v7a", "x86_64")
        }
    }

    signingConfigs {
        val keystorePath = System.getenv("RELEASE_KEYSTORE_PATH")
        if (!keystorePath.isNullOrBlank() && File(keystorePath).exists()) {
            create("release") {
                storeFile = File(keystorePath)
                storePassword = System.getenv("RELEASE_KEYSTORE_PASS")
                keyAlias = System.getenv("RELEASE_KEY_ALIAS")
                keyPassword = System.getenv("RELEASE_KEY_PASS")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            signingConfig = signingConfigs.findByName("release") ?: signingConfigs.getByName("debug")
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
    }

    sourceSets.getByName("main") {
        jniLibs.directories.add(rustJniLibsDir.get().asFile.absolutePath)
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

tasks.matching {
    (it.name.startsWith("merge") && it.name.endsWith("JniLibFolders")) ||
        it.name == "mergeDebugJniLibs" ||
        it.name == "mergeReleaseJniLibs"
}.configureEach {
    dependsOn(buildRustLibs)
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)

    debugImplementation(libs.androidx.compose.ui.tooling)
    testImplementation(libs.junit)
    androidTestImplementation(libs.androidx.test.ext.junit)
    androidTestImplementation(libs.androidx.test.runner)
}
