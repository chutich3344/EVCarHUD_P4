plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.evcarhud.adas"
    compileSdk = 36

    defaultConfig {
        // 18/12 (Viec #7): Play Internal testing yeu cau `evcarhud.com` -> cho phep ghi de qua env.
        // Mac dinh van la com.evcarhud.adas (V228/cai de hien huu); app thu bo cuc la com.evcarhud.layoutlab.
        applicationId = System.getenv("LANE_PLAY_APPLICATION_ID")?.takeIf { it.isNotBlank() } ?: "com.evcarhud.adas"
        minSdk = 26
        targetSdk = 36
        val run = (System.getenv("GITHUB_RUN_NUMBER") ?: "0").toInt()
        // 18/12 (Việc #6): build AAB/APK tại máy cho Play Internal testing -> đặt LANE_VERSION_CODE (phải lớn hơn bản đã lên Play).
        val vc = System.getenv("LANE_VERSION_CODE")?.toIntOrNull()?.takeIf { it > 100 } ?: (100 + run)
        versionCode = vc
        versionName = "0.1.${vc - 100}"
        // ONNX Runtime chi can ban 64-bit cho dien thoai hien nay: bot ~10 MB
        ndk { abiFilters += listOf("arm64-v8a") }
    }

    // Khoa ky co dinh cho ban thu (de trong repo): moi ban build moi cai DE len ban cu duoc.
    // Khong dung cho ban phat hanh Google Play.
    signingConfigs {
        create("lan") {
            storeFile = file("lan-test.jks")
            storePassword = "evcarhudlan"
            keyAlias = "lan"
            keyPassword = "evcarhudlan"
            // 24/11: OPPO bao "APK contains no signature files" voi 0.1.140 (file tren GitHub van dung chu ky v2).
            // Ky them v1 (JAR) de trinh cai nao chi doc v1 / lo tai hong v2 van cai duoc.
            enableV1Signing = true
            enableV2Signing = true
        }
    }
    // 18/12 (Việc #6): upload key Google Play của chủ dự án, đọc từ biến môi trường (KHÔNG commit khoá/mật khẩu).
    // Có đủ LANE_UPLOAD_STORE_FILE/_STORE_PASSWORD/_KEY_ALIAS/_KEY_PASSWORD -> bản release (APK + AAB) ký bằng khoá đó.
    // Thiếu -> giữ nguyên ký lan-test như cũ (cài đè các bản thử, KHÔNG upload Play được).
    // Đặt bất kỳ biến LANE_UPLOAD_* nào là ý định ký Play -> thiếu biến hoặc sai đường dẫn khoá thì DỪNG build,
    // không lặng lẽ rơi về khoá khác (dễ upload nhầm bản không lên Play được).
    val uploadKeys = listOf("LANE_UPLOAD_STORE_FILE", "LANE_UPLOAD_STORE_PASSWORD", "LANE_UPLOAD_KEY_ALIAS", "LANE_UPLOAD_KEY_PASSWORD")
    val uploadEnv = uploadKeys.associateWith { System.getenv(it)?.takeIf { v -> v.isNotBlank() } }
    val uploadStore = if (uploadEnv.values.all { it == null }) null else {
        val missing = uploadEnv.filterValues { it == null }.keys
        if (missing.isNotEmpty()) throw GradleException("Thieu bien ky Play: " + missing.joinToString())
        file(uploadEnv.getValue("LANE_UPLOAD_STORE_FILE")!!).also {
            if (!it.isFile) throw GradleException("LANE_UPLOAD_STORE_FILE khong ton tai: " + it.path)
        }
    }
    if (uploadStore != null) signingConfigs.create("upload") {
        storeFile = uploadStore
        storePassword = System.getenv("LANE_UPLOAD_STORE_PASSWORD")
        keyAlias = System.getenv("LANE_UPLOAD_KEY_ALIAS")
        keyPassword = System.getenv("LANE_UPLOAD_KEY_PASSWORD")
    }
    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName(if (uploadStore != null) "upload" else "lan")
        }
    }
    // Mo hinh .onnx de nguyen (khong nen) de chep ra nhanh
    androidResources { noCompress += "onnx" }
    packaging {
        // .so cua ffmpeg (bytedeco) KHONG can le 16KB nhu onnxruntime -> de khong nen (extractNativeLibs=false)
        // thi OPPO/Android 15 khong phan tich duoc APK ("Parsing failed"). Dong goi NEN + giai nen khi cai
        // (useLegacyPackaging=true + manifest extractNativeLibs=true): cai duoc moi may, khong phu thuoc can le.
        jniLibs {
            useLegacyPackaging = true
            pickFirsts += listOf("**/*.so")
        }
        resources {
            excludes += listOf(
                "META-INF/native-image/**",
                "META-INF/*.kotlin_module",
                "org/bytedeco/**/*.properties",
                // 05/12: file chay ffmpeg (khong dung, app goi thu vien JNI) nam o lib/<abi>/ffmpeg lam .aab CH Play loi "reserved name lib"
                "lib/*/ffmpeg",
                "lib/*/ffprobe",
                "lib/*/ffplay",
            )
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}

dependencies {
    // 05/12 Android Auto: Car App Library (ban on dinh) -> LANE hien tren man xe (car/LaneCarService.kt)
    implementation("androidx.car.app:app:1.7.0")
    implementation("androidx.core:core:1.13.1")
    implementation("com.microsoft.onnxruntime:onnxruntime-android:1.20.0")
    // cam guong / 70mai Wi-Fi: RTSP -> giai ma (MirrorCam.kt). Dung ffmpeg (JavaCV) = DUNG engine app hang
    // (media_kit = mpv/ffmpeg) chay UDP on dinh. VLC khong giai ma noi luong cam nay tren chip may (Vout=0
    // ca HW lan SW du da co du lieu). Chi lay native arm64 (ffmpeg + javacpp) nen nang ~25 MB.
    implementation("org.bytedeco:javacv:1.5.10") { isTransitive = false }   // FFmpegFrameGrabber + Frame (khong keo opencv…)
    implementation("org.bytedeco:javacpp:1.5.10")
    implementation("org.bytedeco:javacpp:1.5.10:android-arm64")
    implementation("org.bytedeco:ffmpeg:6.1.1-1.5.10")
    implementation("org.bytedeco:ffmpeg:6.1.1-1.5.10:android-arm64")
    testImplementation("junit:junit:4.13.2")
}
