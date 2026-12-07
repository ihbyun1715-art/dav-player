# DAV 플레이어

Synology·QNAP NAS의 **WebDAV**에 바로 붙어서 음악과 영상을 스트리밍 재생하는 안드로이드 앱입니다.
파일을 내려받지 않고 폴더를 탐색하면서 곧바로 재생합니다.

## 설치

[Releases → 최신 빌드](../../releases/tag/latest)에서 `dav-player.apk`를 휴대폰으로 받아 설치하세요.
(`main` 브랜치에 커밋할 때마다 GitHub Actions가 새 APK를 자동으로 만듭니다.)

## 기능

**공통**
- 여러 WebDAV 서버 등록 (비밀번호는 기기 안에 암호화 저장)
- 폴더 탐색, `2화 < 10화` 순서를 지키는 자연 정렬, Synology 숨김 폴더(`@eaDir`, `#recycle`) 자동 숨김
- 자체 서명 인증서를 쓰는 NAS용 '자체 서명 인증서 허용' (서버별로 켬)

**음악**
- 백그라운드 재생, 알림창·잠금화면·블루투스 버튼 제어
- 폴더 단위 재생목록, 셔플, 전체/한 곡 반복, 재생목록에서 곡 선택
- 음원 태그(제목·아티스트·앨범·앨범아트) 표시, 없으면 폴더의 `cover.jpg`/`folder.jpg` 사용
- 이어폰을 뽑으면 자동 일시정지

**영상**
- 같은 폴더의 외부 자막 자동 연결: `srt`, `smi`, `ass`, `ssa`, `vtt`
  - 한국 자막에 흔한 **EUC-KR(CP949)** 인코딩 자동 감지
  - **SMI(SAMI)** 를 자동 변환, 한/영 자막이 함께 든 SMI는 트랙을 나눠 선택 가능
- MKV 내장 자막·음성 트랙 선택 (하단 자막 버튼 / 톱니바퀴 메뉴)
- 재생 속도 0.25x ~ 2x (톱니바퀴 메뉴)
- 이어보기: 마지막 위치를 기억해 다음에 그 자리부터 재생
- 폴더 안 다음 영상 자동 재생, 10초 앞/뒤 이동

## Synology NAS 설정

1. **패키지 센터 → WebDAV Server** 설치
2. WebDAV Server 실행 → **HTTPS 활성화(포트 5006)** 권장. 집 안에서만 쓸 거라면 HTTP(5005)도 가능
3. 앱에서 **서버 추가**
   - 주소: `https://내nas.synology.me:5006` (외부) 또는 `http://192.168.0.10:5005` (집 안)
   - 주소 뒤에 공유 폴더를 붙이면 그 폴더부터 열립니다: `https://…:5006/music`
   - DSM 계정의 사용자 이름·비밀번호 입력
4. DDNS + Let's Encrypt 인증서를 쓰면 그대로 연결됩니다. 자체 서명 인증서라면
   서버 편집에서 '자체 서명 인증서 허용'을 켜거나, NAS 인증서를 휴대폰에 설치하세요.

외부에서 접속하려면 공유기에서 5006 포트를 포워딩하거나 Synology QuickConnect가 아닌
DDNS 주소를 사용해야 합니다. (QuickConnect는 WebDAV를 중계하지 않습니다.)

## 알려진 제약

- 음성 코덱은 FFmpeg 디코더(Jellyfin 빌드)로 AC3·E-AC3·DTS·TrueHD 등까지 재생합니다.
  영상 코덱은 휴대폰 하드웨어 디코더에 따르므로 **WMV/VC-1**, 오래된 기기의 HEVC 10bit 등은 재생되지 않을 수 있습니다.
- FFmpeg 디코더가 GPL-3.0 이라 이 앱을 배포할 때도 GPL-3.0 조건을 따릅니다 (개인 사용에는 영향 없음).
- ASS 자막의 고급 스타일(위치·애니메이션)은 일부만 표현됩니다.

## 구조

| 경로 | 내용 |
|---|---|
| `webdav/WebDavClient.kt` | PROPFIND 폴더 목록 파싱 |
| `net/Http.kt` | OkHttp 클라이언트, 서버별 Basic 인증·인증서 예외 |
| `media/PlaybackService.kt` | Media3 MediaSessionService (백그라운드 음악) |
| `media/Subtitles.kt` | 자막 탐색, 인코딩 감지, SMI→SRT 변환 |
| `video/VideoPlayerActivity.kt` | 영상 재생, 자막·배속·이어보기 |
| `ui/` | Jetpack Compose 화면 (서버 목록, 탐색기, 미니 플레이어, 재생 화면) |

기술 스택: Kotlin, Jetpack Compose (Material 3), AndroidX Media3 1.5 (ExoPlayer), OkHttp 4. 최소 Android 8.0.

## 직접 빌드

```bash
gradle assembleDebug   # Gradle 8.10+, JDK 17, Android SDK 35
```
