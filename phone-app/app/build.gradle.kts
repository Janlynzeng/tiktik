plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.tickoff.app"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.tickoff.app"
        minSdk = 26
        targetSdk = 35
        versionCode = 145
        versionName = "0.5.39"
    }

    // 签名密钥不随仓库分发：
    // - ./gradlew assembleDebug 使用本机自动生成的调试签名，可直接安装测试
    // - ./gradlew assembleRelease 生成未签名 release 包，如需签名请配置自己的 keystore
    // 注意：手机端与手环端需要配套的包名和一致的证书才能通过小米穿戴 SDK 正常通信。
    buildTypes {
        debug {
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
}

dependencies {
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.appcompat:appcompat:1.7.1")
    implementation(files("libs/xms-wearable-lib_1.4_release.aar"))
}
