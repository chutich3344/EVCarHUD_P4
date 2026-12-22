plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

// App dan duong moi (22/12/2026): tu tim tuyen OSM, day ban do + vach tuyen + canh bao len HUD P4 qua BLE.
// Khong dung thu vien ngoai: giao dien la trang HTML (MapLibre GL JS) trong WebView, phan loi viet Kotlin thuan.
android {
    namespace = "com.evcarhud.nav"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.evcarhud.nav"
        minSdk = 26
        targetSdk = 36
        val run = (System.getenv("GITHUB_RUN_NUMBER") ?: "0").toInt()
        versionCode = 1 + run
        versionName = "0.1.$run"
    }

    val ksPath = System.getenv("HUD_KEYSTORE_FILE")
    signingConfigs {
        if (ksPath != null) create("upload") {
            storeFile = file(ksPath)
            storePassword = System.getenv("HUD_KEYSTORE_PASSWORD")
            keyAlias = System.getenv("HUD_KEY_ALIAS")
            keyPassword = System.getenv("HUD_KEY_PASSWORD") ?: System.getenv("HUD_KEYSTORE_PASSWORD")
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName(if (ksPath != null) "upload" else "debug")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
}
