# 소셜 계정 연결

로그인한 회원이 계정 설정에서 네이버·카카오·구글을 각각 하나씩 연결할 수 있다.
연결한 제공자로 로그인하면 기존 ScenePick 회원 ID와 권한으로 토큰을 발급한다.
기존 소셜 회원가입은 유지하며, OAuth2와 Google OIDC의 계정 저장을 공통 성공 처리로 통합한다.
외부 제공자 ID를 서비스 JWT의 회원 ID로 사용하던 오류와 OAuth 로그인 시 refresh 미저장을 수정한다.
이전 방식으로 발급된 소셜 로그인 토큰은 안전하게 회원 ID를 역변환할 수 없으므로 재로그인이 필요할 수 있다.

## API와 콜백

- `GET /api/v1/user/oauth-connections`: 인증된 본인의 제공자별 `provider`, `connected`, `available` 목록.
- `POST /api/v1/user/oauth-connections/{provider}`: JSON `{}` 요청으로 `authorizationUrl`을 받는다.
- provider는 `naver`, `kakao`, `google`만 허용한다. 회원 ID나 외부 계정 ID는 클라이언트에서 받지 않는다.
- 프런트엔드는 받은 URL로 전체 페이지를 이동한다. 원래 OAuth callback 경로를 그대로 사용한다.
- 성공 시 `/settings/account?oauth=linked`, 실패·취소 시 `/settings/account?oauth=failed&reason=...`로 돌아온다.
- 일반 소셜 로그인은 기존 `/oauth2/authorization/{provider}` → `/oauth/callback` 흐름을 유지한다.
- 동일 이메일의 일반 계정이 존재하면 자동 가입·병합하지 않는다. 기존 계정에 로그인한 뒤 명시적으로 연결해야 한다.

현재 회원 ID와 10분 만료 시각은 서버의 OAuth authorization request/session에만 저장한다.
Spring Security의 기본 state 생성·검증·단일 소비와 PKCE/OIDC 정보를 유지한다.
콜백에서는 시작 시 회원과 현재 access cookie의 회원이 같은지, 토큰이 만료되지 않았는지 다시 확인한다.
계정 전환·로그아웃·만료·state 위조·재사용·비활성 회원의 연결은 거부한다.
연결 성공 자체는 현재 로그인 토큰을 교체하지 않는다.

다른 회원이 가진 외부 ID와 한 회원에게 이미 연결된 제공자의 다른 ID는 거부한다.
같은 회원의 같은 연결은 다시 요청해도 유지한다. 회원 행 잠금과 DB 고유 제약으로 동시 연결도 방어한다.
연결 해제·제공자 계정 교체·기존 회원끼리 병합·회원 탈퇴는 이번 범위에 포함하지 않는다.

## DB와 운영 적용 전 확인

새 `V8__Add_oauth_connections.sql`은 `USER_OAUTH_CONNECTION`을 만들고 기존 USERS의
NAVER/KAKAO/GOOGLE 제공자 ID를 이관한다. 기존 migration은 수정하지 않았다.
외부 access/refresh token이나 비밀번호는 새 테이블에 저장하지 않는다.
기존 USERS의 provider 필드는 소셜 전용 회원의 비밀번호 정책과 호환되도록 유지한다.

운영에 적용하기 전에 아래 중복 조회 결과가 없는지 확인해야 한다. 중복 계정은 임의로 합치지 않는다.

```sql
SELECT PROVIDER, PROVIDER_ID, COUNT(*)
FROM USERS
WHERE PROVIDER IN ('NAVER', 'KAKAO', 'GOOGLE') AND PROVIDER_ID IS NOT NULL
GROUP BY PROVIDER, PROVIDER_ID HAVING COUNT(*) > 1;
```

실제 운영 DB에는 접근하거나 migration을 적용하지 않았다.
`app.frontend-url`(환경변수 `APP_FRONTEND_URL`)은 프런트엔드 origin으로 지정한다.
미설정 시 기존 로컬 주소 `http://localhost:5173`을 사용한다.
제공자 앱에는 기존 백엔드 `/login/oauth2/code/{provider}` callback을 등록하고
각 제공자의 client registration과 기존 CORS/cookie 배포 설정을 확인해야 한다.
등록되지 않은 제공자는 화면에서 준비 중으로 표시한다. 새로운 비밀정보를 저장소에 추가하지 않는다.

## 검증

Java 21과 Docker에서 실행한다.

```powershell
.\gradlew.bat test --tests '*OAuthConnectionsIntegrationTest' --tests '*OAuthLinkStateTest' --tests '*OAuthMigrationTest'
.\gradlew.bat test
.\gradlew.bat build
```

전용 Oracle 컨테이너·실제 mapper·실제 SecurityFilterChain 및 로컬 HTTP OAuth 제공자를 사용한다.
세 제공자 연결과 기존 회원으로의 로그인, 동시 연결 경쟁, 탈퇴 회원, 토큰 만료·계정 변경,
state 위조·재사용·연결 만료·인증 취소, 이메일 자동 병합 방지와 refresh 저장을 검증한다.
별도 migration 테스트는 V7 DB에 소셜 회원을 먼저 넣고 V8 이관 및 고유 제약을 확인한다.
OIDC principal은 공통 처리 및 만료 시 로그인 전환 방지를 테스트한다.
실제 네이버·카카오·구글 계정/앱 심사·동의 화면은 자동 테스트에 포함하지 않는다.

2026-12-05 검증 결과: 새 테스트 16개를 포함한 전체 185개 중 184개 통과, 실패 0개.
전용 환경변수가 없는 기존 HomeContentOracleTest 1개는 건너뛰었다. Gradle build도 통과했다.
프런트엔드와 연결한 Headless Edge에서는 로컬 OAuth 제공자·전용 Oracle로 9개 시나리오를 확인했다.
세 제공자 연결과 상태 갱신, 같은 회원에 동시 유지, 연결한 Google으로 기존 회원 로그인 및 refresh,
다른 회원의 연결 탈취 거부, 상태 조회 실패 후 재시도와 모바일 375px 가로 넘침을 검증했다.
공통 프로필·알림 등 무관한 조회만 브라우저 테스트 응답으로 제공했다.
Checkstyle Gradle 연동과 실제 제공자 앱 인증은 실행하지 않았다.
