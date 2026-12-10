package com.eyeguard.app

import android.content.Context

/** 설정 저장소. 서비스가 매번 읽기 때문에 바꾸면 바로 적용된다. */
class Prefs(context: Context) {
    private val sp = context.applicationContext
        .getSharedPreferences("eyeguard", Context.MODE_PRIVATE)

    /** 이 거리(cm)보다 가까워지면 흐려지기 시작한다. 10cm 더 가까우면 최대로 흐려진다. */
    var thresholdCm: Int
        get() = sp.getInt("threshold", 30)
        set(v) = sp.edit().putInt("threshold", v).apply()

    /** 어린이 모드면 두 눈 사이 거리를 작게 잡는다. */
    var isChild: Boolean
        get() = sp.getBoolean("child", true)
        set(v) = sp.edit().putBoolean("child", v).apply()

    /** '30cm 보정'으로 구한 배율. 기기별 카메라 차이와 개인 눈 사이 거리 차이를 함께 맞춘다. */
    var calibration: Float
        get() = sp.getFloat("calibration", 1f)
        set(v) = sp.edit().putFloat("calibration", v).apply()

    /** 켜면 홈 화면을 뺀 모든 앱에서 작동 */
    var allApps: Boolean
        get() = sp.getBoolean("allApps", false)
        set(v) = sp.edit().putBoolean("allApps", v).apply()

    var targets: Set<String>
        get() = sp.getStringSet("targets", DEFAULT_TARGETS)!!.toSet()
        set(v) = sp.edit().putStringSet("targets", v).apply()

    /** 평균 동공 간 거리(mm): 초등학생 약 52mm, 성인 약 63mm */
    val ipdMm: Float get() = if (isChild) 52f else 63f

    companion object {
        val DEFAULT_TARGETS = setOf(
            "com.google.android.youtube",              // YouTube
            "com.google.android.apps.youtube.kids",    // YouTube Kids
            "com.roblox.client",                       // Roblox
            "com.mojang.minecraftpe",                  // Minecraft
            "com.supercell.brawlstars",                // Brawl Stars
            "com.netflix.mediaclient",                 // Netflix
        )
    }
}
