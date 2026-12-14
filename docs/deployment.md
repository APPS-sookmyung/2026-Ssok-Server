# 배포 기본 구성

## 구성 요소

| 서비스 | 이미지 | 용도 |
|---|---|---|
| `server` | 이 저장소 `Dockerfile` | Spring API (8080) |
| `mysql` | `mysql:8.4` | 메인 DB |
| `pgvector` | `pgvector/pgvector:pg16` | AI 서버 벡터 DB (스키마는 AI 서버가 관리) |
| `ai-server` | `AI_SERVER_IMAGE` | AI 서버 (`--profile ai`일 때만) |

## 실행

```bash
cp .env.example .env        # 값 채우기 (.env는 커밋 금지)
docker compose up -d --build                 # MySQL + pgvector + Spring
docker compose --profile ai up -d            # AI 서버까지
curl http://localhost:8080/actuator/health   # {"status":"UP"}
```

## 환경 변수 (prod 프로필)

| 변수 | 필수 | 설명 |
|---|---|---|
| `DB_URL`, `DB_USERNAME`, `DB_PASSWORD` | O | MySQL 접속 정보 |
| `JWT_SECRET` | O | `openssl rand -base64 64` |
| `AI_SERVER_URL` | O | AI 서버 주소 |
| `AI_CALLBACK_SECRET` | O | AI 서버와 같은 값. **비어 있으면 서버가 시작되지 않음** |
| `SERVER_PUBLIC_URL` | O | AI 서버가 콜백을 보낼 이 서버의 외부 주소 (예: `https://api.도메인`) |
| `CORS_ALLOWED_ORIGINS` | O | 웹 프론트 주소, 확장 프로그램 origin(`chrome-extension://{ID}`), 쉼표 구분 |
| `SWAGGER_ENABLED` |  | 기본 `false` |
| `JPA_DDL_AUTO` |  | 기본 `update`. 마이그레이션 도구 도입 후 `validate` |

## 운영 시 참고

- HTTPS는 앞단(Nginx·로드밸런서)에서 종료하고 `X-Forwarded-*` 헤더를 넘긴다 (`server.forward-headers-strategy=framework`).
- 컨테이너·JVM·DB 시간대는 모두 `Asia/Seoul`로 맞춘다. AI에 보내는 `saved_at` 오프셋이 이 값을 따른다.
- 상태 확인: `GET /actuator/health` (인증 불필요, 상세 정보 비공개).
- 종료 시 처리 중 요청을 최대 20초 기다린다 (graceful shutdown).
- MySQL·pgvector 포트는 `127.0.0.1`에만 열려 있다.

## 배포 방식 (결정)

```
GitHub PR ──CI──▶ 테스트(MySQL) + 이미지 빌드 확인
main push ──Deploy──▶ CI 재사용(테스트·빌드) ──▶ GHCR 이미지 푸시 ──SSH──▶ deploy/deploy.sh
                                                                     └ 기동·상태 실패 시 이전 이미지로 롤백
인터넷 ──HTTPS──▶ Nginx(호스트, Let's Encrypt) ──▶ 127.0.0.1:8080 Spring
```

- **서버**: Ubuntu 클라우드 VM 1대 (Docker, Docker Compose, Nginx, certbot 설치)
- **도메인**: `api.{서비스 도메인}` → 서버 IP. `deploy/nginx/ssok.conf`의 `api.ssok.example`을 바꿔 쓴다.
- **이미지**: `ghcr.io/apps-sookmyung/2026-ssok-server:{커밋 7자리}`, `:latest`

### 서버 최초 준비

빈 DB 최초 생성과 기존 DB 업데이트를 구분한다. 기존 DB는 앱 쓰기를 중단하고 DB·업로드 볼륨을 백업한 뒤
[통합 문서](team-backend-integration.md)의 SQL 순서를 먼저 적용한다. 그 후 `.env`에 `JPA_DDL_AUTO=validate`를 설정한다.
기존 MEMBER 역할이 남은 DB에 새 앱의 `update`를 먼저 실행하지 않는다.
자동 롤백은 앱 이미지만 되돌리며 DB 스키마·데이터·파일을 복원하지 않는다.

