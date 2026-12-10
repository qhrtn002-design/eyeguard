package com.eyeguard.app

import android.os.SystemClock
import androidx.annotation.OptIn
import androidx.camera.core.ExperimentalGetImage
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.face.FaceDetection
import com.google.mlkit.vision.face.FaceDetectorOptions
import com.google.mlkit.vision.face.FaceLandmark
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max

/**
 * 전면 카메라 프레임에서 두 눈 사이 픽셀 거리를 재서 화면-얼굴 거리(cm)를 추정한다.
 * 거리 = 초점거리(px) × 실제 눈 사이 거리(mm) ÷ 화면 속 눈 사이 거리(px)
 * 결과(보정 전 원시값, 얼굴이 없으면 null)는 메인 스레드로 전달된다.
 */
class FaceDistanceAnalyzer(
    private val ipdMm: () -> Float,
    private val onResult: (Float?) -> Unit,
) : ImageAnalysis.Analyzer {

    /** 초점거리 ÷ 센서 긴 변 길이. 카메라 정보로 채우고, 없으면 일반적인 전면 카메라 값을 쓴다. */
    @Volatile var focalRatio = DEFAULT_FOCAL_RATIO

    private val detector = FaceDetection.getClient(
        FaceDetectorOptions.Builder()
            .setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_FAST)
            .setLandmarkMode(FaceDetectorOptions.LANDMARK_MODE_ALL)
            .setMinFaceSize(0.1f)
            .build()
    )
    private var lastRun = 0L

    @OptIn(ExperimentalGetImage::class)
    override fun analyze(image: ImageProxy) {
        val now = SystemClock.elapsedRealtime()
        val media = image.image
        // 배터리를 아끼려고 초당 약 6~7번만 분석
        if (media == null || now - lastRun < 150) {
            image.close(); return
        }
        lastRun = now

        val longSide = max(image.width, image.height)
        val input = InputImage.fromMediaImage(media, image.imageInfo.rotationDegrees)
        detector.process(input)
            .addOnSuccessListener { faces ->
                val face = faces.maxByOrNull { it.boundingBox.width() }
                val l = face?.getLandmark(FaceLandmark.LEFT_EYE)?.position
                val r = face?.getLandmark(FaceLandmark.RIGHT_EYE)?.position
                if (face == null || l == null || r == null) {
                    onResult(null)
                } else {
                    var eyePx = hypot(l.x - r.x, l.y - r.y)
                    // 고개를 옆으로 돌리면 눈 사이가 좁아 보이니 보정
                    val yaw = Math.toRadians(face.headEulerAngleY.toDouble())
                    eyePx /= cos(yaw).coerceAtLeast(0.5).toFloat()
                    val focalPx = focalRatio * longSide
                    onResult(focalPx * ipdMm() / eyePx / 10f)
                }
            }
            .addOnFailureListener { onResult(null) }
            .addOnCompleteListener { image.close() }
    }

    fun close() = detector.close()

    companion object {
        const val DEFAULT_FOCAL_RATIO = 0.75f
    }
}
