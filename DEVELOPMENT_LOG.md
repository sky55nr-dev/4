# 개발 기록

## 환경과 구현

- Windows에서 JDK 17.0.2, Gradle 8.9, Android SDK Platform 35, Build Tools 34.0.0, Platform Tools 37.0.1을 확인했다. Gradle Wrapper 8.9를 생성했다.
- Kotlin 앱과 매니페스트를 작성했다. 최소 및 대상 API는 30이다. 외부 전력 감시, 알림, 타이머, 부팅 후 시작, 설정 저장, 접근성 종료, 홈 바로가기와 한국어 UI를 연결했다.
- 짧은 전력 차단은 종료 지연과 재공급 취소로 처리한다. 최초 감시 시 전력이 이미 차단되어 있으면 자동 종료를 예약하지 않는다. 같은 부팅 내 서비스 재시작 시 기존 예약을 복원한다.
- 종료 작업은 시스템 전원 메뉴를 연 뒤 활성 시스템 창에 있는 전원 끄기 후보를 판별한다. 한국어, 영어, 중국어 라벨을 지원한다. 확인 창을 구분하고 제한 시간 내에 식별이 되지 않으면 중단한다. 자동 종료 요청 직전과 각 버튼 클릭 직전에 외부 전력을 다시 확인한다.
- 앱에 인터넷 권한을 선언하지 않았다. PC에서는 Maven Central 및 Google Maven 접속이 차단되어 설치된 Gradle 캐시로 오프라인 빌드를 진행했다.

## 빌드 검증

- Gradle Wrapper에서 `:app:assembleDebug`와 `:app:testDebugUnitTest`가 성공했다. JVM 테스트 9개가 통과했다. 만료 및 중복 방지, 재공급과 재차단, 취소, 서비스 재시작 시 타이머 복원, 전력 상태 최종 확인을 검증했다.
- 오프라인 캐시에 없는 Kotlin 도구는 빌드 세션에서 클래스 경로 스냅샷을 끄고 캐시된 컴파일러 의존성을 사용해 처리했다. 프로젝트에 별도 오프라인 의존성 설정을 추가하지 않았다. 개발용 키로 서명했다.
- 컴파일 경고는 SDK 35의 시스템 바 색상 설정 API 사용 중단 경고 2건이다. 대상인 Android 11에서 다크 시스템 바 색상을 설정하기 위해 유지했다. 오프라인 빌드 설정에는 Kotlin 클래스 경로 스냅샷 경고, Gradle 실행에는 SDK 분석 설정 폴더 접근 경고가 있었다.
- `:app:lintDebug`는 로컬 캐시에 `com.android.tools.lint:lint-gradle:31.7.3`이 없고 원격 저장소에 연결할 수 없어 완료하지 못했다.
- `apk/P11PowerManager.apk`의 APK v2 서명과 ZIP 정렬을 검증했다. AAPT로 앱 ID `com.p11powermanager`, 최소 및 대상 API 30, 인터넷 권한 미선언을 확인했다.
- APK SHA-256은 `D1501AC4CE6A25C3243CC3EB3EB93ECEFB4B9E92EBD79B225CF7B0A5EC3BCBCE`다.

## 실기기 확인 대기

- 이 세션의 ADB가 `\.android` 폴더를 만들지 못해 `adb devices -l` 명령이 실패했다. Windows 연결 장치 목록에서도 Lenovo 또는 Android 디버그 장치를 확인하지 못했다.
- TB-J606F에 설치하거나 실제 전원 종료를 실행하지 않았다. 잠금 화면, 절전 상태, 부팅 브로드캐스트, 홈 바로가기 고정·실행, 언어별 Lenovo 메뉴 노출과 실제 종료를 기기에서 검증해야 한다.

## 구현 참조

- [Android AccessibilityService API](https://developer.android.com/reference/android/accessibilityservice/AccessibilityService.html)
- [Android AlarmManager API](https://developer.android.com/reference/android/app/AlarmManager)
- [Android AOSP 전원 메뉴 구현](https://android.googlesource.com/platform/frameworks/base/%2B/d28f0c8c78a8aac37ae7e66d4a737f8ed45aecf7/packages/SystemUI/src/com/android/systemui/globalactions/GlobalActionsDialog.java)
