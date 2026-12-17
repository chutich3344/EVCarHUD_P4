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
        // Play Internal Testing: versionCode phải tăng mỗi lần upload → đặt LAYOUTLAB_VERSION_CODE khi build AAB.
        versionCode = System.getenv("LAYOUTLAB_VERSION_CODE")?.toIntOrNull()?.takeIf { it > 0 } ?: 1
        versionName = "0.1.0-lab"
    }
    // Upload key Play RIÊNG cho Layout Lab, đọc từ biến môi trường (KHÔNG commit key/mật khẩu,
    // KHÔNG dùng lan-test.jks hay debug key). Thiếu biến → bản release không ký (chỉ để kiểm tra build AAB).
    val uploadStore = System.getenv("LAYOUTLAB_UPLOAD_STORE_FILE")?.let { file(it) }?.takeIf { it.isFile }
    signingConfigs {
        if (uploadStore != null) {
            create("upload") {
                storeFile = uploadStore
                storePassword = System.getenv("LAYOUTLAB_UPLOAD_STORE_PASSWORD")
                keyAlias = System.getenv("LAYOUTLAB_UPLOAD_KEY_ALIAS")
                keyPassword = System.getenv("LAYOUTLAB_UPLOAD_KEY_PASSWORD")
            }
        }
    }
    buildTypes {
        release {
            isMinifyEnabled = false
            if (uploadStore != null) signingConfig = signingConfigs.getByName("upload")
        }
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
