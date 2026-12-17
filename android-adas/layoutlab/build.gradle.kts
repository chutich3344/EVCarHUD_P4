plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

// Layout Lab V1 (#43): app RIÊNG, chỉ bố cục + dữ liệu giả lập. Không phụ thuộc :app, không SDK bản đồ/AI/camera.
android {
    namespace = "com.evcarhud.layoutlab"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.evcarhud.layoutlab"
        minSdk = 26
        targetSdk = 36
        versionCode = 1
        versionName = "0.1.0-lab"
    }
    buildTypes {
        release { isMinifyEnabled = false }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}

dependencies {
    testImplementation("junit:junit:4.13.2")
}
