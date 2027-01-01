# J-Bank 프론트엔드

Next.js 14(App Router) 모바일 뱅킹 화면. 프로젝트 소개·전체 실행 방법은 [루트 README](../../README.md)를 본다.

```bash
npm install
npm run dev        # http://localhost:3000, 백엔드 주소는 BACKEND_API_URL(기본 localhost:8080)
npm run lint
npm test           # Jest
npm run test:e2e   # Playwright
npm run build
```

## e2e 실행

화면(3000번)과 백엔드(8080번), PostgreSQL·Redis가 떠 있어야 한다. 어드민 로그 시험은 로그가 실제로 모여야 해서 백엔드를 컨테이너로 띄우고 로그 수집도 켠다. 시험이 쓰는 고객(`kim01`, `lee01`)은 백엔드를 `local,seed` 프로필로 같은 DB에 한 번 띄우면 생긴다.

```bash
cd infra/compose
JBANK_OPERATOR_LOGIN_ID=e2e-admin JBANK_OPERATOR_PASSWORD=e2e-admin-password-1234 \
JBANK_OPERATOR_DEMO_LOGIN=true JBANK_TRANSFER_OTP_DEMO_EXPOSE=true JBANK_SIGNUP_PHONE_DEMO_EXPOSE=true \
docker compose --profile core --profile api --profile observability up -d --build
```

운영자 계정은 운영자가 한 명도 없는 DB에서만 만들어진다. 이미 있으면 같은 두 환경변수를 시험에도 준다.

배치 시험은 `docker compose run`으로 배치를 직접 돌린다. 다른 Compose 파일이나 DB를 쓰면 `COMPOSE_FILE`과 `E2E_DB_NAME`으로 알려준다. 장부를 일부러 어긋나게 했다가 되돌리므로 로컬 DB에서만 돌린다.
