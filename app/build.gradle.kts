plugins {
    alias(libs.plugins.android.application)
    id("com.google.gms.google-services")
}

android {
    namespace = "com.example.treeguardum"
    compileSdk {
        version = release(37)
    }

    defaultConfig {
        applicationId = "com.example.treeguardum"
        minSdk = 24
        targetSdk = 37
        versionCode = 1
        versionName = "1.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    buildFeatures {
        buildConfig = true
    }

    val apiBaseUrlOverride = providers.gradleProperty("treeguardApiBaseUrl").orNull

    buildTypes {
        debug {
            val debugUrl = apiBaseUrlOverride ?: "http://127.0.0.1:8786/v1"
            buildConfigField("String", "API_BASE_URL", "\"${debugUrl.replace("\"", "\\\"")}\"")
        }
        release {
            val releaseUrl = apiBaseUrlOverride ?: "https://brxyvvvuoirrrjodsead.supabase.co/functions/v1/treeguard/v1"
            buildConfigField("String", "API_BASE_URL", "\"${releaseUrl.replace("\"", "\\\"")}\"")
            // Partial Kotlin repackaging breaks WorkManager startup on API 37.
            optimization { enable = false }
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
}

dependencies {
    implementation("org.maplibre.gl:android-sdk:11.13.1")
    debugImplementation("com.microsoft.onnxruntime:onnxruntime-android:1.22.0")
    implementation("androidx.room:room-runtime:2.7.2")
    annotationProcessor("androidx.room:room-compiler:2.7.2")
    implementation("androidx.work:work-runtime:2.10.2")
    implementation("androidx.exifinterface:exifinterface:1.4.1")
    implementation(libs.activity.ktx)
    implementation(libs.appcompat)
    implementation(libs.constraintlayout)
    implementation(libs.material)
    implementation(libs.okhttp)
    implementation(libs.gson)
    implementation(libs.recyclerview)
    implementation(libs.swiperefreshlayout)
    implementation(libs.fragment)
    implementation(libs.lifecycle.viewmodel)
    implementation(libs.lifecycle.livedata)
    implementation(platform("com.google.firebase:firebase-bom:35.3.0"))
    implementation("com.google.firebase:firebase-auth")
    implementation("com.google.firebase:firebase-messaging")
    testImplementation(libs.junit)
    androidTestImplementation(libs.espresso.core)
    androidTestImplementation(libs.ext.junit)
}
