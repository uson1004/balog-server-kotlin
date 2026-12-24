# 내돈내룰 서버

내 돈은 내 룰대로. 결제 알림으로 모은 거래를 내가 정한 규칙으로 다시 묶어 보는 가계부의 서버입니다.
2026-12-24까지의 이름은 Balog(알림가계부)였습니다. 저장소, 코드 패키지, DB 이름은 그대로 둡니다.

- Spring Boot 3, Kotlin, MySQL 8.0, Redis 7
- 시험: `bash ./gradlew test`
- 일반 API 인증: [`docs/jwt-auth.md`](docs/jwt-auth.md)
- 카드사·은행 파일 가져오기: [`docs/statement-import.md`](docs/statement-import.md)
- AI(MCP) 연결과 내 규칙: [`docs/my-rules.md`](docs/my-rules.md)

## 운영 서버

Ubuntu 24.04 한 대에 `naedon` 서비스(systemd)로 돌고, 바깥 HTTPS는 Caddy가 맡습니다.

| 파일 | 하는 일 |
|---|---|
| `deploy/server-setup.sh` | 서버 준비(MySQL, Redis, 계정, 설정값). 여러 번 돌려도 됨 |
| `deploy/naedon-deploy` | 새 JAR로 바꾸기: DB 백업(최근 10개) → 교체 → 확인. 안 뜨면 앞 버전으로 되돌림 |
| `deploy/naedon-backup`(`.service`, `.timer`) | DB 백업. 매일 새벽 5시 10분(최근 30개)과 배포 직전에 돎 |
| `deploy/naedon-import.socket`(`.service`) | 가져오기 화면을 Tailscale 주소로만 잇는 연결 |
| `deploy/naedon.service` | 서비스 정의(메모리 상한 800MB) |

- 설정값과 비밀값은 서버의 `/etc/naedon/env`에만 있습니다. 바꾼 뒤 `sudo systemctl restart naedon`.
- 백업은 서버의 `/opt/naedon/backups`에 있습니다. 서버 밖으로는 복사하지 않습니다. 되살리기: `sudo systemctl stop naedon && gzip -dc 백업.sql.gz | sudo mysql balog && sudo systemctl start naedon`
- 직접 배포: `sudo naedon-deploy < app.jar`
- `main`에 push하면 빌드합니다. GitHub 비밀값 `NAEDON_DEPLOY_HOST`와 `NAEDON_DEPLOY_KEY`가 있으면 시험 없이 바로 배포까지 합니다.
- `local` 프로필은 누구에게나 로그인 토큰을 주므로 운영 서버에서 켜지 않습니다.
