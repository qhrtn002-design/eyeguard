package com.eyeguard.app

import kotlin.math.abs
import kotlin.math.max

/**
 * 프레임 하나에서 잰 얼굴 크기 값들 (단위: 픽셀).
 *
 * @param irisPx 두 눈 중 더 크게 보이는 홍채의 지름
 * @param irisAgreement 작은 홍채 지름 ÷ 큰 홍채 지름 (0~1). 한쪽이 가려지거나 반사되면 작아진다
 * @param eyeOpenness 두 눈 중 덜 뜬 쪽의 '세로 ÷ 가로' 비율. 찡그리거나 감으면 작아진다
 * @param eyeGapPx 두 홍채 중심 사이 거리 (고개 회전을 반영한 3차원 근사)
 * @param focalPx 카메라 초점거리를 프레임 픽셀로 환산한 값
 */
data class EyeFrame(
    val irisPx: Float,
    val irisAgreement: Float,
    val eyeOpenness: Float,
    val eyeGapPx: Float,
    val focalPx: Float,
)

enum class Source { IRIS, EYES }

data class Estimate(val cm: Float, val source: Source)

/**
 * 홍채 지름으로 거리를 재고, 홍채를 믿기 어려운 프레임에서는 두 눈 사이 거리로 대신 잰다.
 *
 * 두 눈 사이 거리는 사람마다 다르다 (어린이 약 52mm, 어른 약 63mm). 그래서 홍채가 잘 보이는
 * 프레임마다 '두 눈 사이 거리 ÷ 홍채 지름' 비율을 배워 두고, 대체 측정에 그 비율을 쓴다.
 * 이 비율은 거리·카메라와 상관없는 그 사람의 얼굴 비율이라 자로 보정할 필요가 없다.
 *
 * 안드로이드에 의존하지 않는 순수 계산이라 단위 테스트로 검증한다.
 */
class DistanceEstimator(ratio: Float = 0f, samples: Int = 0) {

    /** 배운 '두 눈 사이 거리 ÷ 홍채 지름' 비율. 아직 못 배웠으면 0 */
    var ratio: Float = if (ratio in PLAUSIBLE_RATIO) ratio else 0f
        private set

    /** 비율을 배운 프레임 수 (상한 있음) */
    var samples: Int = if (this.ratio > 0f) samples.coerceIn(0, MAX_SAMPLES) else 0
        private set

    val learned: Boolean get() = samples >= MIN_SAMPLES

    /** 학습 진행률 0~1 (화면 표시용) */
    val progress: Float get() = (samples.toFloat() / MIN_SAMPLES).coerceAtMost(1f)

    fun estimate(f: EyeFrame): Estimate? {
        if (f.focalPx <= 0f) return null
        val irisOk = f.irisPx >= MIN_IRIS_PX &&
            f.irisAgreement >= MIN_IRIS_AGREEMENT &&
            f.eyeOpenness >= MIN_EYE_OPENNESS
        val eyeCm = eyeDistanceCm(f)

        if (irisOk) {
            val irisCm = f.focalPx * IRIS_MM / f.irisPx / 10f
            // 이미 배운 비율과 크게 어긋나면 이번 홍채 값이 튄 것으로 보고 버린다
            if (learned && eyeCm != null && abs(irisCm / eyeCm - 1f) > MAX_DISAGREEMENT) {
                return Estimate(eyeCm, Source.EYES)
            }
            if (f.eyeGapPx > 0f) learn(f.eyeGapPx / f.irisPx)
            return Estimate(irisCm, Source.IRIS)
        }
        return eyeCm?.let { Estimate(it, Source.EYES) }
    }

    /** 두 눈 사이 거리로 잰 거리. 아직 못 배웠으면 평균 비율을 쓴다. */
    private fun eyeDistanceCm(f: EyeFrame): Float? {
        if (f.eyeGapPx <= 0f) return null
        val r = if (ratio > 0f) ratio else DEFAULT_RATIO
        return f.focalPx * IRIS_MM * r / f.eyeGapPx / 10f
    }

    private fun learn(frameRatio: Float) {
        if (frameRatio !in PLAUSIBLE_RATIO) return
        // 처음에는 단순 평균으로 빠르게 모으고, 충분히 모은 뒤에는 천천히 따라간다
        // (같은 폰을 다른 아이가 써도 시간이 지나면 그 아이에게 맞춰진다)
        val alpha = max(1f / (samples + 1), MIN_ALPHA)
        ratio = if (ratio > 0f) ratio + alpha * (frameRatio - ratio) else frameRatio
        if (samples < MAX_SAMPLES) samples++
    }

    companion object {
        /** 사람 홍채의 평균 가로 지름(mm). 두 살 무렵부터 어른과 거의 같고 개인차는 약 ±0.5mm */
        const val IRIS_MM = 11.7f

        /** 아직 배우지 못했을 때 쓰는 비율: 두 눈 사이 약 58mm ÷ 홍채 11.7mm */
        const val DEFAULT_RATIO = 5.0f

        /** 두 눈 사이 41~76mm에 해당. 이 밖은 잘못 잰 것으로 본다 */
        val PLAUSIBLE_RATIO = 3.5f..6.5f

        /** 홍채가 이보다 작게 보이면(멀거나 저해상도) 1픽셀 오차가 커서 믿지 않는다 */
        const val MIN_IRIS_PX = 6f
        const val MIN_IRIS_AGREEMENT = 0.75f
        const val MIN_EYE_OPENNESS = 0.12f

        /** 배운 비율과 홍채 측정이 이 비율 이상 어긋나면 홍채 값을 버린다 */
        const val MAX_DISAGREEMENT = 0.25f

        /** 이만큼 배워야 배운 비율을 믿는다 (초당 약 6프레임이라 몇 초면 된다) */
        const val MIN_SAMPLES = 30
        private const val MAX_SAMPLES = 10_000
        private const val MIN_ALPHA = 0.01f
    }
}
