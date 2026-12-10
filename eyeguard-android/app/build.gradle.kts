plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "com.eyeguard.app"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.eyeguard.app"
        minSdk = 28  // MediaPipe tasks-vision 1.3.0이 Android 9 이상을 요구
        targetSdk = 34
        versionCode = 2
        versionName = "0.2-test"

        // 실제 휴대폰은 ARM이라 에뮬레이터용 x86 라이브러리를 빼서 APK 크기를 절반 가까이 줄인다
        ndk {
            abiFilters += listOf("arm64-v8a", "armeabi-v7a")
        }
    }

    // MediaPipe가 모델 파일을 압축 없이 바로 읽을 수 있게 한다
    androidResources {
        noCompress += "task"
    }

    buildTypes {
        release {
            isMinifyEnabled = false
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
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("com.google.android.material:material:1.12.0")
    implementation("androidx.lifecycle:lifecycle-service:2.8.4")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.4")

    val camerax = "1.3.4"
    implementation("androidx.camera:camera-core:$camerax")
    implementation("androidx.camera:camera-camera2:$camerax")
    implementation("androidx.camera:camera-lifecycle:$camerax")

    // 얼굴 랜드마크 478개(홍채 포함) 인식. 모델(assets/face_landmarker.task)이 앱 안에 있어 오프라인으로 동작
    implementation("com.google.mediapipe:tasks-vision:1.3.0")

    testImplementation("junit:junit:4.13.2")
}
