import com.android.build.api.dsl.VariantDimension
import java.net.URI
import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("com.google.devtools.ksp")
    id("com.google.dagger.hilt.android")
    id("org.jetbrains.kotlin.plugin.serialization")
    id("org.jetbrains.kotlinx.kover")
}

// Room schema history for migration tests (docs/Spartan_Enhancements.md §1).
ksp {
    arg("room.schemaLocation", "$projectDir/schemas")
}

android {
    namespace = "com.spartan"
    compileSdk = 36

    // Secrets/config are read from local.properties (gitignored) or the environment; a key present in
    // local.properties wins, even when blank. Every build defaults to blank + mock mode, and release
    // builds ignore the provider keys, so Spartan builds and runs with NO credentials committed.
    // See .env.example.
    val localProps = Properties()
    rootProject.file("local.properties").takeIf { it.exists() }?.inputStream()?.use { localProps.load(it) }
    fun cfg(key: String, default: String = ""): String =
        localProps.getProperty(key) ?: System.getenv(key) ?: default
    fun strField(value: String) = "\"" + value.replace("\\", "\\\\").replace("\"", "\\\"") + "\""
    // Mock WHOOP, sample Calendar, no Health Connect, no credentials and a disabled Calendar callback.
    fun VariantDimension.offlineProviders() {
        buildConfigField("boolean", "USE_MOCK_WHOOP", "true")
        buildConfigField("String", "WHOOP_CLIENT_ID", strField(""))
        buildConfigField("String", "WHOOP_CLIENT_SECRET", strField(""))
        buildConfigField("boolean", "USE_MOCK_CALENDAR", "true")
        buildConfigField("boolean", "USE_HEALTH_CONNECT", "false")
        buildConfigField("String", "GOOGLE_OAUTH_CLIENT_ID", strField(""))
        buildConfigField("String", "GOOGLE_OAUTH_REDIRECT_URI", strField(""))
        manifestPlaceholders["calendarRedirectHost"] = "google"
        manifestPlaceholders["calendarRedirectEnabled"] = false
        manifestPlaceholders["calendarRedirectAction"] = "com.spartan.DISABLED"
    }

    defaultConfig {
        applicationId = "com.spartan"
        minSdk = 26
        targetSdk = 36
        versionCode = 2
        versionName = "1.1.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        // Test manifest merging still resolves AppAuth's library placeholder before removal.
        manifestPlaceholders["appAuthRedirectScheme"] = "com.spartan.oauth"
        buildConfigField("String", "SPARTAN_PRIVACY_POLICY_URL", strField(cfg("SPARTAN_PRIVACY_POLICY_URL")))
        // Feature flags start offline. Only an explicitly configured debug build below opts in.
        offlineProviders()
    }

    buildFeatures {
        buildConfig = true
    }

    val clientId = cfg("WHOOP_CLIENT_ID").trim()
    val secret = cfg("WHOOP_CLIENT_SECRET").trim()
    // A typo, sample placeholder or incomplete configuration must stay offline.
    val personalWhoop = cfg("SPARTAN_USE_MOCK_WHOOP") == "false" && cfg("SPARTAN_USE_HEALTH_CONNECT") != "true" &&
        clientId.isNotEmpty() && clientId.all { it in '!'..'~' } && clientId != "your_whoop_client_id" &&
        secret.isNotEmpty() && secret.all { it in '!'..'~' } && secret != "your_whoop_client_secret"
    // Calendar needs exactly "false", a usable client ID and a com.spartan.oauth callback other
    // than WHOOP's. Anything less keeps the copy, client and callback on the sample calendar.
    val calendarClientId = cfg("GOOGLE_OAUTH_CLIENT_ID").trim()
    val calendarRedirect = cfg("GOOGLE_OAUTH_REDIRECT_URI", "com.spartan.oauth://google")
    val calendarHost = runCatching { URI(calendarRedirect) }.getOrNull()
        ?.takeIf { it.scheme == "com.spartan.oauth" }?.host.orEmpty()
    val devCalendar = cfg("SPARTAN_USE_MOCK_CALENDAR") == "false" && calendarHost.isNotEmpty() && calendarHost != "whoop" &&
        calendarClientId.isNotEmpty() && calendarClientId.all { it in '!'..'~' } &&
        calendarClientId != "your_google_oauth_client_id.apps.googleusercontent.com"
    // Health Connect as a WHOOP alternative is debug-only and needs exactly "true". Release pins it
    // off in offlineProviders(); shipping it also needs manifest health permissions, the Play
    // Health-apps declaration and a reviewed release build-type change (see HealthConnectSource and
    // docs/Spartan_Enhancements.md §3).
    val healthConnect = cfg("SPARTAN_USE_HEALTH_CONNECT") == "true"

    buildTypes {
        debug {
            if (personalWhoop) {
                buildConfigField("boolean", "USE_MOCK_WHOOP", "false")
                buildConfigField("String", "WHOOP_CLIENT_ID", strField(clientId))
                buildConfigField("String", "WHOOP_CLIENT_SECRET", strField(secret))
            }
            if (devCalendar) {
                buildConfigField("boolean", "USE_MOCK_CALENDAR", "false")
                buildConfigField("String", "GOOGLE_OAUTH_CLIENT_ID", strField(calendarClientId))
                buildConfigField("String", "GOOGLE_OAUTH_REDIRECT_URI", strField(calendarRedirect))
                // The receiver checks the complete callback and the pending request. Only advertise
                // the provider host for which this build can initiate authorization.
                manifestPlaceholders["calendarRedirectHost"] = calendarHost
                manifestPlaceholders["calendarRedirectEnabled"] = true
                manifestPlaceholders["calendarRedirectAction"] = "android.intent.action.VIEW"
            }
            if (healthConnect) buildConfigField("boolean", "USE_HEALTH_CONNECT", "true")
        }
        release {
            // Whatever local.properties or the environment say: sample WHOOP and Calendar data,
            // no Health Connect, no provider credentials and no exported provider callback.
            offlineProviders()
            // Play-ready: shrink + obfuscate. Signing is configured locally per
            // docs/RELEASE_CHECKLIST.md (never committed); unsigned artifacts still build.
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    testOptions {
        unitTests {
            // Robolectric: run Android-dependent unit tests (WorkManager, DataStore) on the JVM.
            isIncludeAndroidResources = true
        }
    }

    sourceSets {
        // A disabled build has no WHOOP entry point, even via an explicit intent.
        if (personalWhoop) {
            getByName("debug").manifest.srcFile("src/personalDebug/AndroidManifest.xml")
        }
        // Expose committed Room schema history to the instrumentation migration test.
        getByName("androidTest").assets.srcDir("$projectDir/schemas")
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

// Coverage gate on the pure domain rules, the product's core (not the I/O-orchestrating usecase).
// Kover 0.8 forbids per-rule filters, so a "domain" variant scopes the check (`koverVerifyDomain`);
// total reports still cover the whole app.
kover {
    currentProject { createVariant("domain") { add("debug") } }
    reports {
        variant("domain") {
            filters { includes { packages("com.spartan.domain.engine", "com.spartan.domain.eval", "com.spartan.domain.model") } }
            verify { rule { minBound(95) } }
        }
    }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2024.12.01")
    implementation(composeBom)
    androidTestImplementation(composeBom)

    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.compose.material3:material3")
    // Adaptive navigation (bar on compact, rail from 600dp) and window size classes for Today's
    // supporting pane; both BOM-managed (nav-suite 1.3.1, adaptive 1.0.0 in compose-bom 2024.12.01).
    implementation("androidx.compose.material3:material3-adaptive-navigation-suite")
    implementation("androidx.compose.material3.adaptive:adaptive")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.exifinterface:exifinterface:1.3.7") // private profile photo orientation
    implementation("androidx.core:core-splashscreen:1.0.1")
    implementation("androidx.datastore:datastore-preferences:1.1.1")
    implementation("androidx.hilt:hilt-navigation-compose:1.2.0")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    implementation("androidx.navigation:navigation-compose:2.8.5")
    implementation("androidx.room:room-ktx:2.6.1")
    implementation("androidx.work:work-runtime-ktx:2.10.0")
    // Await WorkManager's ListenableFuture when re-anchoring the next local morning.
    implementation("androidx.concurrent:concurrent-futures-ktx:1.1.0")
    // Already on the runtime path. Guava substitutes an empty listenablefuture module.
    compileOnly("com.google.guava:guava:31.1-android")
    implementation("com.google.dagger:hilt-android:2.52")
    implementation("androidx.hilt:hilt-work:1.2.0") // @HiltWorker for DailyPlanRefreshWorker
    implementation("com.google.android.play:review-ktx:2.0.2") // in-app review prompt
    implementation("androidx.health.connect:connect-client:1.1.0") // HC adapter (debug-only flag, off in release)
    implementation("androidx.glance:glance-appwidget:1.1.1") // home-screen "next activity" widget
    // One-shot state-change animations (res/raw: completion_morph, morning_reveal). 6.6.2 is the
    // Dec 2024 release, matching compose-bom 2024.12.01; it only floors Compose at BOM 2024.02.01.
    implementation("com.airbnb.android:lottie-compose:6.6.2")

    // Phase 2 — real integrations. Off in release; only an explicitly configured debug build uses them.
    implementation("androidx.security:security-crypto:1.1.0") // Keystore-backed EncryptedSharedPreferences
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.7.3")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("com.squareup.retrofit2:retrofit:2.11.0")
    implementation("com.squareup.retrofit2:converter-kotlinx-serialization:2.11.0")
    implementation("net.openid:appauth:0.11.1") // OAuth 2.0 authorization-code + PKCE

    ksp("androidx.room:room-compiler:2.6.1")
    ksp("com.google.dagger:hilt-android-compiler:2.52")
    ksp("androidx.hilt:hilt-compiler:1.2.0")

    debugImplementation("androidx.compose.ui:ui-tooling")
    debugImplementation("androidx.compose.ui:ui-test-manifest")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.9.0")
    // JVM-run Android tests (no emulator): WorkManager, DataStore, notification logic.
    testImplementation("org.robolectric:robolectric:4.14.1")
    testImplementation("androidx.test:core-ktx:1.6.1")
    testImplementation("androidx.work:work-testing:2.10.0")
    // Robolectric Compose tests (Lottie one-shot + reduce-motion). ComponentActivity comes from the
    // debug-only ui-test-manifest; LottieMomentsTest registers it itself for release-variant runs.
    testImplementation(composeBom)
    testImplementation("androidx.compose.ui:ui-test-junit4")

    // Instrumentation (device/emulator; compiled in CI, run in the emulator job).
    androidTestImplementation("androidx.test.ext:junit:1.3.0")
    androidTestImplementation("androidx.test:runner:1.7.0")
    // Espresso 3.7+: earlier releases reflect on InputManager.getInstance(), which no longer
    // exists on Android 16+/API 36+, so every Compose UI test died in Espresso.onIdle().
    androidTestImplementation("androidx.test.espresso:espresso-core:3.7.0")
    androidTestImplementation("androidx.room:room-testing:2.6.1")
    androidTestImplementation("androidx.compose.ui:ui-test-junit4")
}
