# 눈지킴이 (안드로이드 테스트 버전)

유튜브·게임 같은 앱을 쓰는 동안 전면 카메라로 얼굴과 화면 사이 거리를 재서,
기준(기본 30cm)보다 가까우면 화면 전체를 뿌옇게 흐리는 앱입니다.

## 휴대폰에 설치하는 방법

1. **Android Studio 설치**: https://developer.android.com/studio 에서 받아 설치합니다. (Java·SDK가 함께 설치돼요)
2. Android Studio에서 **Open** → 이 `eyeguard-android` 폴더를 선택합니다.
   처음 열 때 필요한 라이브러리를 내려받느라 몇 분 걸립니다. 버전 업그레이드를 권하는 알림이 떠도 우선 무시해도 됩니다.
3. **휴대폰 준비**
   - 설정 → 휴대전화 정보 → 소프트웨어 정보 → **빌드번호를 7번 연속 탭** → 개발자 모드 켜짐
   - 설정 → 개발자 옵션 → **USB 디버깅** 켜기
   - USB 케이블로 노트북과 연결하고 휴대폰에 뜨는 "USB 디버깅 허용"을 누릅니다.
4. Android Studio 위쪽에 휴대폰 이름이 보이면 ▶ **Run** 버튼을 누릅니다. 휴대폰에 '눈지킴이'가 설치되고 실행돼요.

## 처음 실행할 때

1. 화면의 권한 버튼 3개를 차례로 눌러 허용합니다.
   - 카메라
   - 다른 앱 위에 표시 (목록에서 눈지킴이 → 켜기)
   - 사용 정보 접근 (목록에서 눈지킴이 → 켜기)
2. **지키기 시작**을 누릅니다. 이 화면에서 실시간 거리가 보이면 정상입니다.
3. 따로 보정할 필요는 없어요. 더 정확하게 하고 싶으면 자로 얼굴과 화면을 30cm 떨어뜨리고 **30cm 미세 조정**을 누릅니다.
4. 유튜브를 켜고 화면에 얼굴을 가까이 대 보세요. 화면이 뿌옇게 변하고, 멀어지면 돌아옵니다.

## 구조

| 파일 | 하는 일 |
|---|---|
| `GuardService.kt` | 상시 실행 서비스. 1초마다 맨 앞 앱을 확인해 선택한 앱일 때만 카메라를 켬 |
| `ForegroundAppWatcher.kt` | 사용 정보 접근 권한으로 지금 쓰는 앱 알아내기 |
| `FaceDistanceAnalyzer.kt` | MediaPipe로 홍채 지름을 재서 거리(cm) 계산 |
| `DistanceEstimator.kt` | 홍채를 믿기 어려운 프레임은 스스로 배운 두 눈 사이 비율로 대신 계산 (단위 테스트 있음) |
| `BlurOverlay.kt` | 다른 앱 위에 뿌연 막 + 안내 문구 그리기 |
| `MainActivity.kt` | 권한, 기준 거리, 미세 조정, 적용할 앱 설정 화면 |
| `Prefs.kt` | 설정 저장. 기본 대상 앱 목록도 여기 있음 |

## 알아둘 점

- **흐림 효과**: Android 12 이상에서 기기가 지원하면 진짜 블러, 아니면 반투명 안개 막이 깔립니다.
- **터치**: 흐려진 상태에서도 아래 앱이 터치는 받습니다. 아예 막고 싶으면 `BlurOverlay.kt`에서 `FLAG_NOT_TOUCHABLE`을 빼면 됩니다.
- **카메라 표시등**: 대상 앱을 쓰는 동안 상단에 초록 점(카메라 사용 중)이 보이는 건 안드로이드의 정상 동작입니다.
- **배터리**: 대상 앱이 앞에 있을 때만 카메라를 켜고 초당 6~7번만 분석합니다. 삼성 등 일부 기기는 배터리 최적화로 서비스를 끌 수 있으니 설정 → 앱 → 눈지킴이 → 배터리 → **제한 없음**으로 두세요.
- **재부팅**: Android 14부터 부팅 직후 카메라 서비스를 자동으로 켤 수 없어서, 재부팅 후에는 앱을 한 번 열고 '지키기 시작'을 눌러야 합니다.
- **정확도**: 홍채 지름(평균 11.7mm, 개인차 약 ±0.5mm)을 기준으로 계산해서 나이와 상관없이 보정 없이 잴 수 있습니다. 홍채 개인차로 생기는 오차는 약 ±4%(30cm에서 ±1.3cm)이고, 실제 기기별 정확도는 아직 측정 전입니다. 기기의 카메라 초점거리 정보가 부정확한 일부 기기에서는 30cm 미세 조정이 도움이 돼요.
- **대체 측정**: 찡그리거나 안경에 빛이 반사되거나 멀어서 홍채가 작게 보이면, 두 눈 사이 거리로 대신 잽니다. 두 눈 사이 거리는 사람마다 달라서, 홍채가 잘 보일 때 그 사람의 '두 눈 사이 ÷ 홍채' 비율을 몇 초 만에 스스로 배워 둡니다. 설정 화면 거리 아래에 지금 어떤 방식으로 재는지 표시돼요.
- **아이폰**: iOS는 다른 앱 위에 화면을 덮는 것을 허용하지 않아 같은 방식으로 만들 수 없습니다.

## 명령줄 빌드와 테스트

Android Studio 없이도 JDK 17 이상만 있으면 빌드할 수 있어요. (Gradle은 `gradlew`가 알아서 받습니다)

```powershell
cd eyeguard-android
.\gradlew.bat testDebugUnitTest assembleDebug   # 단위 테스트 + 테스트용 APK
python ..\scripts\check_16kb.py app\build\outputs\apk\debug\app-debug.apk   # 16KB 페이지 호환 검사
```

GitHub에 push하면 같은 검사가 자동으로 돌고, 테스트용 APK가 Actions 실행 결과에 첨부됩니다.

## 구글 플레이용 릴리스 빌드

1. 서명 키를 **한 번만** 만듭니다. 비밀번호는 직접 정하세요.
   ```powershell
   keytool -genkeypair -v -keystore eyeguard-release.jks -alias eyeguard -keyalg RSA -keysize 4096 -validity 10000
   ```
2. `eyeguard-android/keystore.properties` 파일을 만듭니다. (저장소에 올라가지 않아요)
   ```properties
   storeFile=eyeguard-release.jks
   storePassword=정한 비밀번호
   keyAlias=eyeguard
   keyPassword=정한 비밀번호
   ```
3. `.\gradlew.bat bundleRelease` → `app/build/outputs/bundle/release/app-release.aab`를 Play Console에 올립니다.

> ⚠️ 키 파일(`.jks`)과 비밀번호를 잃어버리면 앱을 다시는 업데이트할 수 없어요. 클라우드 등 안전한 곳에 따로 백업하세요.
> Play App Signing을 쓰면 이 키는 '업로드 키'가 되어, 잃어버려도 구글에 재설정을 요청할 수 있습니다.
