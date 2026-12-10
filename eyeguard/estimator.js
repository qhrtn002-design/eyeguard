// 홍채 지름으로 거리를 재고, 홍채를 믿기 어려운 프레임에서는 두 눈 사이 거리로 대신 잰다.
// 안드로이드 앱의 DistanceEstimator.kt와 같은 규칙이다. (tests/estimator.test.mjs로 검증)
//
// 두 눈 사이 거리는 사람마다 다르다 (어린이 약 52mm, 어른 약 63mm). 그래서 홍채가 잘 보이는
// 프레임마다 '두 눈 사이 거리 ÷ 홍채 지름' 비율을 배워 두고, 대체 측정에 그 비율을 쓴다.

export const IRIS_MM = 11.7;            // 사람 홍채 평균 지름. 두 살 무렵부터 어른과 거의 같고 개인차 약 ±0.5mm
export const DEFAULT_RATIO = 5.0;       // 아직 못 배웠을 때: 두 눈 사이 약 58mm ÷ 홍채 11.7mm
export const MIN_SAMPLES = 30;          // 이만큼 배워야 배운 비율을 믿는다

const RATIO_MIN = 3.5, RATIO_MAX = 6.5; // 두 눈 사이 41~76mm. 밖이면 잘못 잰 것
const MIN_IRIS_PX = 6;                  // 홍채가 이보다 작게 보이면 1픽셀 오차가 너무 크다
const MIN_IRIS_AGREEMENT = 0.75;        // 양쪽 홍채 크기가 이만큼은 비슷해야 한다
const MIN_EYE_OPENNESS = 0.12;          // 눈 '세로 ÷ 가로'가 이보다 작으면 찡그리거나 감은 것
const MAX_DISAGREEMENT = 0.25;          // 배운 비율과 이 이상 어긋나면 홍채 값이 튄 것
const MAX_SAMPLES = 10000;
const MIN_ALPHA = 0.01;

const plausible = r => r >= RATIO_MIN && r <= RATIO_MAX;

export class DistanceEstimator {
  constructor(ratio = 0, samples = 0) {
    this.ratio = plausible(ratio) ? ratio : 0;
    this.samples = this.ratio > 0 ? Math.min(Math.max(samples | 0, 0), MAX_SAMPLES) : 0;
  }

  get learned() { return this.samples >= MIN_SAMPLES; }
  get progress() { return Math.min(1, this.samples / MIN_SAMPLES); }

  /**
   * @param {{irisPx:number, irisAgreement:number, eyeOpenness:number, eyeGapPx:number, focalPx:number}} f
   * @returns {{cm:number, source:"iris"|"eyes"} | null}
   */
  estimate(f) {
    if (!(f.focalPx > 0)) return null;
    const irisOk = f.irisPx >= MIN_IRIS_PX &&
      f.irisAgreement >= MIN_IRIS_AGREEMENT &&
      f.eyeOpenness >= MIN_EYE_OPENNESS;
    const eyeCm = this.#eyeDistanceCm(f);

    if (irisOk) {
      const irisCm = f.focalPx * IRIS_MM / f.irisPx / 10;
      if (this.learned && eyeCm != null && Math.abs(irisCm / eyeCm - 1) > MAX_DISAGREEMENT) {
        return { cm: eyeCm, source: "eyes" };
      }
      if (f.eyeGapPx > 0) this.#learn(f.eyeGapPx / f.irisPx);
      return { cm: irisCm, source: "iris" };
    }
    return eyeCm == null ? null : { cm: eyeCm, source: "eyes" };
  }

  #eyeDistanceCm(f) {
    if (!(f.eyeGapPx > 0)) return null;
    const r = this.ratio > 0 ? this.ratio : DEFAULT_RATIO;
    return f.focalPx * IRIS_MM * r / f.eyeGapPx / 10;
  }

  #learn(frameRatio) {
    if (!plausible(frameRatio)) return;
    // 처음엔 단순 평균으로 빠르게, 충분히 모은 뒤엔 천천히 따라간다
    const alpha = Math.max(1 / (this.samples + 1), MIN_ALPHA);
    this.ratio = this.ratio > 0 ? this.ratio + alpha * (frameRatio - this.ratio) : frameRatio;
    if (this.samples < MAX_SAMPLES) this.samples++;
  }
}

// MediaPipe 얼굴 랜드마크 478개 중 쓰는 점들
const IRIS_A = 468, IRIS_B = 473;                 // 각 홍채 중심 (+1~+4가 가장자리)
const EYE_A = [33, 133, 159, 145];                // 눈꼬리 바깥, 안쪽, 윗눈꺼풀, 아랫눈꺼풀
const EYE_B = [263, 362, 386, 374];

/** 랜드마크(0~1 정규화 좌표)에서 픽셀 단위 측정값을 뽑는다. 홍채 점이 없으면 null */
export function measureFrame(lm, w, h, focalPx) {
  if (!lm || lm.length < 478) return null;
  const d = (a, b) => Math.hypot((lm[a].x - lm[b].x) * w, (lm[a].y - lm[b].y) * h);
  // 가로·세로 지름 중 큰 값: 고개를 돌리면 가로가, 숙이면 세로가 줄어든다
  const iris = c => Math.max(d(c + 1, c + 3), d(c + 2, c + 4));
  const openness = ([outer, inner, upper, lower]) => {
    const width = d(outer, inner);
    return width > 0 ? d(upper, lower) / width : 0;
  };
  const a = iris(IRIS_A), b = iris(IRIS_B);
  const irisPx = Math.max(a, b);
  if (!(irisPx > 0)) return null;
  // z(깊이)는 x와 같은 척도라 함께 쓰면 고개를 옆으로 돌린 것을 대부분 되돌린다
  const dx = (lm[IRIS_A].x - lm[IRIS_B].x) * w;
  const dy = (lm[IRIS_A].y - lm[IRIS_B].y) * h;
  const dz = ((lm[IRIS_A].z ?? 0) - (lm[IRIS_B].z ?? 0)) * w;
  return {
    irisPx,
    irisAgreement: Math.min(a, b) / irisPx,
    eyeOpenness: Math.min(openness(EYE_A), openness(EYE_B)),
    eyeGapPx: Math.hypot(dx, dy, dz),
    focalPx,
  };
}
