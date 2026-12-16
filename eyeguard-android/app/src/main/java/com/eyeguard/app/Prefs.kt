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

    /**
     * 선택 사항인 '30cm 미세 조정'으로 구한 배율. 기본값 1이면 홍채 크기만으로 잰다.
     * 예전 두 눈 사이 거리 방식의 보정값("calibration")과 섞이지 않도록 새 키를 쓴다.
     */
    var calibration: Float
        get() = sp.getFloat("calibrationIris", 1f)
        set(v) = sp.edit().putFloat("calibrationIris", v).apply()

    /** 자동으로 배운 '두 눈 사이 거리 ÷ 홍채 지름' 비율. 0이면 아직 못 배움 */
    var eyeIrisRatio: Float
        get() = sp.getFloat("eyeIrisRatio", 0f)
        set(v) = sp.edit().putFloat("eyeIrisRatio", v).apply()

    var eyeIrisSamples: Int
        get() = sp.getInt("eyeIrisSamples", 0)
        set(v) = sp.edit().putInt("eyeIrisSamples", v).apply()

    /**
     * 켜면 대상 앱을 쓰는 중에 얼굴이 몇 초 동안 안 보일 때도 흐린다.
     * 손가락으로 카메라를 가리거나 폰을 비스듬히 들어 피하는 것을 막는다.
     */
    var blurWhenNoFace: Boolean
        get() = sp.getBoolean("blurWhenNoFace", true)
        set(v) = sp.edit().putBoolean("blurWhenNoFace", v).apply()

    /** 켜면 홈 화면을 뺀 모든 앱에서 작동 */
    var allApps: Boolean
        get() = sp.getBoolean("allApps", false)
        set(v) = sp.edit().putBoolean("allApps", v).apply()

    var targets: Set<String>
        get() = sp.getStringSet("targets", DEFAULT_TARGETS)!!.toSet()
        set(v) = sp.edit().putStringSet("targets", v).apply()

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