```bash
git clone https://github.com/APPS-sookmyung/2026-Ssok-Server.git ~/ssok && cd ~/ssok
cp .env.example .env   # 운영 값 채우기 (SERVER_PUBLIC_URL=https://api.도메인)
```

TLS 인증서가 아직 없으면 전체 TLS 설정을 먼저 설치하지 않는다. 먼저 80 포트 전용 Nginx 사이트를 준비한다.
예시의 `api.ssok.example`은 실제 도메인으로 바꾼다.

```nginx
server {
    listen 80;
    server_name api.ssok.example;
    location /.well-known/acme-challenge/ { root /var/www/certbot; }
    location / { return 404; }
}
```

```bash
sudo mkdir -p /var/www/certbot
# 위 HTTP 사이트 설치·활성화 후 실행
sudo nginx -t && sudo systemctl reload nginx
sudo certbot certonly --webroot -w /var/www/certbot -d api.도메인
# 인증서 발급 후 deploy/nginx/ssok.conf의 도메인을 수정하고 TLS 설정으로 교체
sudo cp deploy/nginx/ssok.conf /etc/nginx/sites-available/ssok.conf   # 도메인 수정
sudo nginx -t && sudo systemctl reload nginx
```

### GitHub 저장소 설정

| Secrets | 설명 |
|---|---|
| `DEPLOY_HOST` | 서버 IP 또는 도메인. 비어 있으면 이미지만 올리고 배포는 건너뜀 |
| `DEPLOY_USER` | SSH 사용자 |
| `DEPLOY_SSH_KEY` | SSH 개인 키 |
| `DEPLOY_PORT` | 선택, 기본 22 |
| `DEPLOY_PATH` | 선택, 기본 `~/ssok` |

`production` Environment를 만들어 두면 배포 전 승인 단계를 걸 수 있다.

### 수동 배포·롤백

```bash
SERVER_IMAGE=ghcr.io/apps-sookmyung/2026-ssok-server:abc1234 ./deploy/deploy.sh
```

- Docker Compose v2의 `--wait` 지원 버전을 사용한다. DB 상태를 확인한 뒤 Spring을 교체한다.
- 상태 확인 주소는 실제 Compose 포트 매핑에서 구하므로 `SERVER_PORT`를 바꿔도 동작한다.
- `.deployed-image`에 기록된 이전 이미지로 앱 기동 실패·상태 확인 실패 시 복구한다. 첫 배포 실패처럼 이전 기록이 없으면 로그를 확인해 수동 복구한다.
- 성공한 이미지 기록은 임시 파일을 거쳐 교체한다. 이미지 다운로드 실패는 기존 앱을 교체하지 않는다.
- 워크플로는 앱 이미지를 배포한다. Compose·배포 스크립트·Nginx 변경은 해당 버전 파일을 서버에도 반영하고, `.env`는 유지한다.
- 업로드는 `uploaded-files:/app/.data/files` 볼륨에 보존한다. 서버 이전 시 DB와 함께 백업·복원한다. 볼륨을 삭제하는 `down -v`는 사용하지 않는다.
- 파일 10MiB에 multipart를 더해 Nginx·Spring의 전체 요청 제한을 11MiB로 맞춘다.

## 아직 정하지 않은 것

- 클라우드 업체·서버 사양, 실제 도메인
- 운영 파일 저장소 확정(현재 로컬 영속 볼륨), 스토리지 백업·용량 관리
- DB 마이그레이션 도구, 백업·복구, 로그 수집 (18번 작업)
- AI 서버 컨테이너의 실제 환경 변수 이름 (`docker-compose.yml`의 `ai-server`는 가정값)
