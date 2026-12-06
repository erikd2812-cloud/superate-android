plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
}

val releaseKeystorePath = System.getenv("ANDROID_KEYSTORE_PATH")
val releaseStorePassword = System.getenv("ANDROID_KEYSTORE_PASSWORD")
val releaseKeyAlias = System.getenv("ANDROID_KEY_ALIAS")
val releaseKeyPassword = System.getenv("ANDROID_KEY_PASSWORD")
val hasReleaseSigning = listOf(releaseKeystorePath, releaseStorePassword, releaseKeyAlias, releaseKeyPassword).all { !it.isNullOrBlank() }
val devSupabaseUrl = "https://fhmnovnowavuzcieulkq.supabase.co"
val devSupabaseAnonKey = "eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9.eyJpc3MiOiJzdXBhYmFzZSIsInJlZiI6ImZobW5vdm5vd2F2dXpjaWV1bGtxIiwicm9sZSI6ImFub24iLCJpYXQiOjE3OTU5OTc2MjgsImV4cCI6MjExMTU3MzYyOH0.49dS3lOdD_GoVR7KiKDhKdORSMVMfoQ12goOZk0AxAI"
val officialSupabaseUrl = "https://stzziwphennkzqhsenlo.supabase.co"
// Public legacy anon key; it is designed to be shipped in client applications.
val officialSupabaseAnonKey = providers.gradleProperty("SUPABASE_OFFICIAL_ANON_KEY")
    .orElse(providers.environmentVariable("SUPABASE_OFFICIAL_ANON_KEY"))
    .getOrElse("eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9.eyJpc3MiOiJzdXBhYmFzZSIsInJlZiI6InN0enppd3BoZW5ua3pxaHNlbmxvIiwicm9sZSI6ImFub24iLCJpYXQiOjE3OTU0NzY5NzYsImV4cCI6MjExMTA1Mjk3Nn0.TgOy7pJ2nk7YHouQWB2xSLsPUXx6Odq9U4OGy1yWbDA")
val firebaseApiKey = providers.gradleProperty("FIREBASE_API_KEY").orElse(providers.environmentVariable("FIREBASE_API_KEY")).getOrElse("")
val firebaseAppId = providers.gradleProperty("FIREBASE_APP_ID").orElse(providers.environmentVariable("FIREBASE_APP_ID")).getOrElse("")
val firebaseDebugAppId = providers.gradleProperty("FIREBASE_DEBUG_APP_ID").orElse(providers.environmentVariable("FIREBASE_DEBUG_APP_ID")).getOrElse("")
val firebaseProjectId = providers.gradleProperty("FIREBASE_PROJECT_ID").orElse(providers.environmentVariable("FIREBASE_PROJECT_ID")).getOrElse("")
val firebaseSenderId = providers.gradleProperty("FIREBASE_MESSAGING_SENDER_ID").orElse(providers.environmentVariable("FIREBASE_MESSAGING_SENDER_ID")).getOrElse("")
fun buildConfigString(value: String) = "\"" + value.replace("\\", "").replace("\"", "") + "\""

android {
    namespace = "com.superate.app"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.superate.app"
        minSdk = 28
        targetSdk = 36
        // Android requires an integer versionCode; this encodes 2.0.0.700.05 as 200070005.
        // Only the final two-digit revision increments for ordinary updates.
        versionCode = 200070005
        versionName = "2.0.0.700.05"

        buildConfigField("String", "FIREBASE_API_KEY", buildConfigString(firebaseApiKey))
        buildConfigField("String", "FIREBASE_APP_ID", buildConfigString(firebaseAppId))
        buildConfigField("String", "FIREBASE_DEBUG_APP_ID", buildConfigString(firebaseDebugAppId))
        buildConfigField("String", "FIREBASE_PROJECT_ID", buildConfigString(firebaseProjectId))
        buildConfigField("String", "FIREBASE_MESSAGING_SENDER_ID", buildConfigString(firebaseSenderId))

        ndk {
            abiFilters += listOf("arm64-v8a", "armeabi-v7a")
        }

        vectorDrawables {
            useSupportLibrary = true
        }
    }

    flavorDimensions += "backend"
    productFlavors {
        create("development") {
            dimension = "backend"
            buildConfigField("String", "SUPABASE_URL", buildConfigString(devSupabaseUrl))
            buildConfigField("String", "SUPABASE_ANON_KEY", buildConfigString(devSupabaseAnonKey))
            buildConfigField("String", "SUPABASE_TARGET", "\"development\"")
        }
        create("production") {
            dimension = "backend"
            buildConfigField("String", "SUPABASE_URL", buildConfigString(officialSupabaseUrl))
            buildConfigField("String", "SUPABASE_ANON_KEY", buildConfigString(officialSupabaseAnonKey))
            buildConfigField("String", "SUPABASE_TARGET", "\"production\"")
        }
    }

    tasks.configureEach {
        if (name.contains("Production", ignoreCase = true) &&
            (name.startsWith("assemble", ignoreCase = true) || name.startsWith("bundle", ignoreCase = true))) {
            doFirst {
                check(officialSupabaseAnonKey.isNotBlank()) {
                    "SUPABASE_OFFICIAL_ANON_KEY is required to build a production variant."
                }
            }
        }
    }

    signingConfigs {
        if (hasReleaseSigning) {
            create("release") {
                storeFile = file(releaseKeystorePath!!)
                storePassword = releaseStorePassword
                keyAlias = releaseKeyAlias
                keyPassword = releaseKeyPassword
            }
        }
    }

    buildTypes {
        debug {
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
        }
        release {
            if (hasReleaseSigning) signingConfig = signingConfigs.getByName("release")
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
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
        buildConfig = true
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
}

dependencies {
    implementation(platform("com.google.firebase:firebase-bom:35.2.0"))
    implementation("com.google.firebase:firebase-messaging")
    implementation(libs.okhttp)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.viewmodel.compose)

    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.compose.material3)

    debugImplementation(libs.androidx.compose.ui.tooling)

    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    implementation(libs.androidx.sqlite.ktx)
    implementation(libs.sqlcipher.android)
    ksp(libs.androidx.room.compiler)

    testImplementation(libs.junit)
}

ksp {
    arg("room.schemaLocation", "$projectDir/schemas")
}

// Room exports one schema file shared by all backend flavors. Serialize KSP
// variants so they cannot read/write that JSON at the same time.
tasks.matching { it.name.startsWith("kspProduction") }.configureEach {
    mustRunAfter("kspDevelopmentDebugKotlin", "kspDevelopmentReleaseKotlin")
}
