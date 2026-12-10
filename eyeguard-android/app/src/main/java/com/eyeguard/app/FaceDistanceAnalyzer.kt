package com.eyeguard.app

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Matrix
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import com.google.mediapipe.framework.image.BitmapImageBuilder
import com.google.mediapipe.tasks.components.containers.NormalizedLandmark
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.vision.core.RunningMode
import com.google.mediapipe.tasks.vision.facelandmarker.FaceLandmarker
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * 전면 카메라 프레임에서 홍채 지름을 재서 화면-얼굴 거리(cm)를 추정한다.
 *
 * 거리 = 초점거리(px) × 실제 홍채 지름(mm) ÷ 화면 속 홍채 지름(px)
 *
 * 사람의 홍채 지름은 두 살 무렵이면 어른과 거의 같은 약 11.7mm가 되고 개인차도 작다.
 * 그래서 나이를 고르거나 자로 30cm를 맞추는 보정 없이도 거리를 잴 수 있다.
 * (예전 방식인 두 눈 사이 거리는 어린이 52mm, 어른 63mm처럼 차이가 커서 보정이 꼭 필요했다.)
 *
 * 찡그림·안경 반사·어두움으로 홍채를 믿기 어려운 프레임은 [DistanceEstimator]가
 * 스스로 배운 두 눈 사이 비율로 대신 잰다.
 *
 * 결과(보정 전 원시값, 얼굴이 없으면 null)는 메인 스레드로 전달된다.
 */
