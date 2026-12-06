plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
}

val releaseKeystorePath = System.getenv("ANDROID_KEYSTORE_PATH")
val releaseStorePassword = System.getenv("ANDROID_KEYSTORE_PASSWORD")
val releaseKeyAlias = System.getenv("ANDROID_KEY_ALIAS")
val releaseKeyPassword = System.getenv("ANDROID_KEY_PASSWORD")
val hasReleaseSigning = listOf(releaseKeystorePath, releaseStorePassword, releaseKeyAlias, releaseKeyPassword).all { !it.isNullOrBlank() }

android {
    namespace = "com.superate.app"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.superate.app"
        minSdk = 28
        targetSdk = 36
        // Android requires an integer versionCode; this encodes 2.0.0.700.03 as 200070003.
        // Only the final two-digit revision increments for ordinary updates.
        versionCode = 200070004
        versionName = "2.0.0.700.04"

        // Supabase publishable keys are public client identifiers; RLS is the security boundary.
        // Public client configuration for the shared production backend. No service-role key is embedded.
        val supabaseUrl = providers.gradleProperty("SUPABASE_URL")
            .orElse("https://stzziwphennkzqhsenlo.supabase.co").get()
        val supabasePublishableKey = providers.gradleProperty("SUPABASE_PUBLISHABLE_KEY")
            .orElse("sb_publishable_SHjo5AYa0UfYNpLzjNhgkg_OvQsTG_6").get()
        buildConfigField("String", "SUPABASE_URL", "\"$supabaseUrl\"")
        buildConfigField("String", "SUPABASE_PUBLISHABLE_KEY", "\"$supabasePublishableKey\"")
        // Legacy anon JWT is a public client key required by the verify_jwt catalog Edge Function.
        val supabaseAnonKey = providers.gradleProperty("SUPABASE_ANON_KEY")
            .orElse("eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9.eyJpc3MiOiJzdXBhYmFzZSIsInJlZiI6InN0enppd3BoZW5ua3pxaHNlbmxvIiwicm9sZSI6ImFub24iLCJpYXQiOjE3OTU0NzY5NzYsImV4cCI6MjExMTA1Mjk3Nn0.TgOy7pJ2nk7YHouQWB2xSLsPUXx6Odq9U4OGy1yWbDA").get()
        buildConfigField("String", "SUPABASE_ANON_KEY", "\"$supabaseAnonKey\"")

        // Firebase public client configuration is supplied through repository variables / Gradle properties.
        // No google-services.json or service-account credential is included in the APK.
        val firebaseApiKey = providers.gradleProperty("FIREBASE_API_KEY")
            .orElse(providers.environmentVariable("FIREBASE_API_KEY")).orElse("").get()
        val firebaseAppId = providers.gradleProperty("FIREBASE_APP_ID")
            .orElse(providers.environmentVariable("FIREBASE_APP_ID")).orElse("").get()
        val firebaseProjectId = providers.gradleProperty("FIREBASE_PROJECT_ID")
            .orElse(providers.environmentVariable("FIREBASE_PROJECT_ID")).orElse("").get()
        val firebaseSenderId = providers.gradleProperty("FIREBASE_MESSAGING_SENDER_ID")
            .orElse(providers.environmentVariable("FIREBASE_MESSAGING_SENDER_ID")).orElse("").get()
        buildConfigField("String", "FIREBASE_API_KEY", "\"$firebaseApiKey\"")
        buildConfigField("String", "FIREBASE_APP_ID", "\"$firebaseAppId\"")
        buildConfigField("String", "FIREBASE_PROJECT_ID", "\"$firebaseProjectId\"")
        buildConfigField("String", "FIREBASE_MESSAGING_SENDER_ID", "\"$firebaseSenderId\"")

        ndk {
            abiFilters += listOf("arm64-v8a", "armeabi-v7a")
        }

        vectorDrawables {
            useSupportLibrary = true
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
    implementation(libs.okhttp)
    implementation(platform(libs.firebase.bom))
    implementation(libs.firebase.messaging)
    implementation(libs.androidx.lifecycle.process)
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

    implementation(platform(libs.supabase.bom))
    implementation(libs.supabase.auth)
    implementation(libs.supabase.postgrest)
    implementation(libs.ktor.client.android)

    testImplementation(libs.junit)
}

ksp {
    arg("room.schemaLocation", "$projectDir/schemas")
}
