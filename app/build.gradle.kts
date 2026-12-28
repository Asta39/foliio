import java.util.Properties
import java.util.zip.ZipFile
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
}

android {
    namespace = "app.folio"
    compileSdk {
        version = release(37) { minorApiLevel = 2 }
    }

    defaultConfig {
        // Working title. Rename here and in `namespace` before publishing.
        applicationId = "app.folio"
        minSdk = 26
        targetSdk = 37
        versionCode = 2
        versionName = "0.2.0"

        // Where the weekly catalog job publishes its snapshot (a GitHub Release asset).
        buildConfigField(
            "String",
            "CATALOG_URL",
            "\"https://github.com/Asta39/foliio/releases/download/catalog-latest/catalog.sqlite.gz\"",
        )
        // Settings → Updates looks here for a newer Folio: releases tagged vX.Y.Z with an APK.
        buildConfigField(
            "String",
            "RELEASES_URL",
            "\"https://api.github.com/repos/Asta39/foliio/releases?per_page=30\"",
        )
        // Project Gutenberg asks apps to send a way to reach the developer in their User-Agent.
        // The repository's page (and its issues) is that contact.
        buildConfigField("String", "CONTACT_URL", "\"https://github.com/Asta39/foliio\"")
        // Read Aloud's natural voices download from this release (tools/voices/pack_voices.py).
        buildConfigField("String", "VOICES_URL", "\"https://github.com/Asta39/foliio/releases/download/voices-1/\"")
        // The speech library is native code. Phones are arm64-v8a or, if old, armeabi-v7a.
        // Leaving out x86 keeps about 20 MB out of the APK; debug builds add x86_64 for emulators.
        ndk { abiFilters += listOf("arm64-v8a", "armeabi-v7a") }
    }

    lint {
        // Deliberate: see abiFilters above. Folio isn't offered for Chromebooks.
        disable += "ChromeOsAbiSupport"
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
        isCoreLibraryDesugaringEnabled = true
    }

    packaging {
        resources.excludes.add("META-INF/*")
        jniLibs {
            // sherpa-onnx ships its C and C++ interfaces too; Folio uses only the JNI one.
            excludes += listOf("**/libsherpa-onnx-c-api.so", "**/libsherpa-onnx-cxx-api.so")
            // Compressed in the APK: about 10 MB to download for a phone's type rather than 27 MB.
            useLegacyPackaging = true
        }
    }

    // A release keystore is described in keystore.properties (never committed). Without one,
    // release builds are signed with the debug key so they can still be installed to test speed.
    val keystore = rootProject.file("keystore.properties").takeIf { it.exists() }?.let { f ->
        Properties().apply { f.inputStream().use { load(it) } }
    }
    signingConfigs {
        if (keystore != null) {
            create("release") {
                storeFile = rootProject.file(keystore.getProperty("storeFile"))
                storePassword = keystore.getProperty("storePassword")
                keyAlias = keystore.getProperty("keyAlias")
                keyPassword = keystore.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        debug {
            ndk { abiFilters += "x86_64" }
        }
        getByName("release") {
            // R8 removes unused code and optimises the rest; with the baseline profile this is
            // most of the difference between smooth and stuttering scrolling in Compose.
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            // -PdebugSigned keeps a test build on the debug key, so it can update a copy installed
            // from Android Studio without wiping its data (Android won't swap signing keys).
            signingConfig = signingConfigs.findByName("release")
                ?.takeUnless { project.hasProperty("debugSigned") }
                ?: signingConfigs.getByName("debug")
        }
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
        optIn.add("org.readium.r2.shared.ExperimentalReadiumApi")
        optIn.add("androidx.compose.animation.ExperimentalSharedTransitionApi")
    }
}

ksp {
    arg("room.generateKotlin", "true")
}

dependencies {
    coreLibraryDesugaring(libs.desugar.jdk.libs)

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.navigation3)
    implementation(libs.androidx.navigation3.runtime)
    implementation(libs.androidx.navigation3.ui)

    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.ui.graphics)
    implementation(libs.compose.ui.tooling.preview)
    implementation(libs.compose.foundation)
    implementation(libs.compose.animation)
    implementation(libs.compose.material3)
    implementation(libs.compose.material.icons.core)
    debugImplementation(libs.compose.ui.tooling)

    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    ksp(libs.androidx.room.compiler)
    implementation(libs.androidx.work.runtime.ktx)
    implementation(libs.androidx.palette.ktx)

    implementation(libs.readium.shared)
    implementation(libs.readium.streamer)
    implementation(libs.readium.navigator)
    implementation(libs.readium.navigator.web.reflowable)
    implementation(libs.readium.navigator.web.fixedlayout)
    implementation(libs.readium.navigator.media.tts)
    // Read Aloud's natural voices (Piper). 1.13.8 is the last version with eSpeak NG built in,
    // which pronounces words no dictionary lists; later versions only look words up.
    implementation(libs.sherpa.onnx) { artifact { type = "aar" } }
    implementation(libs.jsoup)

    implementation(libs.haze)
    implementation(libs.haze.blur)
    implementation(libs.haze.blur.materials)
    implementation(libs.coil.compose)
    implementation(libs.coil.network.okhttp)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.media3.exoplayer)
    implementation(libs.media3.session)

    testImplementation(libs.junit)
    testImplementation(libs.org.json)
}

