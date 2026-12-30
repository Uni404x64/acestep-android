import java.util.Base64

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
}

// Versioning: CI run number drives both (tag v0.1.<run>).
val appVersionCode = System.getenv("GITHUB_RUN_NUMBER")?.toIntOrNull() ?: 1

// Optional release signing from CI secrets. ANDROID_KEYSTORE_BASE64 is decoded
// into the build dir. Without it (PRs, or before the secrets exist) the release
// build falls back to the debug key; CI keeps that debug key in its cache so
// successive builds still install as updates.
val keystoreB64: String? = System.getenv("ANDROID_KEYSTORE_BASE64")?.trim()?.takeIf { it.isNotEmpty() }
val releaseKeystore: File? = keystoreB64?.let { b64 ->
    layout.buildDirectory.file("signing/release.jks").get().asFile.also { f ->
        f.parentFile.mkdirs()
        f.writeBytes(Base64.getMimeDecoder().decode(b64))
    }
}

android {
    namespace = "io.github.uni404x64.synthkit404"
    compileSdk = 35

    defaultConfig {
        applicationId = "io.github.uni404x64.synthkit404"
        minSdk = 29
        targetSdk = 35
        versionCode = appVersionCode
        versionName = "0.1.$appVersionCode"

        ndk {
            abiFilters += "arm64-v8a"
        }
    }

    signingConfigs {
        // CI keeps one debug keystore in its cache (CI_DEBUG_KEYSTORE) so
        // debug-signed releases share a signature and install as updates.
        getByName("debug") {
            System.getenv("CI_DEBUG_KEYSTORE")?.takeIf { file(it).exists() }?.let { path ->
                storeFile = file(path)
                storePassword = "android"
                keyAlias = "androiddebugkey"
                keyPassword = "android"
            }
        }
        if (releaseKeystore != null) {
            create("release") {
                storeFile = releaseKeystore
                storePassword = System.getenv("ANDROID_KEYSTORE_PASSWORD")
                keyAlias = System.getenv("ANDROID_KEY_ALIAS")
                keyPassword = System.getenv("ANDROID_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
            signingConfig = if (releaseKeystore != null) {
                signingConfigs.getByName("release")
            } else {
                signingConfigs.getByName("debug")
            }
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
        buildConfig = true
    }

    packaging {
        jniLibs {
            // ace-server ships as an executable named lib*.so. It must be
            // extracted to nativeLibraryDir (not mmapped from the APK) so it
            // can be exec()'d; this is the modern spelling of
            // android:extractNativeLibs="true".
            useLegacyPackaging = true
            // Everything in jniLibs is already stripped by native/build-android.sh.
            keepDebugSymbols += "**/*.so"
        }
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.service)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.navigation.compose)

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.extended)
    debugImplementation(libs.androidx.compose.ui.tooling)

    implementation(libs.androidx.media3.exoplayer)
    implementation(libs.androidx.media3.session)
    implementation(libs.okhttp)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.kotlinx.coroutines.android)

    testImplementation(libs.junit)
}


/**
 * THIRD_PARTY_NOTICES.md lives once, at the repo root. This copies it into
 * the APK's assets at build time (generated source dir), so the in-app
 * viewer can never drift from the file in git.
 */
abstract class SyncNotices : DefaultTask() {
    @get:InputFile
    abstract val source: RegularFileProperty

    @get:OutputDirectory
    abstract val outputDir: DirectoryProperty

    @TaskAction
    fun copy() {
        val out = outputDir.get().asFile
        out.mkdirs()
        source.get().asFile.copyTo(File(out, "THIRD_PARTY_NOTICES.md"), overwrite = true)
    }
}

val syncNotices = tasks.register<SyncNotices>("syncNotices") {
    source.set(rootProject.layout.projectDirectory.file("THIRD_PARTY_NOTICES.md"))
}

androidComponents {
    onVariants { variant ->
        variant.sources.assets?.addGeneratedSourceDirectory(syncNotices, SyncNotices::outputDir)
    }
}
