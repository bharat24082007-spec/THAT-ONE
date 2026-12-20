plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}

val stagingOrigin = providers.gradleProperty("thatOneStagingOrigin").orElse("").get()
val oidcIssuer = providers.gradleProperty("thatOneOidcIssuer").orElse("").get()
val oidcClientId = providers.gradleProperty("thatOneOidcClientId").orElse("").get()
val oidcAudience = providers.gradleProperty("thatOneOidcAudience").orElse("").get()
val oidcAudienceParameter = providers.gradleProperty("thatOneOidcAudienceParameter").orElse("audience").get()
val isolatedDebug = providers.gradleProperty("thatOneIsolatedDebug").orNull == "true"
val abiSplits = providers.gradleProperty("thatOneAbiSplits").orNull == "true"
val rehearsal = providers.gradleProperty("thatOneRehearsal").orNull == "true"
val hostName = Regex("[A-Za-z0-9-]+(?:\\.[A-Za-z0-9-]+)+")
val loopback = Regex("(?i)(localhost(?:\\..*)?|.*\\.localhost|127(?:\\..*)?)")
val appLinkHost = if (stagingOrigin.isEmpty()) {
    require(listOf(oidcIssuer, oidcClientId, oidcAudience).all { it.isEmpty() })
    "staging.invalid"
} else {
    val origin = uri(stagingOrigin)
    val issuer = uri(oidcIssuer)
    require(origin.scheme == "https" && origin.host != null && origin.rawUserInfo == null &&
        origin.rawPath.isEmpty() && origin.rawQuery == null && origin.rawFragment == null)
    require(issuer.scheme == "https" && issuer.host != null && issuer.rawUserInfo == null &&
        issuer.rawQuery == null && issuer.rawFragment == null && oidcClientId.isNotBlank() &&
        oidcAudience.isNotBlank())
    if (rehearsal) {
        require(origin.host == "localhost" && issuer.host == "localhost")
    } else {
        require(listOf(origin.host, issuer.host).all { it.matches(hostName) && !it.matches(loopback) })
        require(origin.port in setOf(-1, 443)) { "Hosted App Links require the standard HTTPS port." }
    }
    origin.host
}
require(oidcAudienceParameter in setOf("audience", "resource"))

androidComponents {
    beforeVariants(selector().withBuildType("release")) { variant ->
        // A fixture invocation cannot produce a release, even when building multiple variants.
        if (rehearsal) variant.enable = false
    }
}

android {
    namespace = "com.thatone.app"
    compileSdk = 37
    defaultConfig {
        applicationId = "com.thatone.app"
        minSdk = 24
        targetSdk = 36
        versionCode = 8
        versionName = "0.7.0-dev"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        manifestPlaceholders["appAuthRedirectScheme"] = "https"
        manifestPlaceholders["thatOneAppLinkHost"] = appLinkHost
        manifestPlaceholders["thatOneFixtureRedirectScheme"] = "that-one-fixture-disabled"
        buildConfigField("boolean", "REHEARSAL", rehearsal.toString())
        buildConfigField("String", "STAGING_ORIGIN", groovy.json.JsonOutput.toJson(stagingOrigin))
        buildConfigField("String", "OIDC_ISSUER", groovy.json.JsonOutput.toJson(oidcIssuer))
        buildConfigField("String", "OIDC_CLIENT_ID", groovy.json.JsonOutput.toJson(oidcClientId))
        buildConfigField("String", "OIDC_AUDIENCE", groovy.json.JsonOutput.toJson(oidcAudience))
        buildConfigField("String", "OIDC_AUDIENCE_PARAMETER", groovy.json.JsonOutput.toJson(oidcAudienceParameter))
    }
    if (abiSplits) {
        splits {
            abi {
                isEnable = true
                reset()
                include("arm64-v8a", "armeabi-v7a", "x86", "x86_64")
                isUniversalApk = true
            }
        }
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    if (rehearsal) {
        sourceSets.getByName("debug") {
            manifest.srcFile("src/rehearsal/AndroidManifest.xml")
            res.directories.add("src/rehearsal/res")
        }
    }
    buildTypes.getByName("debug") {
        if (isolatedDebug) applicationIdSuffix = ".rehearsal"
        if (appLinkHost == "localhost") {
            manifestPlaceholders["thatOneFixtureRedirectScheme"] =
                if (isolatedDebug) "com.thatone.app.rehearsal" else "com.thatone.app"
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    implementation(project(":vision"))
    implementation(platform("androidx.compose:compose-bom:2026.03.01"))
    implementation("androidx.activity:activity-compose:1.13.0")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.core:core-ktx:1.18.0")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.10.0")
    implementation("androidx.lifecycle:lifecycle-viewmodel-ktx:2.10.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")
    implementation("androidx.exifinterface:exifinterface:1.4.2")
    implementation("net.openid:appauth:0.11.1")
    implementation("com.squareup.okhttp3:okhttp:5.3.2")

    val cameraX = "1.5.3"
    implementation("androidx.camera:camera-camera2:$cameraX")
    implementation("androidx.camera:camera-lifecycle:$cameraX")
    implementation("androidx.camera:camera-view:$cameraX")

    testImplementation("junit:junit:4.13.2")
    androidTestImplementation("androidx.test:core:1.7.0")
    androidTestImplementation("androidx.test:runner:1.7.0")
    androidTestImplementation("androidx.test.ext:junit:1.3.0")
}
