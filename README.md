# SillyTavern Android

개인용 Android WebView 앱의 소스 보관 저장소입니다. **공식 SillyTavern 앱이 아닙니다.** 설치용 테스트 APK는 [Releases](https://github.com/foreverharibo-boop/sillytavern-android/releases)에서 받을 수 있습니다.

터먹스 등에서 별도로 실행 중인 SillyTavern 서버에 연결합니다. 이 앱에 SillyTavern 서버 자체가 포함되지는 않습니다.

## 기능

- 서버 주소 연결과 HTTP Basic 로그인 정보 암호화 저장
- 하나의 WebView를 재사용해 앱 복귀 시 불필요한 새로고침 방지
- 사용자가 켜고 끄는 백그라운드 유지 모드와 켜짐 설정 저장
- 새 답장 및 지원되는 Verba 번역 적용 알림
- 설정 → 알림 문구에서 답장·번역 알림의 하단 문구를 각각 편집하고 저장 (제목은 캐릭터 이름 유지)
- 이미지/파일 저장, 검색 가능한 선택 팝업
- 이미지·채팅·로어북 다운로드를 작은 저장창에서 확인하고 다운로드 폴더에 저장. 이미지 미리보기, 파일명 편집, ‘다른 위치에 저장’ 지원
- 간결한 상단바와 하단 설정 카드

현재 소스 버전: **0.1.20-test** (`versionCode 21`).

0.1.20에서는 홈 화면 아이콘과 앱 내부 로고를 보랏빛 행성 디자인으로 교체하고, 알림의 작은 아이콘도 단색 행성 모양으로 맞췄습니다. 기능과 저장된 설정은 기존과 같습니다.

0.1.19부터 서버 재시작 후 명시적으로 `refresh_after_restart=true`를 전달하면 저장된 서버 주소의 웹 화면을 한 번 새로고침합니다. 일반 앱 실행·복귀·답장 알림 클릭에는 적용하지 않습니다. Termux의 `psta`/`exsta`에서 서버 준비 확인 후 사용하는 앱 실행 명령은 다음과 같습니다.

```sh
am start -n dev.silly.flight.prototype/dev.silly.flight.MainActivity --ez refresh_after_restart true
```

처음 실행하는 앱은 한 번만 페이지를 불러오고, 실행 중이던 앱은 새로고침합니다. 이 옵션은 진행 중인 웹 작업을 중단할 수 있으므로 서버를 재시작한 뒤에만 사용합니다.

0.1.18에서는 저장창이 표시된 뒤 중앙으로 이동하지 않도록 첫 표시 전에 크기·중앙 위치를 설정하고, 시스템 테마의 창 진입 애니메이션을 사용하지 않습니다.

저장창에서 ‘저장’을 누르면 다운로드 폴더에 새 파일로 저장합니다. ‘다른 위치에 저장’을 누를 때만 시스템 폴더 선택창을 엽니다. Android 8~9의 바로 저장은 저장 권한이 필요하며, 권한 없이도 다른 위치 선택을 사용할 수 있습니다. 실패한 저장은 준비한 파일을 유지하여 재시도할 수 있습니다. 미리보기만 축소해 표시하고, 실제 파일은 PNG 메타데이터와 JSON/JSONL 내용을 포함해 원본 바이트 그대로 저장합니다.

알림 문구는 앱에 저장되어 재실행 후에도 유지되며, 저장 후 다음 알림부터 적용됩니다. 빈칸은 기본 문구를 사용합니다. ‘기본 문구’ 버튼은 입력칸을 기본값으로 바꾸며, ‘저장’을 눌러야 반영됩니다. 긴 문구는 알림을 펼쳐서 확인할 수 있습니다.

## 개발 환경

- Android Studio 또는 JDK 17 이상
- Android SDK Platform 35 / Build Tools 35.0.0
- Gradle 8.11.1 / Android Gradle Plugin 8.9.2 / Kotlin 2.1.20
- 최소 Android 8.0(API 26), target API 35

`local.properties`에 로컬 SDK 경로를 지정하거나 Android Studio에서 SDK를 설정합니다.

```sh
./gradlew :app:assembleDebug :app:testDebugUnitTest :app:lintDebug
```

APK 출력: `app/build/outputs/apk/debug/app-debug.apk`.

공개 소스에는 개인 서명키가 없습니다. 빌드하면 각 개발 환경의 기본 debug 키를 사용하므로, 다른 키로 서명된 기존 앱 위에 업데이트 설치할 수 없습니다. 기존 개인 설치본의 업데이트에는 그 설치본과 동일한 비공개 서명키가 필요합니다.

## 웹 스크립트 테스트

Node.js와 Playwright가 필요합니다.

```sh
npm install --no-save playwright
npx playwright install chromium
node --test tests/*.test.cjs
```

기존 Chromium을 사용하려면 `POPUP_CHROMIUM` 환경 변수에 실행 파일 경로를 지정합니다.

## 동작 범위

백그라운드 모드는 foreground service와 wake lock, WebView 가시성 보완을 사용합니다. Android의 강제 종료·프로세스/렌더러 종료·기기 절전 정책을 무력화하지 않으며 중단된 생성/번역 요청을 재전송하지 않습니다. 한 번 켠 설정은 직접 끌 때까지 기억하고 앱을 다시 전면으로 열 때 재개합니다. 휴대폰 재부팅 후 자동 실행 기능은 없습니다.

알림은 새 답장 및 지원되는 Verba 최종 번역 메타데이터를 관찰합니다. 확장 버전이나 저장 형식이 달라지면 호환성 확인이 필요합니다. 다운로드는 한 번에 하나, 최대 64MiB이며 외부 사이트의 CORS 제한을 우회하지 않습니다.

앱 데이터·로그인 정보·API 키·서명키는 소스 저장소에 포함하지 않습니다. APK는 릴리스 첨부 파일로 제공합니다. 개인정보나 인증정보를 이슈에 첨부하지 마세요.

## 검증

Debug 빌드, JVM 테스트 44개, Android Lint를 확인합니다. 실제 기기의 백그라운드 동작과 UI는 별도 확인이 필요합니다. 웹 스크립트에는 Node/Chromium 테스트 25개가 포함되어 있습니다. 다운로드 검증은 PNG 원본 바이트, JSON·JSONL 내보내기, 이름 변경·중복 파일 보존·실패한 파일 정리를 포함합니다.

## 관련 프로젝트와 고지

- [SillyTavern](https://github.com/SillyTavern/SillyTavern)
- 의존성 고지: [third-party-notices.txt](app/src/main/assets/third-party-notices.txt)

Gradle Wrapper 파일의 저작권/라이선스 표기는 원본 파일에 유지합니다. 저장소 공개가 추가적인 재배포 라이선스 부여를 뜻하지는 않습니다.
