package com.eyeguard.app

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.hardware.camera2.CameraCharacteristics
import android.hardware.display.DisplayManager
import android.os.Build
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import android.util.Size
import android.view.Display
import android.view.Surface
import androidx.annotation.OptIn
import androidx.camera.camera2.interop.Camera2CameraInfo
import androidx.camera.camera2.interop.ExperimentalCamera2Interop
import androidx.camera.core.CameraInfo
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleService
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.concurrent.Executors
import kotlin.math.max

/**
 * 상시 실행되는 감시 서비스.
 * 1초마다 맨 앞 앱을 확인해서 선택한 앱(유튜브, 게임 등)일 때만 전면 카메라를 켜고,
 * 얼굴이 기준 거리보다 가까우면 화면 전체에 뿌연 막을 씌운다.
 */
class GuardService : LifecycleService() {

    data class Reading(
        val cm: Float? = null,      // 보정 적용된 거리
        val rawCm: Float? = null,   // 보정 전 거리 (30cm 보정에 사용)
        val source: Source? = null, // 홍채로 쟀는지, 두 눈 사이 거리로 대신 쟀는지
        val learnProgress: Float = 0f, // 두 눈 사이 비율 학습 진행률
        val watching: Boolean = false,
        val blurring: Boolean = false,
    )

    companion object {
        private const val TAG = "EyeGuard"
        private const val CHANNEL = "guard"
        private const val NOTIF_ID = 1

        /** 얼굴이 이만큼 안 보이면 흐림을 푼다 (잠깐 고개를 돌린 것으로 본다) */
        private const val FACE_LOST_MS = 1000L

        /** '얼굴이 안 보이면 흐리기'를 켰을 때, 이만큼 안 보이면 가린 것으로 보고 흐린다 */
        private const val NO_FACE_BLUR_MS = 3000L

        val reading = MutableStateFlow(Reading())
        val running = MutableStateFlow(false)

        fun start(c: Context) = ContextCompat.startForegroundService(c, Intent(c, GuardService::class.java))
        fun stop(c: Context) { c.stopService(Intent(c, GuardService::class.java)) }
    }

    private lateinit var prefs: Prefs
    private lateinit var overlay: BlurOverlay
    private lateinit var watcher: ForegroundAppWatcher
    private lateinit var analyzer: FaceDistanceAnalyzer
    private val executor = Executors.newSingleThreadExecutor()

    private var provider: ProcessCameraProvider? = null
    private var analysis: ImageAnalysis? = null
    private var cameraOn = false
    private var blurAllowed = false
    private var smoothedRaw: Float? = null
    private var lastSeen = 0L
    private var excluded = emptySet<String>()