/**
 * Two fixes to Readium's web files, taken from the Readium version in use and served as app assets
 * at the same paths, which Android picks over the library's copies. Generated rather than copied
 * into the repo, so a Readium update can't leave Folio with old files.
 *
 * - src/main/readium-css/folio-after.css is appended to Readium CSS's ReadiumCSS-after.css.
 * - src/main/readium-css/folio-scroll-offset.js replaces the reflowable script's getOffsetForRect.
 *   In Scroll mode Readium scrolls a place (a sentence being read aloud, a search hit) to the very
 *   top of the screen, under the toolbar. Folio leaves the page alone when the place is already in
 *   the readable part of the screen, and otherwise brings it to about a quarter of the way down.
 *   Readium turns the offset into pixels with Compose's density, which AdaptiveScale enlarges, so
 *   the script divides by the same scale (layoutScale, worked out from the window the same way);
 *   otherwise every jump overshot by that much and the sentence ended up above the screen.
 *   AdaptiveScaleScriptTest keeps the two in step.
 */
abstract class PatchReadiumCss : DefaultTask() {
    @get:InputFiles abstract val readiumAar: ConfigurableFileCollection
    @get:InputFile abstract val patch: RegularFileProperty
    @get:InputFile abstract val scrollOffset: RegularFileProperty
    @get:OutputDirectory abstract val outputDir: DirectoryProperty

    @TaskAction
    fun run() {
        val out = outputDir.get().asFile.apply { deleteRecursively(); mkdirs() }
        val fix = patch.get().asFile.readText()
        val prefix = "assets/readium/navigator/web/internals/generated/readium-css/"
        var patched = 0
        readiumAar.files.forEach { aar ->
            ZipFile(aar).use { zip ->
                zip.entries().asSequence()
                    .filter { it.name.startsWith(prefix) && it.name.endsWith("/ReadiumCSS-after.css") || it.name == prefix + "ReadiumCSS-after.css" }
                    .forEach { entry ->
                        val css = zip.getInputStream(entry).bufferedReader().readText()
                        File(out, entry.name.removePrefix("assets/")).apply { parentFile.mkdirs() }.writeText(css + "\n" + fix)
                        patched++
                    }
            }
        }
        check(patched > 0) { "ReadiumCSS-after.css not found in ${readiumAar.files}: check patchReadiumCss for this Readium version." }

        val script = "assets/readium/navigator/web/internals/generated/reflowable-injectable-script.js"
        val original = "getOffsetForRect(t,e){return e?t.top+window.scrollY:t.left+window.scrollX}"
        val replacement = scrollOffset.get().asFile.readText().trim()
        var scripts = 0
        readiumAar.files.forEach { aar ->
            ZipFile(aar).use { zip ->
                val entry = zip.getEntry(script) ?: return@use
                val js = zip.getInputStream(entry).bufferedReader().readText()
                check(js.split(original).size == 2) { "getOffsetForRect changed in this Readium version: check patchReadiumCss." }
                File(out, script.removePrefix("assets/")).apply { parentFile.mkdirs() }.writeText(js.replace(original, replacement))
                scripts++
            }
        }
        check(scripts > 0) { "$script not found in ${readiumAar.files}: check patchReadiumCss for this Readium version." }
    }
}

val patchReadiumCss = tasks.register<PatchReadiumCss>("patchReadiumCss") {
    readiumAar.from(
        configurations.detachedConfiguration(
            dependencies.create("org.readium.kotlin-toolkit:readium-navigator-web-internals:${libs.versions.readium.get()}@aar"),
        ),
    )
    patch.set(layout.projectDirectory.file("src/main/readium-css/folio-after.css"))
    scrollOffset.set(layout.projectDirectory.file("src/main/readium-css/folio-scroll-offset.js"))
    outputDir.set(layout.buildDirectory.dir("generated/readium-css"))
}

androidComponents {
    onVariants { variant ->
        variant.sources.assets?.addGeneratedSourceDirectory(patchReadiumCss, PatchReadiumCss::outputDir)
    }
}

