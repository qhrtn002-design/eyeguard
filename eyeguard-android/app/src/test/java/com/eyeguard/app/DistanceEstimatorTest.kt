package com.eyeguard.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DistanceEstimatorTest {

    private val focalPx = 480f   // 640×480 프레임, 초점거리 비율 0.75
    private val iris = DistanceEstimator.IRIS_MM

    /** 실제 거리(cm)와 두 눈 사이 거리(mm)로 카메라에 보일 픽셀 값을 만든다 */
    private fun frame(
        cm: Float,
        eyeGapMm: Float = 52f,
        openness: Float = 0.3f,
        agreement: Float = 1f,
        irisScale: Float = 1f,   // 홍채 측정이 튈 때 흉내
    ): EyeFrame {
        val mm = cm * 10f
        return EyeFrame(
            irisPx = focalPx * iris / mm * irisScale,
            irisAgreement = agreement,
            eyeOpenness = openness,
            eyeGapPx = focalPx * eyeGapMm / mm,
            focalPx = focalPx,
        )
    }

    @Test fun 홍채가_또렷하면_홍채로_정확히_잰다() {
        val e = DistanceEstimator().estimate(frame(30f))!!
        assertEquals(Source.IRIS, e.source)
        assertEquals(30f, e.cm, 0.01f)
    }

    @Test fun 홍채가_잘_보이는_동안_두_눈_사이_비율을_배운다() {
        val est = DistanceEstimator()
        repeat(DistanceEstimator.MIN_SAMPLES) { est.estimate(frame(25f + it % 10, eyeGapMm = 52f)) }
        assertTrue(est.learned)
        assertEquals(52f / iris, est.ratio, 0.001f)
    }

    @Test fun 찡그리면_배운_비율로_두_눈_사이_거리로_잰다() {
        val est = DistanceEstimator()
        repeat(40) { est.estimate(frame(30f, eyeGapMm = 63f)) }   // 어른 얼굴을 익힘
        val e = est.estimate(frame(20f, eyeGapMm = 63f, openness = 0.05f))!!
        assertEquals(Source.EYES, e.source)
        assertEquals(20f, e.cm, 0.01f)
    }

    @Test fun 배운_비율과_크게_어긋나는_홍채값은_버리고_학습도_안_한다() {
        val est = DistanceEstimator()
        repeat(40) { est.estimate(frame(30f)) }
        val before = est.ratio
        // 안경 반사로 홍채가 40% 크게 잡힌 프레임
        val e = est.estimate(frame(30f, irisScale = 1.4f))!!
        assertEquals(Source.EYES, e.source)
        assertEquals(30f, e.cm, 0.01f)
        assertEquals(before, est.ratio, 0f)
    }

    @Test fun 홍채가_너무_작게_보이면_믿지_않는다() {
        val est = DistanceEstimator()
        // 480 × 11.7 / 1000mm ≈ 5.6px < 6px
        val e = est.estimate(frame(100f))!!
        assertEquals(Source.EYES, e.source)
    }

    @Test fun 아직_못_배웠으면_평균_비율로_대신_잰다() {
        val est = DistanceEstimator()
        val e = est.estimate(frame(30f, eyeGapMm = 58.5f, agreement = 0.5f))!!
        assertEquals(Source.EYES, e.source)
        assertEquals(30f, e.cm, 0.1f)
        assertFalse(est.learned)
    }

    @Test fun 말이_안_되는_비율은_배우지_않는다() {
        val est = DistanceEstimator()
        est.estimate(frame(30f, eyeGapMm = 120f))
        assertEquals(0f, est.ratio, 0f)
    }

    @Test fun 저장된_값이_엉터리면_무시한다() {
        val est = DistanceEstimator(ratio = 42f, samples = 500)
        assertEquals(0f, est.ratio, 0f)
        assertFalse(est.learned)
    }

    @Test fun 눈이_안_보이면_결과가_없다() {
        val est = DistanceEstimator()
        assertNull(est.estimate(EyeFrame(0f, 0f, 0f, 0f, focalPx)))
    }
}
