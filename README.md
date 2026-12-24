# 내돈내룰 서버

내 돈은 내 룰대로. 결제 알림으로 모은 거래를 내가 정한 규칙으로 다시 묶어 보는 가계부의 서버입니다.
2026-12-24까지의 이름은 Balog(알림가계부)였습니다. 저장소, 코드 패키지, DB, 컨테이너 이름은 운영 데이터를 지키려고 그대로 둡니다.

- Spring Boot 3, Kotlin, MySQL 8.4, Redis 7
- 시험: `bash ./gradlew test`
- 일반 API 인증: [`docs/jwt-auth.md`](docs/jwt-auth.md)
- AI(MCP) 연결과 내 규칙: [`docs/my-rules.md`](docs/my-rules.md)

`main`에 push하면 시험 없이 바로 운영 서버에 배포됩니다(`.github/workflows/deploy.yml`).
배포할 때마다 서버를 바꾸기 전에 DB를 `/home/opc/app/backups/`에 백업하고 최근 10개만 남깁니다. 백업이 실패하면 배포를 멈춥니다.
