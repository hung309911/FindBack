import groovy.json.JsonSlurper
import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
    id("com.google.devtools.ksp")
    id("com.google.dagger.hilt.android")
}

val localProps = Properties().apply {
    rootProject.file("local.properties")
        .takeIf { it.exists() }
        ?.inputStream()
        ?.use { load(it) }
}
val mapsConfig = Properties().apply {
    rootProject.file("config/maps.properties")
        .takeIf { it.exists() }
        ?.inputStream()
        ?.use { load(it) }
}
val supabaseConfig = Properties().apply {
    rootProject.file("config/supabase.properties")
        .takeIf { it.exists() }
        ?.inputStream()
        ?.use { load(it) }
}

val supabaseEnabled = providers.gradleProperty("findback.supabase").orNull == "true"
val messagingConfig = file("google-services.json")
    .takeIf { it.exists() }
    ?.let { JsonSlurper().parse(it) as Map<*, *> }
val messagingProject = messagingConfig?.get("project_info") as? Map<*, *>
val messagingClient = (messagingConfig?.get("client") as? List<*>)
    ?.mapNotNull { it as? Map<*, *> }
    ?.firstOrNull { client ->
        val info = client["client_info"] as? Map<*, *>
        val androidInfo = info?.get("android_client_info") as? Map<*, *>
        androidInfo?.get("package_name") == "com.findback.app"
    }
val messagingInfo = messagingClient?.get("client_info") as? Map<*, *>
val messagingKey = ((messagingClient?.get("api_key") as? List<*>)
    ?.firstOrNull() as? Map<*, *>)
    ?.get("current_key")
    ?.toString()
    .orEmpty()
val pushEnabled = supabaseEnabled &&
    providers.gradleProperty("findback.push").orNull == "true" &&
    messagingInfo != null &&
    messagingKey.isNotBlank()

fun quoted(value: Any?): String =
    "\"" + value?.toString().orEmpty().replace("\\", "\\\\").replace("\"", "\\\"") + "\""

val trackKey = localProps.getProperty(
    "TRACKASIA_API_KEY",
    mapsConfig.getProperty("TRACKASIA_API_KEY", ""),
)

android {
    namespace = "com.findback.app"
    compileSdk = 37

    defaultConfig {
        applicationId = "com.findback.app"
        minSdk = 26
        targetSdk = 37
        versionCode = 10
        versionName = "2.0.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"

        buildConfigField("boolean", "SUPABASE_ENABLED", supabaseEnabled.toString())
        buildConfigField("boolean", "FCM_ENABLED", pushEnabled.toString())
        buildConfigField("String", "FCM_PROJECT_ID", quoted(messagingProject?.get("project_id")))
        buildConfigField("String", "FCM_SENDER_ID", quoted(messagingProject?.get("project_number")))
        buildConfigField("String", "FCM_APP_ID", quoted(messagingInfo?.get("mobilesdk_app_id")))
        buildConfigField("String", "FCM_API_KEY", quoted(messagingKey))
        buildConfigField(
            "String",
            "SUPABASE_URL",
            quoted(localProps.getProperty("SUPABASE_URL", supabaseConfig.getProperty("SUPABASE_URL", ""))),
        )
        buildConfigField(
            "String",
            "SUPABASE_PUBLISHABLE_KEY",
            quoted(
                localProps.getProperty(
                    "SUPABASE_PUBLISHABLE_KEY",
                    supabaseConfig.getProperty("SUPABASE_PUBLISHABLE_KEY", ""),
                ),
            ),
        )
        buildConfigField("boolean", "MAPS_ENABLED", trackKey.isNotBlank().toString())
        buildConfigField("String", "TRACKASIA_API_KEY", quoted(trackKey))
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
        buildConfig = true
        resValues = true
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
        }
    }

    packaging {
        resources.excludes += "/META-INF/{AL2.0,LGPL2.1}"
    }

    testOptions {
        unitTests.isIncludeAndroidResources = true
        unitTests.isReturnDefaultValues = true
        unitTests.all { test ->
            test.maxHeapSize = "1400m"
            test.systemProperty(
                "robolectric.dependency.repo.url",
                "https://repo.maven.apache.org/maven2",
            )
            listOf("http.proxyHost", "http.proxyPort", "https.proxyHost", "https.proxyPort").forEach { key ->
                System.getProperty(key)?.let { value -> test.systemProperty(key, value) }
            }
        }
    }
}

ksp {
    arg("room.schemaLocation", "$projectDir/schemas")
}

dependencies {
    implementation(project(":core"))
    implementation(platform("androidx.compose:compose-bom:2025.10.01"))
    implementation("androidx.core:core-ktx:1.17.0")
    implementation("androidx.activity:activity-compose:1.11.0")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.navigation:navigation-compose:2.9.5")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.9.4")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.9.4")
    implementation("androidx.hilt:hilt-navigation-compose:1.3.0")
    implementation("com.google.dagger:hilt-android:2.59.2")
    ksp("com.google.dagger:hilt-compiler:2.59.2")
    implementation("androidx.room:room-runtime:2.8.3")
    implementation("androidx.room:room-ktx:2.8.3")
    ksp("androidx.room:room-compiler:2.8.3")
    implementation("androidx.datastore:datastore-preferences:1.1.7")
    implementation("androidx.work:work-runtime-ktx:2.10.5")
    implementation("androidx.exifinterface:exifinterface:1.4.1")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-play-services:1.10.2")
    implementation("io.coil-kt:coil-compose:2.7.0")
    implementation("com.google.code.gson:gson:2.13.2")
    implementation("com.google.zxing:core:3.5.3")

    // TrackAsia Map SDK (using published gestures artifact)
    implementation("io.github.track-asia:android-sdk:2.0.3") {
        exclude(group = "io.github.track-asia", module = "trackasia-android-gestures")
    }
    implementation("io.github.track-asia:trackasia-android-gestures:2.0.2")
    implementation("com.google.android.gms:play-services-location:21.3.0")

    // FCM Push transport only (backend & auth powered by Supabase)
    implementation(platform("com.google.firebase:firebase-bom:34.4.0"))
    implementation("com.google.firebase:firebase-messaging")

    implementation("androidx.credentials:credentials:1.5.0")
    implementation("androidx.credentials:credentials-play-services-auth:1.5.0")
    implementation("com.google.android.libraries.identity.googleid:googleid:1.1.1")

    debugImplementation("androidx.compose.ui:ui-tooling")
    debugImplementation("androidx.compose.ui:ui-test-manifest")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.robolectric:robolectric:4.16.1")
    testImplementation("androidx.work:work-testing:2.10.5")
    testImplementation("androidx.compose.ui:ui-test-junit4")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.10.2")

    androidTestImplementation(platform("androidx.compose:compose-bom:2025.10.01"))
    androidTestImplementation("androidx.compose.ui:ui-test-junit4")
    androidTestImplementation("androidx.test.ext:junit:1.3.0")
}