    override fun onCreate() {
        super.onCreate()
        prefs = Prefs(this)
        overlay = BlurOverlay(this) { prefs.thresholdCm }
        watcher = ForegroundAppWatcher(this)
        analyzer = FaceDistanceAnalyzer(this, prefs, ::onRaw)
        excluded = setOfNotNull(packageName, "com.android.systemui", homePackage())

        try {
            ServiceCompat.startForeground(
                this, NOTIF_ID, buildNotification(),
                if (Build.VERSION.SDK_INT >= 30) ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA else 0
            )
        } catch (e: Exception) {
            Log.e(TAG, "startForeground failed", e)
            stopSelf()
            return
        }
        running.value = true

        lifecycleScope.launch {
            while (isActive) {
                tick()
                delay(1000)
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)
        // 시스템이 죽인 뒤 백그라운드에서 다시 켜면 카메라 권한이 막히므로 자동 재시작하지 않는다
        return START_NOT_STICKY
    }

    private fun tick() {
        val pkg = watcher.currentPackage()
        val interactive = getSystemService(PowerManager::class.java).isInteractive
        val isSelf = pkg == packageName
        val isTarget = pkg != null && !isSelf &&
            (if (prefs.allApps) pkg !in excluded else pkg in prefs.targets)

        blurAllowed = interactive && isTarget
        // 이 앱 설정 화면에서도 카메라를 켜서 거리 확인·보정을 할 수 있게 한다 (흐림은 안 함)
        val watch = interactive && (isTarget || isSelf)

        if (watch && !cameraOn) startCamera()
        else if (!watch && cameraOn) stopCamera()

        // 게임을 가로로 돌려도 얼굴이 똑바로 인식되도록 화면 회전을 반영
        analysis?.targetRotation = displayRotation()
        if (!blurAllowed) overlay.setLevel(0f)
    }

    /** 메인 스레드에서 호출된다. */
    private fun onRaw(estimate: Estimate?) {
        if (!cameraOn) return
        val now = SystemClock.elapsedRealtime()
        if (estimate == null) {
            val missing = now - lastSeen
            if (blurAllowed && prefs.blurWhenNoFace && missing > NO_FACE_BLUR_MS) {
                // 카메라를 가리거나 얼굴을 피해서 흐림을 빠져나가지 못하게 한다
                smoothedRaw = null
                overlay.setLevel(1f, BlurOverlay.Reason.NO_FACE)
                reading.value = Reading(watching = true, blurring = true)
            } else if (missing > FACE_LOST_MS) {
                smoothedRaw = null
                overlay.setLevel(0f)
                reading.value = Reading(watching = true)
            }
            return
        }
        lastSeen = now
        val raw = estimate.cm
        val s = smoothedRaw?.let { it + 0.35f * (raw - it) } ?: raw
        smoothedRaw = s
        val cm = s * prefs.calibration
        // 기준 거리에서 흐려지기 시작해 10cm 더 가까우면 최대
        val t = ((prefs.thresholdCm - cm) / 10f).coerceIn(0f, 1f)
        val level = if (blurAllowed) t else 0f
        overlay.setLevel(level)
        reading.value = Reading(
            cm, s, estimate.source, analyzer.learnProgress,
            watching = true, blurring = level > 0f,
        )
    }

    private fun startCamera() {
        cameraOn = true
        // 카메라와 모델이 준비되는 동안 '얼굴 없음'으로 흐려지지 않도록 지금부터 센다
        lastSeen = SystemClock.elapsedRealtime()
        val future = ProcessCameraProvider.getInstance(this)
        future.addListener({
            if (!cameraOn) return@addListener
            try {
                val p = future.get()
                provider = p
                val a = ImageAnalysis.Builder()
                    .setResolutionSelector(
                        ResolutionSelector.Builder()
                            .setResolutionStrategy(
                                ResolutionStrategy(Size(640, 480), ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER)
                            ).build()
                    )
                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                    // MediaPipe에 넘기기 쉽도록 RGBA 비트맵으로 받는다
                    .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888)
                    .setTargetRotation(displayRotation())
                    .build()
                a.setAnalyzer(executor, analyzer)
                p.unbindAll()
                val cam = p.bindToLifecycle(this, CameraSelector.DEFAULT_FRONT_CAMERA, a)
                analyzer.focalRatio = focalRatio(cam.cameraInfo)
                analysis = a
                reading.value = Reading(watching = true)
            } catch (e: Exception) {
                Log.e(TAG, "camera bind failed", e)
                cameraOn = false
            }
        }, ContextCompat.getMainExecutor(this))
    }

    private fun stopCamera() {
        cameraOn = false
        provider?.unbindAll()
        analysis?.clearAnalyzer()
        analysis = null
        smoothedRaw = null
        overlay.setLevel(0f)
        reading.value = Reading()
    }

    @OptIn(ExperimentalCamera2Interop::class)
    private fun focalRatio(info: CameraInfo): Float = try {
        val c = Camera2CameraInfo.from(info)
        val f = c.getCameraCharacteristic(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS)?.firstOrNull()
        val s = c.getCameraCharacteristic(CameraCharacteristics.SENSOR_INFO_PHYSICAL_SIZE)
        if (f != null && s != null && f > 0f) f / max(s.width, s.height)
        else FaceDistanceAnalyzer.DEFAULT_FOCAL_RATIO
    } catch (e: Exception) {
        FaceDistanceAnalyzer.DEFAULT_FOCAL_RATIO
    }

    private fun displayRotation(): Int =
        getSystemService(DisplayManager::class.java).getDisplay(Display.DEFAULT_DISPLAY)?.rotation
            ?: Surface.ROTATION_0

    private fun homePackage(): String? =
        packageManager.resolveActivity(
            Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME),
            PackageManager.MATCH_DEFAULT_ONLY
        )?.activityInfo?.packageName

    private fun buildNotification() = run {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL, "화면 거리 지키기", NotificationManager.IMPORTANCE_LOW)
        )
        val pi = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE
        )
        NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_eye)
            .setContentTitle("눈지킴이가 화면 거리를 지키고 있어요")
            .setContentText("선택한 앱을 쓸 때만 카메라가 켜져요")
            .setOngoing(true)
            .setContentIntent(pi)
            .build()
    }

    override fun onDestroy() {
        running.value = false
        reading.value = Reading()
        cameraOn = false
        provider?.unbindAll()
        if (::overlay.isInitialized) overlay.setLevel(0f)
        // 분석 중인 프레임이 끝난 뒤 같은 스레드에서 모델을 닫는다
        if (::analyzer.isInitialized) executor.execute { analyzer.close() }
        executor.shutdown()
        super.onDestroy()
    }
}
