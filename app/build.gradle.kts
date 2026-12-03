plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
}

android {
    namespace = "com.superate.app"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.superate.app"
        minSdk = 28
        targetSdk = 36
        // Android requires an integer versionCode; this encodes 2.0.0.700.03 as 200070003.
        // Only the final two-digit revision increments for ordinary updates.
        versionCode = 200070003
        versionName = "2.0.0.700.03"

        // Supabase publishable keys are public client identifiers; RLS is the security boundary.
        // The default is the isolated development project. A Gradle override may only target that same URL.
        val supabaseUrl = providers.gradleProperty("SUPABASE_URL")
            .orElse("https://fhmnovnowavuzcieulkq.supabase.co").get()
        val supabasePublishableKey = providers.gradleProperty("SUPABASE_PUBLISHABLE_KEY")
            .orElse("sb_publishable_SWbSu8YbHONXRCU09lgPtg_LsDGvdtK").get()
        buildConfigField("String", "SUPABASE_URL", "\"$supabaseUrl\"")
        buildConfigField("String", "SUPABASE_PUBLISHABLE_KEY", "\"$supabasePublishableKey\"")
        // Legacy anon JWT is a public client key required by the verify_jwt catalog Edge Function.
        val supabaseAnonKey = providers.gradleProperty("SUPABASE_ANON_KEY")
            .orElse("eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9.eyJpc3MiOiJzdXBhYmFzZSIsInJlZiI6ImZobW5vdm5vd2F2dXpjaWV1bGtxIiwicm9sZSI6ImFub24iLCJpYXQiOjE3OTU5OTc2MjgsImV4cCI6MjExMTU3MzYyOH0.49dS3lOdD_GoVR7KiKDhKdORSMVMfoQ12goOZk0AxAI").get()
        buildConfigField("String", "SUPABASE_ANON_KEY", "\"$supabaseAnonKey\"")

        ndk {
            abiFilters += listOf("arm64-v8a", "armeabi-v7a")
        }

        vectorDrawables {
            useSupportLibrary = true
        }
    }

    buildTypes {
        debug {
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
        }
        release {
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
