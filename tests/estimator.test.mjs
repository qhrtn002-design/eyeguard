// 실행: node --test tests/
import { test } from "node:test";
import assert from "node:assert/strict";
import { DistanceEstimator, IRIS_MM, MIN_SAMPLES, measureFrame } from "../eyeguard/estimator.js";

const focalPx = 480;
const near = (a, b, eps) => assert.ok(Math.abs(a - b) <= eps, `${a} ≉ ${b}`);

function frame(cm, { eyeGapMm = 52, openness = 0.3, agreement = 1, irisScale = 1 } = {}) {
  const mm = cm * 10;
  return {
    irisPx: focalPx * IRIS_MM / mm * irisScale,
    irisAgreement: agreement,
    eyeOpenness: openness,
    eyeGapPx: focalPx * eyeGapMm / mm,
    focalPx,
  };
}

test("홍채가 또렷하면 홍채로 정확히 잰다", () => {
  const e = new DistanceEstimator().estimate(frame(30));
  assert.equal(e.source, "iris");
  near(e.cm, 30, 0.01);
});

test("홍채가 잘 보이는 동안 두 눈 사이 비율을 배운다", () => {
  const est = new DistanceEstimator();
  for (let i = 0; i < MIN_SAMPLES; i++) est.estimate(frame(25 + i % 10));
  assert.ok(est.learned);
  near(est.ratio, 52 / IRIS_MM, 0.001);
});

test("찡그리면 배운 비율로 두 눈 사이 거리로 잰다", () => {
  const est = new DistanceEstimator();
  for (let i = 0; i < 40; i++) est.estimate(frame(30, { eyeGapMm: 63 }));
  const e = est.estimate(frame(20, { eyeGapMm: 63, openness: 0.05 }));
  assert.equal(e.source, "eyes");
  near(e.cm, 20, 0.01);
});

test("배운 비율과 크게 어긋나는 홍채값은 버리고 학습도 안 한다", () => {
  const est = new DistanceEstimator();
  for (let i = 0; i < 40; i++) est.estimate(frame(30));
  const before = est.ratio;
  const e = est.estimate(frame(30, { irisScale: 1.4 }));
  assert.equal(e.source, "eyes");
  near(e.cm, 30, 0.01);
  assert.equal(est.ratio, before);
});

test("홍채가 너무 작게 보이면 믿지 않는다", () => {
  assert.equal(new DistanceEstimator().estimate(frame(100)).source, "eyes");
});

test("말이 안 되는 비율은 배우지 않고, 저장된 엉터리 값도 무시한다", () => {
  const est = new DistanceEstimator();
  est.estimate(frame(30, { eyeGapMm: 120 }));
  assert.equal(est.ratio, 0);
  const bad = new DistanceEstimator(42, 500);
  assert.equal(bad.ratio, 0);
  assert.equal(bad.learned, false);
});

test("measureFrame: 랜드마크에서 홍채·눈 사이·눈 뜸 정도를 뽑는다", () => {
  const lm = Array.from({ length: 478 }, () => ({ x: 0.5, y: 0.5, z: 0 }));
  const put = (i, x, y) => { lm[i] = { x, y, z: 0 }; };
  const w = 640, h = 480;
  // 홍채 두 개: 중심 간격 128px, 지름 가로 20px·세로 20px
  for (const [c, cx] of [[468, 0.4], [473, 0.6]]) {
    put(c, cx, 0.5);
    put(c + 1, cx + 10 / w, 0.5); put(c + 3, cx - 10 / w, 0.5);
    put(c + 2, cx, 0.5 - 10 / h); put(c + 4, cx, 0.5 + 10 / h);
  }
  // 눈: 가로 60px, 세로 18px → 뜸 정도 0.3
  for (const [o, i, u, l, cx] of [[33, 133, 159, 145, 0.4], [263, 362, 386, 374, 0.6]]) {
    put(o, cx - 30 / w, 0.5); put(i, cx + 30 / w, 0.5);
    put(u, cx, 0.5 - 9 / h); put(l, cx, 0.5 + 9 / h);
  }
  const f = measureFrame(lm, w, h, focalPx);
  near(f.irisPx, 20, 1e-6);
  near(f.eyeGapPx, 128, 1e-6);
  near(f.eyeOpenness, 0.3, 1e-6);
  assert.equal(f.irisAgreement, 1);
  assert.equal(measureFrame(lm.slice(0, 468), w, h, focalPx), null);
});
