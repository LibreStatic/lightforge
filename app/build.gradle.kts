import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
    alias(libs.plugins.hilt)
    alias(libs.plugins.baselineprofile)
}

dependencyLocking {
    lockAllConfigurations()
}

// Upload key for Play: env vars in CI, ~/.android/lightforge/keystore.properties locally.
val releaseKeystore: Map<String, String> = run {
    val props = Properties()
    val file = File(
        providers.gradleProperty("lightforge.keystoreProperties").orNull
            ?: "${System.getProperty("user.home")}/.android/lightforge/keystore.properties",
    )
    if (file.isFile) file.inputStream().use { props.load(it) }
    val values = props.stringPropertyNames().associateWith { props.getProperty(it) }.toMutableMap()
    mapOf(
        "storeFile" to "LIGHTFORGE_KEYSTORE_PATH",
        "storePassword" to "LIGHTFORGE_KEYSTORE_PASSWORD",
        "keyAlias" to "LIGHTFORGE_KEY_ALIAS",
        "keyPassword" to "LIGHTFORGE_KEY_PASSWORD",
    ).forEach { (key, env) -> System.getenv(env)?.let { values[key] = it } }
    values
}
val hasReleaseKeystore = releaseKeystore["storeFile"]?.let { File(it).isFile } == true &&
    listOf("storePassword", "keyAlias", "keyPassword").all { !releaseKeystore[it].isNullOrEmpty() }

// Advanced storage mode (ADR-046). `-Plightforge.allFilesAccess=false` (or gradle.properties) removes
// MANAGE_EXTERNAL_STORAGE from the merged manifest and binds the no-op AdvancedStorage.
val allFilesAccess = providers.gradleProperty("lightforge.allFilesAccess").orNull?.toBooleanStrictOrNull() ?: true

