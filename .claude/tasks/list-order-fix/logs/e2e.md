# e2e 기록 (2026-12-24)

구성: postgres:16·redis:7(`infra/compose` core), 백엔드(local,seed 프로파일), 프론트 배포 빌드(`next start`), Playwright 1.62.0, 설치된 Chromium(`/opt/pw-browsers/chromium`, 버전이 달라 임시 설정으로 경로 지정). 새 DB에서 시작해 끝까지 초기화하지 않았다.

## 최초 실패 (보존)

1. 기존 `product-subscribe.spec.ts`를 새 DB에서 단독 실행: 2회 모두 실패. seed 계좌 잔액이 0원이라 "출금 가능 금액을 초과했습니다."가 나왔다. 다른 테스트가 남긴 잔액에 기대던 테스트다. → 스스로 입금하게 수정.
2. 수정한 e2e 전체 첫 실행: 14건 중 13건 통과, 1건 실패(`임계금액 초과 이체는 OTP 인증 후 완료된다`, `OTP code not found in /tmp/backend.log for transactionId=10`). 해당 OTP 로그는 파일에 남아 있었다. 백엔드를 `gradlew bootRun`으로 띄워 앱 출력이 Gradle을 거치며 늦게 기록된 것으로 판단했다(지연 시간은 재지 않음). → 같은 DB를 두고 jar를 직접 실행하도록 바꿈. 테스트·앱 코드는 바꾸지 않았다.

## 같은 DB에서 3회 연속

실패한 첫 실행 뒤 초기화 없이 이어서 실행했다. 시작 시 kim01의 계약은 1건이고, 실행마다 계약 1건과 해지 계좌 1개가 는다.

```text
== 1회차 2026-12-24T06:35:00Z
exit=0
  14 passed (35.0s)
== 2회차 2026-12-24T06:35:36Z
exit=0
  14 passed (32.5s)
== 3회차 2026-12-24T06:36:09Z
exit=0
  14 passed (30.6s)
끝 상태: kim01 계좌 9, 해지 4, 계약 4
```

## 기존 상품 가입 검증의 반복 실행 문제

위 3회 뒤 기존 테스트 파일을 그대로 실행하면 실패한다: `strict mode violation: getByText('j-farm') resolved to 5 elements`. 계약번호로 확인하게 바꾼 테스트는 통과한다.

## 390px 화면 (Chromium)

`home-390.png`, `home-no-active-390.png`, `pull-blocked-390.png`, `subscribe-empty-390.png`. 네 화면 모두 가로 넘침 0px이고 계좌번호·12억 원대 잔액·상태 라벨이 잘리지 않는다. 라벨 색은 계좌 상세의 기존 상태 라벨과 같다. 데이터는 로컬 DB에 SQL로 넣은 가짜 계좌다.
