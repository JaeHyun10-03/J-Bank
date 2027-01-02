# 전체 e2e 결과

`playwright test --trace off`. 백엔드는 `5c325e4`의 jar로 만든 컨테이너(체험 로그인과 인증번호 노출 켬), 로그는 실제 alloy와 Loki, 프론트는 프로덕션 빌드다. 같은 DB에서 2회 연속 통과, 건너뜀 0.

`admin-accounting.spec.ts`의 2건이 이번 작업의 흐름이다.

- 입금·출금·가입 → 일마감 배치 → 일계표의 계정과 내역, 고객 거래내역의 "상품 가입"
- 어긋난 거래 → 배치 실패 → 요약 경고와 막힌 날의 이유 → 저장소의 복구 SQL → 다시 마감

그 전에 실패한 것과 원인:

| 실행 | 원인과 처리 |
| --- | --- |
| 일마감 시험을 쓰면서 | 고객의 거래내역 주소를 잘못 적었다. `/accounts/{id}/transactions`로 고쳤다 |
| 일마감 시험을 쓰면서 | 회계 전에 만든 DB에는 은행 쪽 기록이 없는 거래가 있어 기초잔액을 과거로 옮길 수 없다. 회계가 들어간 뒤 새로 만든 DB에서 돌린다 |

결과 검증 1회차의 지적을 고치기 전 `549fbce`에서도 2회 통과했다. 아래는 고친 뒤 새 DB에서 돌린 것이다.

