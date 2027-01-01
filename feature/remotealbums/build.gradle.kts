plugins {
    alias(libs.plugins.android.library)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "com.librestatic.lightforge.feature.remotealbums"
    compileSdk = 37

    defaultConfig {
        minSdk = 30
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }
    buildTypes {
        create("benchmark") { initWith(getByName("release")) }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures { compose = true }
    // RemotePictureReadAgainTest runs a composition on the JVM, where the Android methods Compose calls are stubs.
    testOptions.unitTests.isReturnDefaultValues = true
}

dependencies {
    implementation(project(":core:remotestorage"))
    implementation(project(":core:designsystem"))
    implementation(project(":core:model"))
    implementation(project(":core:thumbnail"))
    // "All files" is the Photos timeline over a server.
    implementation(project(":feature:photos"))
    implementation(project(":feature:folders"))
    implementation(libs.androidx.paging.compose)
    implementation(libs.kotlinx.coroutines.core)
    implementation(platform(libs.compose.bom))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.exifinterface)
    testImplementation(libs.junit4)
    testImplementation(project(":core:preferences"))
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation("org.json:json:20240303")
}
