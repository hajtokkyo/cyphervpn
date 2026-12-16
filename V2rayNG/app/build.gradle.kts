import com.android.build.api.variant.BuildConfigField
import com.android.build.api.variant.FilterConfiguration
import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    id("com.jaredsburrows.license")
}

// Cypher: the Google Play build variant (Play prep, 1.1.0). Built with
// -PcypherPlayBuild=true (CI builds the Play bundle this way). It disables
// the self-updater entirely — Play policy forbids a Play-distributed app
// downloading/installing APKs from outside Play — so the app updates only
// through Play; the forced-update screen points at the Play listing instead
// of a direct download. The direct/sideload build (default, no property)
// keeps the VPS-manifest updater. Declared here (script scope) so both the
// android block and androidComponents can read it.
val cypherPlayBuild: Boolean =
    providers.gradleProperty("cypherPlayBuild").orNull?.toBoolean() ?: false

android {
    namespace = "com.v2ray.ang"
    compileSdk {
        version = release(37) {
            minorApiLevel = 1
        }
    }

    // Match CI by default: the NDK strips jniLibs, so its version affects APK bytes.
    // Keep the override for builds that intentionally select a different NDK.
    ndkVersion = providers.gradleProperty("NDK_VERSION").getOrElse("30.0.16248370")

    // Cypher versioning (owner order 2026-12-15, study: versioning-study.md):
    // version.properties at the repo root is the SINGLE source of truth.
    // versionName is the human MAJOR.MINOR.PATCH users see and must move on
    // every delivered release (it sat frozen at "1.1.0" for 20 releases,
    // which made every build look like a new app). versionBase is an in-repo
    // counter raised by 1 per release — NOT the CI run number or commit
    // count, which burned numbers on failed runs and made the next code
    // unpredictable. The per-ABI scheme below (playstore 4_000_000 + base,
    // fdroid 5_000_000 + 100*base + abi) is unchanged, as are the package
    // and the signing key — those plus a rising code are what make in-place
    // updates possible. CI (.github/scripts/verify-version.py) fails the
    // build if versionName repeats the last released name or the code does
    // not exceed the last released code. cypher-crypto's derive script reads
    // the same file, so the config-key salt always matches the built code.
    // Imported Properties: plain `java.util.Properties` does not resolve
    // inside android {} — `java` there is the JavaPluginExtension accessor.
    val cypherVersionProps = Properties().apply {
        val propsFile = file("../../version.properties")
        check(propsFile.exists()) { "Missing version.properties at repo root" }
        propsFile.inputStream().use { load(it) }
    }
    val cypherVersionName: String =
        cypherVersionProps.getProperty("versionName")?.trim().orEmpty()
    check(Regex("""\d+\.\d+\.\d+""").matches(cypherVersionName)) {
        "version.properties versionName must be MAJOR.MINOR.PATCH, was '$cypherVersionName'"
    }
    val cypherBaseVersionCode: Int =
        cypherVersionProps.getProperty("versionBase")?.trim()?.toIntOrNull()
            ?: error("version.properties versionBase must be an integer")
    check(cypherBaseVersionCode > 0) { "version.properties versionBase must be positive" }

    defaultConfig {
        applicationId = "com.cypher.sali"
        minSdk = 29
        targetSdk = 37
        versionCode = cypherBaseVersionCode
        versionName = cypherVersionName

        val abiFilterList = providers.gradleProperty("ABI_FILTERS").orNull?.split(';')
        splits {
            abi {
                // Cypher hardening (Phase 2): the Play bundle build
                // must not build split APKs — with resource shrinking
                // on, AGP fails buildPlaystoreReleasePreBundle with
                // "Multiple shrunk-resources files" when splits and a
                // bundle share a build directory (issuetracker
                // 402800800). Play splits the bundle itself, so the
                // Play variant needs no ABI splits; direct APK builds
                // keep them.
                isEnable = !cypherPlayBuild
                reset()
                if (!abiFilterList.isNullOrEmpty()) {
                    include(*abiFilterList.toTypedArray())
                } else {
                    include(
                        "arm64-v8a",
                        "armeabi-v7a",
                        "x86_64",
                        "x86"
                    )
                }
                isUniversalApk = abiFilterList.isNullOrEmpty()
            }
        }

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

    }

    buildTypes {
        release {
            // Cypher hardening (Phase 2, owner order 2026-12-15):
            // R8 obfuscation + resource shrinking on every release
            // build. This was OFF, so shipped APKs carried full class
            // and method names. Keep rules for the reflection/JNI/
            // serialization surfaces live in proguard-rules.pro; do
            // not turn this off to "fix" a crash — add the missing
            // keep rule instead, with a comment naming the surface.
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }

    flavorDimensions.add("distribution")
    productFlavors {
        create("fdroid") {
            dimension = "distribution"
            applicationIdSuffix = ".fdroid"
        }
        create("playstore") {
            dimension = "distribution"
        }
    }

    sourceSets {
        getByName("main") {
            jniLibs.directories.add("libs")
            // Cypher: closed sources compile as part of this module, same
            // packages, so the shell calls the closed API directly. Two
            // closed trees (owner order 2026-12-15, Phase 1 split):
            //  1. <repo-root>/cypher-crypto/closed — sensitive logic
            //     (exit verification, owner-config handling/decrypt,
            //     delivery/update/forced-update fetch, decoys,
            //     anti-tamper; the v2ray connection logic was opened
            //     into the shell 2026-12-15). Moved into the private
            //     cypher-crypto repo 2026-12-15; excluded from the
            //     public shell snapshot.
            //  2. <repo-root>/cypher-crypto — config crypto (same
            //     private repo h65369632-ai/cypher-crypto, checked
            //     out by CI).
            // See the fail-fast checks below. Both java.srcDirs AND
            // kotlin.srcDirs are needed: the Kotlin plugin does not pick
            // up extra directories from java.srcDirs alone.
            java.srcDirs(
                "src/main/java",
                "../../cypher-crypto/closed/src/main/java",
                "../../cypher-crypto/src/main/java",
            )
            kotlin.srcDirs(
                "src/main/java",
                "../../cypher-crypto/closed/src/main/java",
                "../../cypher-crypto/src/main/java",
            )
        }
        getByName("test") {
            java.srcDirs(
                "src/test/java",
                "../../cypher-crypto/closed/src/test/java",
                "../../cypher-crypto/src/test/java",
            )
            kotlin.srcDirs(
                "src/test/java",
                "../../cypher-crypto/closed/src/test/java",
                "../../cypher-crypto/src/test/java",
            )
        }
    }

    // Cypher: the closed logic tree must be present. The public shell
    // snapshot deliberately excludes it, so a standalone build from
    // public source alone fails HERE with a clear error; there is no
    // fallback and no stub logic in the shell.
    if (!file("../../cypher-crypto/closed/src/main/java").exists()) {
        throw GradleException(
            "Missing closed Cypher logic module (cypher-crypto/closed/): the " +
                "exit-verification, owner-config and update logic is " +
                "not in the public shell. A standalone build from public " +
                "source alone cannot produce the APK.",
        )
    }

    // Cypher: the config-crypto code (KDF, fragments, decrypt) is CLOSED —
    // it lives in the private repo h65369632-ai/cypher-crypto, never in this
    // public repo (MahsaNG-style). CI checks it out before the build (secret
    // CYPHER_CRYPTO_PAT). Without it the build fails HERE with a clear error
    // naming the missing module; there is no fallback and no stub crypto in
    // the public source, so the APK cannot be built standalone from it.
    if (!file("../../cypher-crypto").exists()) {
        throw GradleException(
            "Missing closed Cypher crypto module (h65369632-ai/cypher-crypto): " +
                "the config-crypto code is not in the public repo. CI checks it out " +
                "with the CYPHER_CRYPTO_PAT secret; a standalone build from public " +
                "source alone cannot produce the APK.",
        )
    }

    // Cypher: the native lib holding fragment B of the per-version config
    // key. Built by the existing NDK toolchain from the closed module's
    // CMakeLists; the fragment source is a stub there and is overwritten
    // at build time in CI (see cypher-crypto/scripts/derive-config-key.py).
    externalNativeBuild {
        cmake {
            path = file("../../cypher-crypto/src/main/cpp/CMakeLists.txt")
            version = "3.22.1"
        }
    }

    compileOptions {
        isCoreLibraryDesugaringEnabled = true
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        buildConfig = true
        compose = true
    }

    androidResources {
        generateLocaleConfig = true
        localeFilters += listOf(
            "en",
            "zh-rCN",
            "zh-rTW",
            "vi",
            "ru",
            "fa",
            "ar",
            "az",
            "bn",
            "bqi-rIR",
            "pt-rBR"
        )
    }

    packaging {
        jniLibs {
            useLegacyPackaging = true
        }
    }

    testOptions {
        unitTests.all {
            it.useJUnitPlatform()
            // Treat Jupiter discovery warnings as failures: JUnit 4 failed on an invalid @Test
            // method, such as one that returns a value, while Jupiter only warns and skips it.
            // The key is @API(status = EXPERIMENTAL) in JUnit 6; after a JUnit upgrade, check
            // that a temporary `@Test fun probe() = 1` still fails the unit test task.
            it.systemProperty("junit.platform.discovery.issue.severity.critical", "WARNING")
        }
    }

}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

androidComponents {
    onVariants { variant ->
        val isFdroid = variant.productFlavors.any { it.first == "distribution" && it.second == "fdroid" }
        val distribution = if (isFdroid) "F-Droid" else "Play Store"
        checkNotNull(variant.buildConfigFields) { "BuildConfig must be enabled for ${variant.name}" }.put(
            "DISTRIBUTION",
            BuildConfigField("String", "\"$distribution\"", null)
        )
        checkNotNull(variant.buildConfigFields) { "BuildConfig must be enabled for ${variant.name}" }.put(
            "CYPHER_PLAY_BUILD",
            BuildConfigField("boolean", cypherPlayBuild.toString(), null)
        )
        val abiVersionCodes = mapOf(
            "armeabi-v7a" to 2, "arm64-v8a" to 1, "x86" to 4, "x86_64" to 3, "universal" to 0
        )

        variant.outputs.forEach { output ->
            val abi = output.filters.firstOrNull { it.filterType == FilterConfiguration.FilterType.ABI }
                ?.identifier ?: "universal"
            output.outputFileName.set(output.versionName.map { versionName ->
                // Cypher: GitHub lists a release's files by name, and a version starts with a digit, which sorts
                // before "fdroid": the F-Droid files come after the others. The app's update check finds its file
                // by "fdroid" and the ABI anywhere in the name, see UpdateCheckerManager.getDownloadUrl.
                if (isFdroid) "Cypher_fdroid_${versionName}_${abi}.apk" else "Cypher_${versionName}_${abi}.apk"
            })

            val abiVersionCode = abiVersionCodes[abi] ?: return@forEach
            val baseVersionCode = output.versionCode.get()
            // Preserve the published version-code ranges for in-place updates.
            output.versionCode.set(
                if (isFdroid) 5_000_000 + 100 * baseVersionCode + abiVersionCode
                else 4_000_000 + baseVersionCode
            )
        }
    }
}

dependencies {
    // Core Libraries
    implementation(fileTree(mapOf("dir" to "libs", "include" to listOf("*.aar", "*.jar"))))

    // AndroidX Core Libraries
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.appcompat)

    // Compose Libraries
    implementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(platform(libs.androidx.compose.bom))

    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.foundation)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.tv.material)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.lifecycle.runtime.compose)
    implementation(libs.coil.compose)

    debugImplementation(libs.androidx.compose.ui.tooling)

    // Data and Storage Libraries
    implementation(libs.mmkv.static)
    implementation(libs.gson)
    implementation(libs.okhttp)

    // Reactive and Utility Libraries
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.coroutines.core)

    // QR Code: CameraX + ZXing
    implementation(libs.camerax.core)
    implementation(libs.camerax.camera2)
    implementation(libs.camerax.lifecycle)
    implementation(libs.camerax.compose)
    implementation(libs.core) // zxing core

    // AndroidX Lifecycle and Architecture Components
    implementation(libs.lifecycle.viewmodel.ktx)
    implementation(libs.lifecycle.runtime.ktx)
    implementation(libs.lifecycle.viewmodel.compose)

    // Background Task Libraries
    implementation(libs.work.runtime.ktx)
    implementation(libs.work.multiprocess)

    // Reorderable list
    implementation(libs.reorderable)

    // Testing Libraries
    testImplementation(platform(libs.junit.bom))
    testImplementation(libs.junit.jupiter)
    testRuntimeOnly(libs.junit.platform.launcher)
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.espresso.core)
    testImplementation(libs.mockito.core)
    testImplementation(libs.mockito.kotlin)
    testImplementation(libs.kotlinx.coroutines.test)
    coreLibraryDesugaring(libs.desugar.jdk.libs)
}