class FaceDistanceAnalyzer(
    context: Context,
    private val prefs: Prefs,
    private val onResult: (Estimate?) -> Unit,
) : ImageAnalysis.Analyzer {

    /** 초점거리 ÷ 센서 긴 변 길이. 카메라 정보로 채우고, 없으면 일반적인 전면 카메라 값을 쓴다. */
    @Volatile var focalRatio = DEFAULT_FOCAL_RATIO

    private val appContext = context.applicationContext
    private val main = Handler(Looper.getMainLooper())
    private var landmarker: FaceLandmarker? = null
    private var failed = false
    private var lastRun = 0L
    private val estimator = DistanceEstimator(prefs.eyeIrisRatio, prefs.eyeIrisSamples)
    private var savedSamples = estimator.samples

    /** 두 눈 사이 비율 학습 진행률 0~1 (화면 표시용) */
    val learnProgress: Float get() = estimator.progress

    override fun analyze(image: ImageProxy) {
        val now = SystemClock.elapsedRealtime()
        // 배터리를 아끼려고 초당 약 6~7번만 분석
        if (now - lastRun < 150) {
            image.close(); return
        }
        lastRun = now

        val estimate = try {
            measure(image, now)
        } catch (e: Exception) {
            Log.w(TAG, "analyze failed", e)
            null
        } finally {
            image.close()
        }
        saveLearningIfNeeded()
        main.post { onResult(estimate) }
    }

    private fun measure(image: ImageProxy, timestampMs: Long): Estimate? {
        val lm = obtainLandmarker() ?: return null
        val frame = upright(image.toBitmap(), image.imageInfo.rotationDegrees)
        val result = lm.detectForVideo(BitmapImageBuilder(frame).build(), timestampMs)
        val points = result.faceLandmarks().firstOrNull() ?: return null
        if (points.size < IRIS_LAST + 1) return null

        val w = frame.width.toFloat()
        val h = frame.height.toFloat()
        val right = irisDiameter(points, RIGHT_IRIS, w, h)
        val left = irisDiameter(points, LEFT_IRIS, w, h)
        // 고개를 돌리면 먼 쪽 눈의 홍채가 납작해 보이므로 두 눈 중 큰 쪽을 쓴다
        val irisPx = max(right, left)
        if (irisPx <= 0f) return null

        return estimator.estimate(
            EyeFrame(
                irisPx = irisPx,
                irisAgreement = min(right, left) / irisPx,
                eyeOpenness = min(
                    openness(points, RIGHT_EYE, w, h),
                    openness(points, LEFT_EYE, w, h),
                ),
                eyeGapPx = eyeGap(points, w, h),
                focalPx = focalRatio * max(w, h),
            )
        )
    }

    /** 눈의 '세로 ÷ 가로' 비율. 또렷이 뜨면 0.25~0.35, 찡그리거나 감으면 0에 가깝다. */
    private fun openness(p: List<NormalizedLandmark>, eye: IntArray, w: Float, h: Float): Float {
        val (outer, inner, upper, lower) = eye.toList()
        val width = hypot((p[outer].x() - p[inner].x()) * w, (p[outer].y() - p[inner].y()) * h)
        val height = hypot((p[upper].x() - p[lower].x()) * w, (p[upper].y() - p[lower].y()) * h)
        return if (width > 0f) height / width else 0f
    }

    /**
     * 두 홍채 중심 사이 거리. 랜드마크의 z(깊이)는 x와 같은 척도라서 함께 쓰면
     * 고개를 옆으로 돌려 눈 사이가 좁아 보이는 것을 대부분 되돌릴 수 있다.
     */
    private fun eyeGap(p: List<NormalizedLandmark>, w: Float, h: Float): Float {
        val a = p[RIGHT_IRIS]
        val b = p[LEFT_IRIS]
        val dx = (a.x() - b.x()) * w
        val dy = (a.y() - b.y()) * h
        val dz = (a.z() - b.z()) * w
        return sqrt(dx * dx + dy * dy + dz * dz)
    }

    /** 배운 비율을 가끔 저장해서 앱을 다시 켜도 처음부터 배우지 않게 한다. */
    private fun saveLearningIfNeeded() {
        val n = estimator.samples
        if (n - savedSamples >= 20 || (n >= DistanceEstimator.MIN_SAMPLES && savedSamples < DistanceEstimator.MIN_SAMPLES)) {
            prefs.eyeIrisRatio = estimator.ratio
            prefs.eyeIrisSamples = n
            savedSamples = n
        }
    }

    /**
     * 홍채 랜드마크 5개(가운데 1개 + 가장자리 4개)로 지름을 잰다.
     * 가로·세로 지름 중 큰 값을 쓴다: 고개를 돌리면 가로가, 숙이면 세로가 줄어들기 때문.
     */
    private fun irisDiameter(p: List<NormalizedLandmark>, center: Int, w: Float, h: Float): Float {
        fun dist(a: Int, b: Int) = hypot((p[a].x() - p[b].x()) * w, (p[a].y() - p[b].y()) * h)
        val horizontal = dist(center + 1, center + 3)
        val vertical = dist(center + 2, center + 4)
        return max(horizontal, vertical)
    }

    /** 모델 불러오기는 수백 ms 걸리므로 메인 스레드가 아닌 분석 스레드에서 처음 한 번만 한다. */
    private fun obtainLandmarker(): FaceLandmarker? {
        landmarker?.let { return it }
        if (failed) return null
        return try {
            FaceLandmarker.createFromOptions(
                appContext,
                FaceLandmarker.FaceLandmarkerOptions.builder()
                    .setBaseOptions(BaseOptions.builder().setModelAssetPath(MODEL).build())
                    .setRunningMode(RunningMode.VIDEO)
                    .setNumFaces(1)
                    .build()
            ).also { landmarker = it }
        } catch (e: Exception) {
            Log.e(TAG, "FaceLandmarker load failed", e)
            failed = true
            null
        }
    }

    /** 카메라 프레임을 화면 방향에 맞게 똑바로 세운다. */
    private fun upright(src: Bitmap, degrees: Int): Bitmap {
        if (degrees == 0) return src
        val m = Matrix().apply { postRotate(degrees.toFloat()) }
        return Bitmap.createBitmap(src, 0, 0, src.width, src.height, m, false)
    }

    /** 분석 스레드에서 호출해야 한다. 분석 도중에 모델을 닫지 않기 위해서다. */
    fun close() {
        landmarker?.close()
        landmarker = null
    }

    companion object {
        private const val TAG = "EyeGuard"
        private const val MODEL = "face_landmarker.task"
        const val DEFAULT_FOCAL_RATIO = 0.75f

        // MediaPipe 얼굴 랜드마크 478개 중 홍채: 468~472(한쪽 눈), 473~477(다른 쪽 눈)
        private const val RIGHT_IRIS = 468
        private const val LEFT_IRIS = 473
        private const val IRIS_LAST = 477

        // 눈 윤곽: 바깥 눈꼬리, 안쪽 눈꼬리, 윗눈꺼풀 가운데, 아랫눈꺼풀 가운데
        private val RIGHT_EYE = intArrayOf(33, 133, 159, 145)
        private val LEFT_EYE = intArrayOf(263, 362, 386, 374)
    }
}
