# Duo Flip Live

Galaxy Z Flip 6를 접고 펼칠 때, 힌지 각도를 따라 실제 화면이 함께 접히는 애니메이션 앱입니다. iPhone Duo의 애니메이션에서 영감을 받았습니다. 앱에는 **Duo Flip**으로 표시됩니다.

**[최신 버전 다운로드](https://github.com/8dia479/duo-flip-live/releases/latest)** · [English](#english)

## 주요 기능

- 내부 화면과 커버 화면 모두에서 힌지 각도를 따라 움직이는 실시간 효과
- 다 닫기 전에 커버 화면이 켜지도록, 접는 동안 두 화면을 함께 켜는 기능 (설정에서 끌 수 있음)
- 잠금 화면에서도 작동 (PIN 입력 화면과 보안 앱은 캡처하지 않음)
- 런처나 배경화면을 바꾸지 않고 One UI와 일반 앱 위에서 작동

## 필요한 것

- **Galaxy Z Flip 6 (SM-F741)**. 다른 Flip 모델은 확인되지 않았습니다.
- Android 14 이상
- [Shizuku](https://shizuku.rikka.app/). 힌지 센서와 화면 캡처에 필요하며, 보통 재부팅할 때마다 다시 실행해야 합니다.

## 설치

1. [Releases](https://github.com/8dia479/duo-flip-live/releases)에서 APK를 받아 설치합니다.
2. Shizuku를 실행하고 Duo Flip에 권한을 허용합니다.
3. 앱 안내에 따라 접근성 서비스를 켭니다. "제한된 설정"으로 막히면 **설정 → 애플리케이션 → Duo Flip → ⋮ → 제한된 설정 허용**을 먼저 누르세요.
4. 앱에서 애니메이션을 켭니다.

## 알려진 제한

- 닫은 직후 길게는 2초 정도 커버 터치 위치가 어긋날 수 있습니다.
- 화면이 켜지고 꺼지는 시점은 One UI가 정하므로, 전환 순간에 짧은 깜빡임이 보일 수 있습니다.
- 삼성 비공개 기능을 사용하므로 One UI 업데이트 후 작동하지 않을 수 있습니다.

문제가 있으면 접었다 편 직후 **고급 진단 → 오류 로그 복사**로 로그를 확인하세요. 공유하기 전에 내용을 살펴보세요.

## 개인정보

캡처한 화면은 효과를 그리는 데만 쓰고 저장하거나 전송하지 않습니다. 앱에는 인터넷 권한이 없습니다. 자세한 내용은 [PRIVACY.md](PRIVACY.md)를 참고하세요.

## English

A live, hinge-driven folding animation for the **Galaxy Z Flip 6**, inspired by the iPhone Duo. It runs on both the inner and cover screens, and on the lock screen, over One UI and ordinary apps. The app appears as **Duo Flip**.

**Requirements:** Galaxy Z Flip 6 (SM-F741), Android 14 or later, and [Shizuku](https://shizuku.rikka.app/). Other Flip models are untested.

**Setup:** install the APK from [Releases](https://github.com/8dia479/duo-flip-live/releases), authorize Duo Flip in Shizuku, enable its accessibility service, then turn the animation on.

**Known limits:** cover touches can be misplaced for up to about two seconds after closing, panel switches can flicker briefly, and One UI updates may break it. Captured frames stay in memory and are never saved or sent.

## 출처 / Credits

[Duo Fold Live](https://github.com/joeconsorti/duo-fold-live) (Joe Consorti)를 Flip 6용으로 고친 비공식 포크입니다. An unofficial Flip 6 fork of that Galaxy Z Fold 8 app. 셰이더와 센서 보간의 출처는 [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md)에 있습니다.

[MIT License](LICENSE). Samsung, Apple과 관련이 없습니다. Not affiliated with Samsung or Apple.
