package com.eyeguard.app

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.Button
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.SwitchCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

class MainActivity : AppCompatActivity() {

    private lateinit var prefs: Prefs
    private lateinit var btnCamera: Button
    private lateinit var btnOverlay: Button
    private lateinit var btnUsage: Button
    private lateinit var btnToggle: Button
    private lateinit var btnPick: Button
    private lateinit var tvDistance: TextView
    private lateinit var tvStatus: TextView
    private lateinit var tvApps: TextView

    private val permLauncher =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { refresh() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        prefs = Prefs(this)

        btnCamera = findViewById(R.id.btnCamera)
        btnOverlay = findViewById(R.id.btnOverlay)
        btnUsage = findViewById(R.id.btnUsage)
        btnToggle = findViewById(R.id.btnToggle)
        btnPick = findViewById(R.id.btnPick)
        tvDistance = findViewById(R.id.tvDistance)
        tvStatus = findViewById(R.id.tvStatus)
        tvApps = findViewById(R.id.tvApps)

        btnCamera.setOnClickListener { permLauncher.launch(runtimePermissions()) }
        btnOverlay.setOnClickListener {
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
        }
        btnUsage.setOnClickListener { startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)) }

        val tvThreshold = findViewById<TextView>(R.id.tvThreshold)
        findViewById<SeekBar>(R.id.seekThreshold).apply {
            progress = prefs.thresholdCm
            tvThreshold.text = "${prefs.thresholdCm}cm"
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(s: SeekBar, p: Int, fromUser: Boolean) {
                    prefs.thresholdCm = p
                    tvThreshold.text = "${p}cm"
                }
                override fun onStartTrackingTouch(s: SeekBar) {}
                override fun onStopTrackingTouch(s: SeekBar) {}
            })
        }

        findViewById<Button>(R.id.btnCalibrate).setOnClickListener { calibrate() }
        findViewById<Button>(R.id.btnResetCalibration).setOnClickListener {
            prefs.calibration = 1f
            Toast.makeText(this, "미세 조정을 지우고 자동 측정으로 돌아왔어요", Toast.LENGTH_SHORT).show()
        }

        findViewById<SwitchCompat>(R.id.switchNoFace).apply {
            isChecked = prefs.blurWhenNoFace
            setOnCheckedChangeListener { _, on -> prefs.blurWhenNoFace = on }
        }

        findViewById<SwitchCompat>(R.id.switchAll).apply {
            isChecked = prefs.allApps
            setOnCheckedChangeListener { _, on -> prefs.allApps = on; refresh() }
        }
        btnPick.setOnClickListener { showAppPicker() }

        btnToggle.setOnClickListener {
            if (GuardService.running.value) GuardService.stop(this) else startGuard()
        }

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch { GuardService.reading.collect { showReading(it) } }
                launch {
                    GuardService.running.collect { on ->
                        btnToggle.text = if (on) "지키기 끄기" else "지키기 시작"
                        showReading(GuardService.reading.value)
                    }
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        refresh()
    }

    private fun runtimePermissions(): Array<String> = buildList {
        add(Manifest.permission.CAMERA)
        if (Build.VERSION.SDK_INT >= 33) add(Manifest.permission.POST_NOTIFICATIONS)
    }.toTypedArray()

    private fun hasCamera() =
        ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED

    private fun hasOverlay() = Settings.canDrawOverlays(this)
    private fun hasUsage() = ForegroundAppWatcher.hasAccess(this)

    private fun refresh() {
        markPermission(btnCamera, hasCamera(), "1. 카메라 허용하기")
        markPermission(btnOverlay, hasOverlay(), "2. 다른 앱 위에 표시 허용하기")
        markPermission(btnUsage, hasUsage(), "3. 사용 정보 접근 허용하기")

        btnPick.isEnabled = !prefs.allApps
        tvApps.text = if (prefs.allApps) {
            "홈 화면을 뺀 모든 앱에서 작동해요"
        } else {
            val installed = installedLaunchables()
            val names = prefs.targets.mapNotNull { installed[it] }.sorted()
            if (names.isEmpty()) "선택된 앱 중 이 기기에 설치된 앱이 없어요"
            else names.joinToString(", ")
        }
    }

    private fun markPermission(b: Button, granted: Boolean, label: String) {
        b.text = if (granted) "$label  ✓" else label
        b.isEnabled = !granted
    }

    private fun startGuard() {
        if (!hasCamera() || !hasOverlay() || !hasUsage()) {
            Toast.makeText(this, "위의 권한 3개를 먼저 모두 허용해 주세요", Toast.LENGTH_LONG).show()
            return
        }
        GuardService.start(this)
    }

    private fun showReading(r: GuardService.Reading) {
        when {
            !GuardService.running.value -> {
                tvDistance.text = "--"
                tvStatus.text = "꺼져 있어요"
            }
            r.cm == null -> {
                tvDistance.text = "--"
                tvStatus.text = if (r.watching) "얼굴을 찾는 중" else "카메라 준비 중"
            }
            else -> {
                tvDistance.text = "${r.cm.roundToInt()}cm"
                val state = if (r.cm < prefs.thresholdCm) "너무 가까워요 (이 화면에서는 흐려지지 않아요)" else "좋은 거리예요"
                val how = when (r.source) {
                    Source.IRIS -> "홍채로 측정"
                    Source.EYES -> if (r.learnProgress >= 1f) "눈 사이 거리로 측정"
                        else "눈 사이 거리로 측정 · 얼굴 익히는 중 ${(r.learnProgress * 100).roundToInt()}%"
                    null -> null
                }
                tvStatus.text = if (how != null) "$state\n$how" else state
            }
        }
    }

    private fun calibrate() {
        val raw = GuardService.reading.value.rawCm
        if (!GuardService.running.value || raw == null) {
            Toast.makeText(this, "지키기를 시작하고 얼굴이 인식된 상태에서 눌러 주세요", Toast.LENGTH_LONG).show()
            return
        }
        val factor = 30f / raw
        // 홍채 기반 측정은 원래 오차가 작으니, 크게 벗어나면 자를 잘못 댄 것으로 보고 막는다
        if (factor !in 0.7f..1.4f) {
            Toast.makeText(this, "자동 측정값(${raw.roundToInt()}cm)과 차이가 너무 커요. 30cm를 다시 확인해 주세요", Toast.LENGTH_LONG).show()
            return
        }
        prefs.calibration = factor
        Toast.makeText(this, "미세 조정했어요. 지금 거리를 30cm로 맞췄어요", Toast.LENGTH_SHORT).show()
    }

    /** 패키지 이름 → 앱 이름 */
    private fun installedLaunchables(): Map<String, String> {
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        return packageManager.queryIntentActivities(intent, 0)
            .filter { it.activityInfo.packageName != packageName }
            .associate { it.activityInfo.packageName to it.loadLabel(packageManager).toString() }
    }

    private fun showAppPicker() {
        val apps = installedLaunchables().entries
            .sortedWith(compareBy({ it.key !in prefs.targets }, { it.value }))
        val labels = apps.map { it.value }.toTypedArray()
        val checked = apps.map { it.key in prefs.targets }.toBooleanArray()
        AlertDialog.Builder(this)
            .setTitle("흐림을 적용할 앱")
            .setMultiChoiceItems(labels, checked) { _, i, c -> checked[i] = c }
            .setPositiveButton("저장") { _, _ ->
                val listed = apps.map { it.key }.toSet()
                val chosen = apps.filterIndexed { i, _ -> checked[i] }.map { it.key }.toSet()
                // 목록에 없는(설치 안 된) 기본 앱은 그대로 두고, 보이는 앱만 선택대로 바꾼다
                prefs.targets = (prefs.targets - listed) + chosen
                refresh()
            }
            .setNegativeButton("취소", null)
            .show()
    }
}
