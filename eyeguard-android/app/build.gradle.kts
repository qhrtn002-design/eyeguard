import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

// 릴리스 서명 정보: keystore.properties 파일(저장소에 올리지 않음) 또는 CI 환경 변수에서 읽는다.
// 둘 다 없으면 릴리스 빌드는 서명 없이 만들어진다 (플레이에 올리려면 서명이 필요).
val keystoreProps = Properties().apply {
    val f = rootProject.file("keystore.properties")
    if (f.exists()) f.inputStream().use { load(it) }
}
fun signingValue(key: String, env: String): String? =
    keystoreProps.getProperty(key) ?: System.getenv(env)

android {
    namespace = "com.eyeguard.app"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.eyeguard.app"
        minSdk = 28  // MediaPipe tasks-vision 1.3.0이 Android 9 이상을 요구
        targetSdk = 36  // 구글 플레이 신규 앱 요구 수준 (출시 직전 Play Console에서 다시 확인)
        versionCode = 3
        versionName = "0.3-test"

        // 실제 휴대폰은 ARM이라 에뮬레이터용 x86 라이브러리를 빼서 APK 크기를 절반 가까이 줄인다
        ndk {
            abiFilters += listOf("arm64-v8a", "armeabi-v7a")
        }
    }

    // MediaPipe가 모델 파일을 압축 없이 바로 읽을 수 있게 한다
    androidResources {
        noCompress += "task"
    }

    signingConfigs {
        val storeFile = signingValue("storeFile", "EYEGUARD_STORE_FILE")
        if (storeFile != null) {
            create("release") {
                this.storeFile = rootProject.file(storeFile)
                storePassword = signingValue("storePassword", "EYEGUARD_STORE_PASSWORD")
                keyAlias = signingValue("keyAlias", "EYEGUARD_KEY_ALIAS")
                keyPassword = signingValue("keyPassword", "EYEGUARD_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            // MediaPipe가 리플렉션·네이티브 코드를 많이 써서 코드 축소는 실기기 검증 뒤에 켠다
            isMinifyEnabled = false
            signingConfig = signingConfigs.findByName("release")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("com.google.android.material:material:1.12.0")
    implementation("androidx.lifecycle:lifecycle-service:2.8.4")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.4")

    // 1.4 이상이어야 네이티브 라이브러리가 16KB 페이지 기기(구글 플레이 필수)에서 동작한다
    val camerax = "1.5.3"
    implementation("androidx.camera:camera-core:$camerax")
    implementation("androidx.camera:camera-camera2:$camerax")
    implementation("androidx.camera:camera-lifecycle:$camerax")

    // 얼굴 랜드마크 478개(홍채 포함) 인식. 모델(assets/face_landmarker.task)이 앱 안에 있어 오프라인으로 동작
    implementation("com.google.mediapipe:tasks-vision:1.3.0")

    testImplementation("junit:junit:4.13.2")
}
