import java.io.File

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
}

val rustDir = rootProject.file("rust")
val rustJniLibsDir = layout.buildDirectory.dir("rustJniLibs")

val buildRustLibs by tasks.registering(Exec::class) {
    workingDir(rustDir)
    val isWindows = System.getProperty("os.name").lowercase().contains("windows")
    val homeCargo = File(System.getProperty("user.home"), ".cargo/bin/cargo${if (isWindows) ".exe" else ""}")
    val cargoBin = if (homeCargo.exists()) homeCargo.absolutePath else "cargo"

    doFirst {
        val ndkDir = android.ndkDirectory
        environment("ANDROID_NDK_HOME", ndkDir.absolutePath)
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

android {
    namespace = "dev.waveform4a"
    compileSdk = 37

    defaultConfig {
        applicationId = "dev.waveform4a"
        minSdk = 26
        targetSdk = 37
        versionCode = 1
        versionName = "0.1.0"

        ndk {
            abiFilters += listOf("arm64-v8a", "armeabi-v7a", "x86_64")
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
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

    kotlinOptions {
        jvmTarget = "17"
    }

    buildFeatures {
        compose = true
    }

    sourceSets.getByName("main") {
        jniLibs.srcDir(rustJniLibsDir)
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
    implementation(libs.androidx.compose.material.icons)

    debugImplementation(libs.androidx.compose.ui.tooling)
    testImplementation(libs.junit)
}
