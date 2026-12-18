plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

// Layout Lab V1 (#43): app RIÊNG, chỉ bố cục + dữ liệu giả lập. Không phụ thuộc :app, không SDK bản đồ/AI/camera.
android {
    namespace = "com.evcarhud.layoutlab"
    compileSdk = 36

    defaultConfig {
        // 18/12 (Viec #7): chu du an chot package Play la com.evcarhud.lab; xem docs/lane/PLAY_APP_IDS.md.
        applicationId = "com.evcarhud.lab"
        minSdk = 26
        targetSdk = 36
        // Play Internal Testing: versionCode phải tăng mỗi lần upload → đặt LAYOUTLAB_VERSION_CODE khi build AAB.
        versionCode = System.getenv("LAYOUTLAB_VERSION_CODE")?.toIntOrNull()?.takeIf { it > 0 } ?: 1
        versionName = "0.1.0-lab"
    }
    // Upload key Play RIÊNG cho Layout Lab, đọc từ biến môi trường (KHÔNG commit key/mật khẩu,
    // KHÔNG dùng lan-test.jks hay debug key). Thiếu biến → bản release không ký (chỉ để kiểm tra build AAB).
    // Đặt bất kỳ biến LAYOUTLAB_UPLOAD_* nào là ý định ký Play -> thiếu biến hoặc sai đường dẫn khoá thì DỪNG build,
    // không lặng lẽ rơi về khoá khác (dễ upload nhầm bản không lên Play được).
    val uploadKeys = listOf("LAYOUTLAB_UPLOAD_STORE_FILE", "LAYOUTLAB_UPLOAD_STORE_PASSWORD", "LAYOUTLAB_UPLOAD_KEY_ALIAS", "LAYOUTLAB_UPLOAD_KEY_PASSWORD")
    val uploadEnv = uploadKeys.associateWith { System.getenv(it)?.takeIf { v -> v.isNotBlank() } }
    val uploadStore = if (uploadEnv.values.all { it == null }) null else {
        val missing = uploadEnv.filterValues { it == null }.keys
        if (missing.isNotEmpty()) throw GradleException("Thieu bien ky Play: " + missing.joinToString())
        file(uploadEnv.getValue("LAYOUTLAB_UPLOAD_STORE_FILE")!!).also {
            if (!it.isFile) throw GradleException("LAYOUTLAB_UPLOAD_STORE_FILE khong ton tai: " + it.path)
        }
    }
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