```
== 1회차 2027-01-02 19:29:43 KST

Running 36 tests using 1 worker


  ✓   1 [chromium] › e2e/account-close.spec.ts:13:7 › 계좌해지 › 잔액이 0원인 계좌는 바로 해지된다 (5.6s)

  ✓   2 [chromium] › e2e/account-close.spec.ts:24:7 › 계좌해지 › 잔액이 남아있으면 해지가 거절된다 (5.0s)

  ✓   3 [chromium] › e2e/account-close.spec.ts:41:7 › 계좌해지 › 가입 중인 상품이 있으면 잔액이 0원이어도 해지가 거절된다 (5.8s)

  ✓   4 [chromium] › e2e/account-close.spec.ts:67:7 › 계좌해지 › 먼저 만든 계좌를 해지하면 홈 대표가 다음 정상 계좌로 바뀌고 입금할 수 있다 (6.2s)

  ✓   5 [chromium] › e2e/admin-accounting.spec.ts:55:7 › 일마감 › 고객의 입금·출금·가입이 마감한 날의 계정 내역에 나온다 (33.0s)

  ✓   6 [chromium] › e2e/admin-accounting.spec.ts:102:7 › 일마감 › 은행 쪽 기록이 빠지면 마감이 막히고, 복구한 뒤 이어서 마감한다 (55.6s)

  ✓   7 [chromium] › e2e/admin-logs.spec.ts:37:7 › 어드민 로그와 배치 › 감사로그의 요청 번호에서 그 요청의 서버 로그로 이어진다 (8.8s)

  ✓   8 [chromium] › e2e/admin-logs.spec.ts:76:7 › 어드민 로그와 배치 › 장부가 어긋나면 요약에서 알고, 어긋난 계좌와 배치 로그를 찾는다 (47.1s)
  ✓   9 [chromium] › e2e/admin-logs.spec.ts:126:7 › 어드민 로그와 배치 › 하루 1천만 원 이상의 현금 거래가 목록에 나오고 체험 계정에는 가려진다 (27.9s)

  ✓  10 [chromium] › e2e/admin.spec.ts:82:7 › 어드민 › 정지하면 고객의 이체가 막히고, 다른 운영자가 승인해야 다시 보낼 수 있다 (16.8s)

  ✓  11 [chromium] › e2e/admin.spec.ts:144:7 › 어드민 › 이상거래를 맡아 의심으로 확정하면 다시 바꿀 수 없고 계좌는 그대로다 (8.0s)

  ✓  12 [chromium] › e2e/admin.spec.ts:177:7 › 어드민 › 체험은 가린 값만 보고 아무것도 바꾸지 못한다 (6.5s)

  ✓  13 [chromium] › e2e/admin.spec.ts:201:7 › 어드민 › 한 브라우저에서 고객과 운영자가 서로를 로그아웃시키지 않는다 (7.5s)
  ✓  14 [chromium] › e2e/auth.spec.ts:6:7 › 로그인/로그아웃 › 올바른 자격증명으로 로그인하면 홈으로 이동한다 (1.5s)
  ✓  15 [chromium] › e2e/auth.spec.ts:11:7 › 로그인/로그아웃 › 잘못된 비밀번호면 에러 메시지가 뜨고 로그인 화면에 머무른다 (1.5s)
  ✓  16 [chromium] › e2e/auth.spec.ts:21:7 › 로그인/로그아웃 › 로그아웃하면 로그인 화면으로 돌아가고 인증 쿠키가 지워진다 (1.9s)
  ✓  17 [chromium] › e2e/auth.spec.ts:30:7 › 로그인/로그아웃 › 로그인한 적이 있는 기기는 간편비밀번호만 묻고, 아이디 로그인으로 바꿀 수 있다 (1.6s)
  ✓  18 [chromium] › e2e/deposit-withdraw.spec.ts:6:7 › 입출금 › 입금하면 잔액이 늘고, 그 금액을 출금하면 잔액이 원복된다 (2.4s)
  ✓  19 [chromium] › e2e/deposit-withdraw.spec.ts:26:7 › 입출금 › 출금 가능 금액을 초과하면 다음 버튼이 막힌다 (2.3s)
  ✓  20 [chromium] › e2e/product-subscribe.spec.ts:7:5 › 상품 목록에서 J팜을 가입하면 계약번호와 만기일이 뜬다 (2.9s)

  ✓  21 [chromium] › e2e/scheduled-transfer.spec.ts:74:7 › 예약·자동이체 › 등록한 자동이체가 예정일에 실행되고 결과가 보이며, 취소하면 멈춘다 (1.1m)

  ✓  22 [chromium] › e2e/scheduled-transfer.spec.ts:120:7 › 예약·자동이체 › 1천만 원을 넘으면 인증해야 시작된다 (6.9s)

  ✓  23 [chromium] › e2e/scheduled-transfer.spec.ts:135:7 › 예약·자동이체 › 진행 중인 예약이 있으면 출금 계좌를 해지할 수 없고, 취소하면 해지된다 (6.9s)

  ✓  24 [chromium] › e2e/signup.spec.ts:6:5 › 신규 고객이 회원가입부터 계좌개설까지 마친다 (3.0s)
  ✓  25 [chromium] › e2e/signup.spec.ts:20:5 › 인증번호를 틀리면 넘어가지 못하고, 비밀번호 단계에서 뒤로 가도 입력이 남는다 (2.4s)
  ✓  26 [chromium] › e2e/signup.spec.ts:46:5 › 가입이 끝난 뒤 계좌개설에서 뒤로 가도 가입 요청이 다시 나가지 않는다 (2.9s)
  ✓  27 [chromium] › e2e/signup.spec.ts:59:5 › 이미 가입한 휴대폰번호면 로그인으로 안내한다 (5.3s)

  ✓  28 [chromium] › e2e/transfer.spec.ts:27:7 › 계좌이체 › 임계금액 이하 이체는 OTP 없이 바로 완료된다 (3.4s)
  ✓  29 [chromium] › e2e/transfer.spec.ts:54:7 › 계좌이체 › 없는 계좌번호로는 다음 단계로 갈 수 없다 (1.9s)
  ✓  30 [chromium] › e2e/transfer.spec.ts:62:7 › 계좌이체 › 임계금액 초과 이체는 OTP 인증 후 완료된다 (3.3s)
  ✓  31 [chromium] › e2e/transfer.spec.ts:87:7 › 계좌이체 › OTP를 틀리면 불일치 안내가 뜬다 (3.3s)

  ✓  32 [chromium] › e2e/transfer.spec.ts:104:7 › 계좌이체 › OTP가 만료되면 지급정지가 풀리고 이체입력 화면으로 돌아간다 (6.9s)

  ✓  33 [chromium] › e2e/transfer.spec.ts:164:9 › 계좌이체 › 늦는 출금 중 취소를 눌러도 같은 출금은 한 번만 처리된다 (3.8s)

  ✓  34 [chromium] › e2e/transfer.spec.ts:164:9 › 계좌이체 › 늦는 출금 중 브라우저 뒤로가기를 눌러도 같은 출금은 한 번만 처리된다 (3.6s)

  ✓  35 [chromium] › e2e/transfer.spec.ts:213:7 › 계좌이체 › 이체는 됐는데 응답이 끊기면, 뒤로 갔다 다시 보내도 한 번만 나간다 (3.8s)
  ✓  36 [chromium] › e2e/transfer.spec.ts:239:7 › 계좌이체 › 고액 이체의 인증 응답이 끊기면 취소라 하지 않고 거래내역을 보게 한다 (3.6s)

  36 passed (6.4m)
== 2회차 2027-01-02 19:36:05 KST

Running 36 tests using 1 worker


  ✓   1 [chromium] › e2e/account-close.spec.ts:13:7 › 계좌해지 › 잔액이 0원인 계좌는 바로 해지된다 (4.4s)

  ✓   2 [chromium] › e2e/account-close.spec.ts:24:7 › 계좌해지 › 잔액이 남아있으면 해지가 거절된다 (4.6s)

  ✓   3 [chromium] › e2e/account-close.spec.ts:41:7 › 계좌해지 › 가입 중인 상품이 있으면 잔액이 0원이어도 해지가 거절된다 (5.5s)

  ✓   4 [chromium] › e2e/account-close.spec.ts:67:7 › 계좌해지 › 먼저 만든 계좌를 해지하면 홈 대표가 다음 정상 계좌로 바뀌고 입금할 수 있다 (5.7s)

  ✓   5 [chromium] › e2e/admin-accounting.spec.ts:55:7 › 일마감 › 고객의 입금·출금·가입이 마감한 날의 계정 내역에 나온다 (31.5s)

  ✓   6 [chromium] › e2e/admin-accounting.spec.ts:102:7 › 일마감 › 은행 쪽 기록이 빠지면 마감이 막히고, 복구한 뒤 이어서 마감한다 (56.5s)

  ✓   7 [chromium] › e2e/admin-logs.spec.ts:37:7 › 어드민 로그와 배치 › 감사로그의 요청 번호에서 그 요청의 서버 로그로 이어진다 (8.4s)

  ✓   8 [chromium] › e2e/admin-logs.spec.ts:76:7 › 어드민 로그와 배치 › 장부가 어긋나면 요약에서 알고, 어긋난 계좌와 배치 로그를 찾는다 (51.9s)
  ✓   9 [chromium] › e2e/admin-logs.spec.ts:126:7 › 어드민 로그와 배치 › 하루 1천만 원 이상의 현금 거래가 목록에 나오고 체험 계정에는 가려진다 (30.7s)

  ✓  10 [chromium] › e2e/admin.spec.ts:82:7 › 어드민 › 정지하면 고객의 이체가 막히고, 다른 운영자가 승인해야 다시 보낼 수 있다 (16.6s)

  ✓  11 [chromium] › e2e/admin.spec.ts:144:7 › 어드민 › 이상거래를 맡아 의심으로 확정하면 다시 바꿀 수 없고 계좌는 그대로다 (7.7s)

  ✓  12 [chromium] › e2e/admin.spec.ts:177:7 › 어드민 › 체험은 가린 값만 보고 아무것도 바꾸지 못한다 (6.2s)

  ✓  13 [chromium] › e2e/admin.spec.ts:201:7 › 어드민 › 한 브라우저에서 고객과 운영자가 서로를 로그아웃시키지 않는다 (7.3s)
  ✓  14 [chromium] › e2e/auth.spec.ts:6:7 › 로그인/로그아웃 › 올바른 자격증명으로 로그인하면 홈으로 이동한다 (1.3s)
  ✓  15 [chromium] › e2e/auth.spec.ts:11:7 › 로그인/로그아웃 › 잘못된 비밀번호면 에러 메시지가 뜨고 로그인 화면에 머무른다 (1.2s)
  ✓  16 [chromium] › e2e/auth.spec.ts:21:7 › 로그인/로그아웃 › 로그아웃하면 로그인 화면으로 돌아가고 인증 쿠키가 지워진다 (1.7s)
  ✓  17 [chromium] › e2e/auth.spec.ts:30:7 › 로그인/로그아웃 › 로그인한 적이 있는 기기는 간편비밀번호만 묻고, 아이디 로그인으로 바꿀 수 있다 (1.6s)
  ✓  18 [chromium] › e2e/deposit-withdraw.spec.ts:6:7 › 입출금 › 입금하면 잔액이 늘고, 그 금액을 출금하면 잔액이 원복된다 (2.5s)
  ✓  19 [chromium] › e2e/deposit-withdraw.spec.ts:26:7 › 입출금 › 출금 가능 금액을 초과하면 다음 버튼이 막힌다 (2.3s)
  ✓  20 [chromium] › e2e/product-subscribe.spec.ts:7:5 › 상품 목록에서 J팜을 가입하면 계약번호와 만기일이 뜬다 (3.2s)

  ✓  21 [chromium] › e2e/scheduled-transfer.spec.ts:74:7 › 예약·자동이체 › 등록한 자동이체가 예정일에 실행되고 결과가 보이며, 취소하면 멈춘다 (45.6s)

  ✓  22 [chromium] › e2e/scheduled-transfer.spec.ts:120:7 › 예약·자동이체 › 1천만 원을 넘으면 인증해야 시작된다 (6.5s)

  ✓  23 [chromium] › e2e/scheduled-transfer.spec.ts:135:7 › 예약·자동이체 › 진행 중인 예약이 있으면 출금 계좌를 해지할 수 없고, 취소하면 해지된다 (7.2s)

  ✓  24 [chromium] › e2e/signup.spec.ts:6:5 › 신규 고객이 회원가입부터 계좌개설까지 마친다 (3.4s)
  ✓  25 [chromium] › e2e/signup.spec.ts:20:5 › 인증번호를 틀리면 넘어가지 못하고, 비밀번호 단계에서 뒤로 가도 입력이 남는다 (2.4s)
  ✓  26 [chromium] › e2e/signup.spec.ts:46:5 › 가입이 끝난 뒤 계좌개설에서 뒤로 가도 가입 요청이 다시 나가지 않는다 (3.0s)
  ✓  27 [chromium] › e2e/signup.spec.ts:59:5 › 이미 가입한 휴대폰번호면 로그인으로 안내한다 (5.6s)

  ✓  28 [chromium] › e2e/transfer.spec.ts:27:7 › 계좌이체 › 임계금액 이하 이체는 OTP 없이 바로 완료된다 (3.4s)
  ✓  29 [chromium] › e2e/transfer.spec.ts:54:7 › 계좌이체 › 없는 계좌번호로는 다음 단계로 갈 수 없다 (1.5s)
  ✓  30 [chromium] › e2e/transfer.spec.ts:62:7 › 계좌이체 › 임계금액 초과 이체는 OTP 인증 후 완료된다 (3.1s)
  ✓  31 [chromium] › e2e/transfer.spec.ts:87:7 › 계좌이체 › OTP를 틀리면 불일치 안내가 뜬다 (3.3s)

  ✓  32 [chromium] › e2e/transfer.spec.ts:104:7 › 계좌이체 › OTP가 만료되면 지급정지가 풀리고 이체입력 화면으로 돌아간다 (6.4s)

  ✓  33 [chromium] › e2e/transfer.spec.ts:164:9 › 계좌이체 › 늦는 출금 중 취소를 눌러도 같은 출금은 한 번만 처리된다 (3.4s)

  ✓  34 [chromium] › e2e/transfer.spec.ts:164:9 › 계좌이체 › 늦는 출금 중 브라우저 뒤로가기를 눌러도 같은 출금은 한 번만 처리된다 (3.6s)

  ✓  35 [chromium] › e2e/transfer.spec.ts:213:7 › 계좌이체 › 이체는 됐는데 응답이 끊기면, 뒤로 갔다 다시 보내도 한 번만 나간다 (3.7s)
  ✓  36 [chromium] › e2e/transfer.spec.ts:239:7 › 계좌이체 › 고액 이체의 인증 응답이 끊기면 취소라 하지 않고 거래내역을 보게 한다 (3.3s)

  36 passed (6.0m)
```