android {
    namespace = "com.librestatic.lightforge"
    compileSdk = 37

    defaultConfig {
        applicationId = "com.librestatic.lightforge"
        minSdk = 30
        targetSdk = 36
        // -Plightforge.versionCode wins; CI derives it from the run number plus an offset
        // that keeps it above the last manually uploaded code; local builds fall back to 139.
        versionCode = providers.gradleProperty("lightforge.versionCode").orNull?.toInt()
            ?: System.getenv("GITHUB_RUN_NUMBER")?.toIntOrNull()?.let {
                it + (providers.gradleProperty("lightforge.versionCodeOffset").orNull?.toInt() ?: 100)
            }
            ?: 139
        versionName = "1.0.1"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    signingConfigs {
        if (hasReleaseKeystore) {
            create("release") {
                storeFile = File(releaseKeystore.getValue("storeFile"))
                storePassword = releaseKeystore.getValue("storePassword")
                keyAlias = releaseKeystore.getValue("keyAlias")
                keyPassword = releaseKeystore.getValue("keyPassword")
            }
        }
    }

    flavorDimensions += "distribution"
    productFlavors {
        create("offline") {
            dimension = "distribution"
        }
        create("demo") {
            dimension = "distribution"
            applicationIdSuffix = ".demo"
            versionNameSuffix = "-demo"
        }
    }

    buildTypes {
        debug {
            // Explicit acceptance installs must never replace the user's debug application/data.
            applicationIdSuffix = if (providers.gradleProperty("lightforge.pdfAcceptance").orNull == "true") {
                ".pdfacceptance"
            } else {
                ".debug"
            }
        }
        release {
            // Opt-in minified acceptance APK is isolated from every user's normal/debug install.
            if (providers.gradleProperty("lightforge.remoteReleaseAcceptance").orNull == "true") {
                applicationIdSuffix = ".remoteacceptance"
                signingConfig = signingConfigs.getByName("debug")
            } else if (hasReleaseKeystore) {
                signingConfig = signingConfigs.getByName("release")
            }
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
        create("benchmark") {
            initWith(getByName("release"))
            signingConfig = signingConfigs.getByName("debug")
            matchingFallbacks += "release"
            isDebuggable = false
        }
    }

    // Local builds get a red "DEBUG" launcher badge so they stand apart from the Play install.
    sourceSets {
        getByName("debug").res.srcDir("src/debugBadge/res")
        getByName("benchmark").res.srcDir("src/debugBadge/res")
    }

    defaultConfig.buildConfigField("boolean", "ALL_FILES_ACCESS", allFilesAccess.toString())

    // Only the reviewed Play candidate may show this edition automatically.
    val newsCandidate = providers.gradleProperty("lightforge.newsCandidateCode").orNull?.toInt() ?: 0
    defaultConfig.buildConfigField("int", "NEWS_CANDIDATE_CODE", newsCandidate.toString())

    buildFeatures {
        compose = true
        buildConfig = true
    }
    androidResources {
        localeFilters += listOf("en", "es", "fr", "pt", "it", "de")
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    packaging {
        resources.excludes += setOf("/META-INF/{AL2.0,LGPL2.1}")
    }
}

// The system reads a static shortcut's targetPackage without the app's resources, so a @string there never
// resolves and the launcher says the app isn't installed. Each variant gets res/xml/shortcuts.xml with its own
// applicationId written out.
@CacheableTask
abstract class GenerateLauncherShortcuts : DefaultTask() {
    @get:Input
    abstract val applicationId: Property<String>

    @get:InputFile
    @get:PathSensitive(PathSensitivity.NONE)
    abstract val template: RegularFileProperty

    @get:OutputDirectory
    abstract val outputDirectory: DirectoryProperty

    @TaskAction
    fun generate() {
        val placeholder = "\${applicationId}"
        val source = template.get().asFile.readText()
        check(placeholder in source) { "The shortcuts template does not use $placeholder" }
        val xml = outputDirectory.get().asFile.resolve("xml")
        xml.mkdirs()
        xml.resolve("shortcuts.xml").writeText(source.replace(placeholder, applicationId.get()))
    }
}

androidComponents {
    onVariants { variant ->
        val shortcuts = tasks.register<GenerateLauncherShortcuts>(
            "generate${variant.name.replaceFirstChar { it.uppercase() }}LauncherShortcuts",
        ) {
            applicationId.set(variant.applicationId)
            template.set(layout.projectDirectory.file("templates/shortcuts.xml"))
        }
        variant.sources.res?.addGeneratedSourceDirectory(shortcuts, GenerateLauncherShortcuts::outputDirectory)
    }
}

if (!allFilesAccess) {
    androidComponents {
        onVariants { variant ->
            variant.sources.manifests.addStaticManifestFile("src/allFilesAccessOff/AndroidManifest.xml")
        }
    }
}

val verbatimLicenseCopies = listOf(
    "LICENSE" to "app/src/main/assets/licenses/Lightforge-Apache-2.0.txt",
    "COPYRIGHT" to "app/src/main/assets/licenses/Lightforge-Copyright.txt",
    "core/raw/third_party/libraw/LICENSE.LGPL" to "app/src/main/assets/licenses/LibRaw-LGPL.txt",
    "core/raw/third_party/libraw/LICENSE.CDDL" to "app/src/main/assets/licenses/LibRaw-CDDL.txt",
    "core/jxl/third_party/libjxl/LICENSE" to "app/src/main/assets/licenses/libjxl-BSD-3-Clause.txt",
    "core/jxl/third_party/highway/LICENSE-BSD3" to "app/src/main/assets/licenses/Highway-BSD-3-Clause.txt",
    "core/jxl/third_party/skcms/LICENSE" to "app/src/main/assets/licenses/skcms-BSD-3-Clause.txt",
    "core/legacy-video/third_party/ffmpeg/COPYING.LGPLv2.1" to
        "app/src/main/assets/licenses/FFmpeg-LGPL-2.1.txt",
    "core/frame-interpolation/src/main/resources/META-INF/NCNN_LICENSE.txt" to
        "app/src/main/assets/licenses/ncnn-BSD-3-Clause-and-notices.txt",
    "core/frame-interpolation/src/main/resources/META-INF/RIFE_NCNN_LICENSE.txt" to
        "app/src/main/assets/licenses/rife-ncnn-vulkan-MIT.txt",
    "docs/models/licenses/SFACE_APACHE_2.0.txt" to
        "app/src/main/assets/licenses/SFace-Apache-2.0.txt",
    "feature/pdfstudio/src/main/assets/fonts/OFL.txt" to
        "app/src/main/assets/licenses/Noto-OFL-1.1.txt",
)

val verifyVerbatimLicenseCopies by tasks.registering(Exec::class) {
    group = "verification"
    description = "Verifies that license assets are byte-for-byte copies of their canonical sources."
    inputs.files(verbatimLicenseCopies.flatMap { (source, bundled) -> listOf(source, bundled) })
    // Stamp output lets Gradle skip the check when no license file changed.
    val stamp = layout.buildDirectory.file("verification/verbatim-licenses.ok")
    outputs.file(stamp)
    doLast { stamp.get().asFile.writeText("ok\n") }
    workingDir(rootProject.projectDir)
    commandLine(
        "bash",
        "-c",
        verbatimLicenseCopies.joinToString(" && ") { (source, bundled) ->
            "cmp --silent '$source' '$bundled' || { echo 'Bundled license is not a verbatim copy: $bundled' >&2; exit 1; }"
        },
    )
}

val verifyThirdPartyLicenses by tasks.registering(Exec::class) {
    group = "verification"
    description = "Verifies that the checked-in third-party license catalog matches the runtime lockfile."
    inputs.files(
        "gradle.lockfile",
        rootProject.file("tools/generate_third_party_licenses.py"),
        "src/main/assets/third_party_licenses.json",
    )
    val stamp = layout.buildDirectory.file("verification/third-party-licenses.ok")
    outputs.file(stamp)
    doLast { stamp.get().asFile.writeText("ok\n") }
    workingDir(rootProject.projectDir)
    commandLine(
        "python3",
        "tools/generate_third_party_licenses.py",
        "--lockfile",
        "app/gradle.lockfile",
        "--output",
        "app/src/main/assets/third_party_licenses.json",
        "--check",
    )
}

tasks.named("preBuild").configure {
    dependsOn(verifyVerbatimLicenseCopies)
    dependsOn(verifyThirdPartyLicenses)
}

dependencies {
    androidTestImplementation("org.maplibre.gl:android-sdk-opengl:13.6.0")
    androidTestImplementation("com.tom-roush:pdfbox-android:2.0.27.0")
    // Compile instrumented tests against the BouncyCastle family they run with, not the port's 1.72.
    constraints {
        androidTestImplementation("org.bouncycastle:bcprov-jdk15to18:1.85.2")
        androidTestImplementation("org.bouncycastle:bcpkix-jdk15to18:1.85")
        androidTestImplementation("org.bouncycastle:bcutil-jdk15to18:1.85.1")
    }
    implementation(project(":core:designsystem"))
    implementation(project(":core:navigation"))
    implementation(project(":core:model"))
    implementation(project(":core:data"))
    implementation(project(":core:database"))
    implementation(project(":core:mediastore"))
    implementation(project(":core:storage-advanced"))
    implementation(project(":core:thumbnail"))
    implementation(project(":core:ml"))
    implementation(project(":core:search"))
    implementation(project(":core:preferences"))
    implementation(project(":feature:photos"))
    implementation(project(":feature:audioplayer"))
    implementation(project(":feature:permissions"))
    implementation(project(":feature:onboarding"))
    implementation(project(":feature:collections"))
    implementation(project(":feature:album"))
    implementation(project(":feature:viewer"))
    implementation(project(":feature:cast"))
    implementation(project(":feature:details"))
    implementation(project(":feature:trash"))
    implementation(project(":feature:folders"))
    implementation(project(":feature:search"))
    implementation(project(":feature:settings"))
    implementation(project(":feature:remotealbums"))
    implementation(project(":feature:remotebackup"))
    implementation(project(":feature:scheduledbackup"))
    implementation(project(":feature:ownsync"))
    implementation(project(":feature:localsharing"))
    implementation(project(":feature:importer"))
    implementation(project(":core:remotestorage"))
    implementation(project(":core:selection"))
    implementation(project(":core:editing-image"))
    implementation(project(":core:raw"))
    implementation(project(":core:editing-video"))
    implementation(project(":core:frame-interpolation"))
    implementation(project(":core:security"))
    implementation(project(":feature:photoeditor"))
    implementation(project(":feature:objecteraser"))
    implementation(project(":feature:subjectclip"))
    implementation(project(":feature:videoeditor"))
    implementation(project(":feature:privatealbum"))
    implementation(project(":feature:motionphotos"))
    implementation(project(":feature:collage"))
    implementation(project(":feature:pdfstudio"))
    implementation(project(":feature:widget"))
    implementation(project(":feature:places"))
    implementation(project(":feature:semanticsearch"))
    implementation(project(":feature:petrecognition"))
    implementation(project(":feature:picker"))

    implementation(platform(libs.compose.bom))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.core.splashscreen)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.paging.compose)
    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.work.runtime)
    implementation(libs.kotlinx.coroutines.core)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.window)
    implementation(libs.androidx.profileinstaller)
    implementation(libs.hilt.android)
    ksp(libs.hilt.compiler)

    baselineProfile(project(":baselineprofile"))
    testImplementation(libs.junit4)
    androidTestImplementation(libs.androidx.exifinterface)
    androidTestImplementation(libs.androidx.test.ext)
    androidTestImplementation(libs.androidx.test.runner)
    androidTestImplementation(libs.androidx.uiautomator)
    androidTestImplementation(platform(libs.compose.bom))
    androidTestImplementation("androidx.compose.ui:ui-test-junit4")
    debugImplementation("androidx.compose.ui:ui-tooling")
}
