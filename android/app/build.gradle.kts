plugins {
    alias(libs.plugins.android.application)
    id("com.google.devtools.ksp")
}

android {
    namespace = "com.example.chronovaultwms"
    compileSdk = 36
    buildFeatures {
        viewBinding = true
    }

    defaultConfig {
        applicationId = "com.example.chronovaultwms"
        minSdk = 26
        targetSdk = 36
        versionCode = 1
        versionName = "1.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }

    lint {
        // Toolchain & library versions are intentionally pinned to match KSP 2.3.6 and verified tests.
        disable += setOf(
            "GradleDependency",
            "NewerVersionAvailable",
            "AndroidGradlePluginVersion",
            "OldTargetApi"
        )
    }
}

dependencies {
    implementation(libs.androidx.activity.ktx)
    implementation(libs.androidx.appcompat)
    implementation(libs.androidx.constraintlayout)
    implementation(libs.androidx.core.ktx)
    implementation(libs.material)
    implementation(libs.play.services.code.scanner)
    testImplementation(libs.junit)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(libs.androidx.junit)
    // --- 1. JETPACK NAVIGATION (Điều hướng màn hình) ---
    implementation(libs.androidx.navigation.fragment.ktx)
    implementation(libs.androidx.navigation.ui.ktx)

    // --- 2. ROOM DATABASE (Lưu trữ CSDL Offline SQLite) ---
    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    // Sử dụng KSP chuẩn cho Room Database trong Android hiện đại:
    ksp(libs.androidx.room.compiler)

    // --- 3. PURE TCP SOCKET CLIENT & GSON SERIALIZER (Thuần java.net.Socket, không dùng HTTP/Retrofit/OkHttp) ---
    implementation(libs.gson)

    // --- 4. COROUTINES & LIFECYCLE (Xử lý đa luồng & MVVM ViewModel) ---
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.androidx.lifecycle.viewmodel.ktx)
    implementation(libs.androidx.lifecycle.livedata.ktx)
    implementation(libs.androidx.recyclerview)

    // --- 5. BẢO MẬT LƯU TRỮ (Lưu Token đăng nhập mã hóa) ---
    implementation(libs.androidx.security.crypto)

}
