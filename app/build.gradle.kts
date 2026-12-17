import org.gradle.api.tasks.testing.Test
import org.gradle.api.tasks.testing.logging.TestExceptionFormat

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

val liveSmoke = providers.gradleProperty("liveSmoke").map(String::toBooleanStrict).orElse(false)
val fixtureOnly = providers.gradleProperty("fixtureOnly").map(String::toBooleanStrict).orElse(false)
val chartDiagnostics = providers.gradleProperty("chartDiagnostics").map(String::toBooleanStrict).orElse(false)
val buildVersionCode = providers.gradleProperty("buildVersionCode").map(String::toInt).orElse(45)
val buildVersionName = providers.gradleProperty("buildVersionName").orElse("0.8.10-beta.1")
val robolectricRuntime by configurations.creating {
    isCanBeConsumed = false
    isTransitive = false
}

android {
    namespace = "com.alphasync.android"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.alphasync.android"
        minSdk = 26
        targetSdk = 35
        versionCode = buildVersionCode.get()
        versionName = buildVersionName.get()
        buildConfigField("boolean", "FIXTURE_ONLY", fixtureOnly.get().toString())
        buildConfigField("boolean", "CHART_DIAGNOSTICS", chartDiagnostics.get().toString())
    }

    buildFeatures {
        buildConfig = true
        compose = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    sourceSets.getByName("test").resources.srcDir("src/main/assets")
    testOptions.unitTests.isIncludeAndroidResources = true
}

kotlin {
    jvmToolchain(17)
}

tasks.withType<Test>().configureEach {
    inputs.files(robolectricRuntime)
    systemProperty("robolectric.offline", "true")
    systemProperty("alphasync.liveSmoke", liveSmoke.get().toString())
    if (liveSmoke.get()) testLogging.events("passed", "failed")
    doFirst {
        systemProperty("robolectric.dependency.dir", robolectricRuntime.singleFile.parent)
    }
    testLogging.exceptionFormat = TestExceptionFormat.FULL
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2025.04.01"))
    implementation("androidx.activity:activity-compose:1.10.1")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.ui:ui")
    implementation("com.caverock:androidsvg-aar:1.4")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")
    debugImplementation("androidx.compose.ui:ui-test-manifest")

    testImplementation("androidx.compose.ui:ui-test-junit4")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
    testImplementation("org.robolectric:robolectric:4.14.1")
    robolectricRuntime("org.robolectric:android-all-instrumented:15-robolectric-12650502-i7")
}
