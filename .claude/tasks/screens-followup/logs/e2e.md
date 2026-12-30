# 전체 e2e 결과

`playwright test --trace off`. 로컬 PostgreSQL·Redis, 백엔드 local,seed, 프론트 프로덕션 빌드, 커밋 `7bfef87`. 09:00(한국 시간) 이후라 예약 실행 시험까지 돌았다. 같은 DB에서 2회 연속 통과, 건너뜀 0.

앞서 시험을 쓰는 동안 "OTP가 만료되면" 시험이 두 번 실패했다. 제품 문제가 아니라 시험 문제였다. 첫 번째는 API가 아니라 같은 주소의 화면 응답을 읽었고, 두 번째는 쿠키만 지우고 같은 창에서 다른 고객으로 로그인하려다 이동하지 못했다. 받는 사람은 새 창으로 열게 고쳤다.

늦은 출금 시험 2건은 실제 브라우저 이동 뒤에도 키가 남는지 본다. 화면이 사라지기 전의 짧은 순간은 e2e로 고정할 수 없어 Jest가 확인한다.

```
== 1회차 2026-12-30 14:38:38 KST
Running 27 tests using 1 worker
  ✓   1 [chromium] › e2e/account-close.spec.ts:13:7 › 계좌해지 › 잔액이 0원인 계좌는 바로 해지된다 (3.0s)
  ✓   2 [chromium] › e2e/account-close.spec.ts:24:7 › 계좌해지 › 잔액이 남아있으면 해지가 거절된다 (2.9s)
  ✓   3 [chromium] › e2e/account-close.spec.ts:41:7 › 계좌해지 › 가입 중인 상품이 있으면 잔액이 0원이어도 해지가 거절된다 (3.6s)
  ✓   4 [chromium] › e2e/account-close.spec.ts:67:7 › 계좌해지 › 먼저 만든 계좌를 해지하면 홈 대표가 다음 정상 계좌로 바뀌고 입금할 수 있다 (3.5s)
  ✓   5 [chromium] › e2e/auth.spec.ts:6:7 › 로그인/로그아웃 › 올바른 자격증명으로 로그인하면 홈으로 이동한다 (826ms)
  ✓   6 [chromium] › e2e/auth.spec.ts:11:7 › 로그인/로그아웃 › 잘못된 비밀번호면 에러 메시지가 뜨고 로그인 화면에 머무른다 (865ms)
  ✓   7 [chromium] › e2e/auth.spec.ts:21:7 › 로그인/로그아웃 › 로그아웃하면 로그인 화면으로 돌아가고 인증 쿠키가 지워진다 (1.1s)
  ✓   8 [chromium] › e2e/auth.spec.ts:30:7 › 로그인/로그아웃 › 로그인한 적이 있는 기기는 간편비밀번호만 묻고, 아이디 로그인으로 바꿀 수 있다 (1.2s)
  ✓   9 [chromium] › e2e/deposit-withdraw.spec.ts:6:7 › 입출금 › 입금하면 잔액이 늘고, 그 금액을 출금하면 잔액이 원복된다 (1.8s)
  ✓  10 [chromium] › e2e/deposit-withdraw.spec.ts:26:7 › 입출금 › 출금 가능 금액을 초과하면 다음 버튼이 막힌다 (1.4s)
  ✓  11 [chromium] › e2e/product-subscribe.spec.ts:7:5 › 상품 목록에서 J팜을 가입하면 계약번호와 만기일이 뜬다 (2.2s)
  ✓  12 [chromium] › e2e/scheduled-transfer.spec.ts:74:7 › 예약·자동이체 › 등록한 자동이체가 예정일에 실행되고 결과가 보이며, 취소하면 멈춘다 (23.7s)
  ✓  13 [chromium] › e2e/scheduled-transfer.spec.ts:120:7 › 예약·자동이체 › 1천만 원을 넘으면 인증해야 시작된다 (4.5s)
  ✓  14 [chromium] › e2e/scheduled-transfer.spec.ts:135:7 › 예약·자동이체 › 진행 중인 예약이 있으면 출금 계좌를 해지할 수 없고, 취소하면 해지된다 (4.8s)
  ✓  15 [chromium] › e2e/signup.spec.ts:6:5 › 신규 고객이 회원가입부터 계좌개설까지 마친다 (2.0s)
  ✓  16 [chromium] › e2e/signup.spec.ts:20:5 › 인증번호를 틀리면 넘어가지 못하고, 비밀번호 단계에서 뒤로 가도 입력이 남는다 (1.4s)
  ✓  17 [chromium] › e2e/signup.spec.ts:46:5 › 가입이 끝난 뒤 계좌개설에서 뒤로 가도 가입 요청이 다시 나가지 않는다 (2.0s)
  ✓  18 [chromium] › e2e/signup.spec.ts:59:5 › 이미 가입한 휴대폰번호면 로그인으로 안내한다 (3.4s)
  ✓  19 [chromium] › e2e/transfer.spec.ts:27:7 › 계좌이체 › 임계금액 이하 이체는 OTP 없이 바로 완료된다 (2.4s)
  ✓  20 [chromium] › e2e/transfer.spec.ts:54:7 › 계좌이체 › 없는 계좌번호로는 다음 단계로 갈 수 없다 (1.2s)
  ✓  21 [chromium] › e2e/transfer.spec.ts:62:7 › 계좌이체 › 임계금액 초과 이체는 OTP 인증 후 완료된다 (2.5s)
  ✓  22 [chromium] › e2e/transfer.spec.ts:87:7 › 계좌이체 › OTP를 틀리면 불일치 안내가 뜬다 (2.4s)
  ✓  23 [chromium] › e2e/transfer.spec.ts:104:7 › 계좌이체 › OTP가 만료되면 지급정지가 풀리고 이체입력 화면으로 돌아간다 (4.3s)
  ✓  24 [chromium] › e2e/transfer.spec.ts:164:9 › 계좌이체 › 늦는 출금 중 취소를 눌러도 같은 출금은 한 번만 처리된다 (2.4s)
  ✓  25 [chromium] › e2e/transfer.spec.ts:164:9 › 계좌이체 › 늦는 출금 중 브라우저 뒤로가기를 눌러도 같은 출금은 한 번만 처리된다 (2.5s)
  ✓  26 [chromium] › e2e/transfer.spec.ts:213:7 › 계좌이체 › 이체는 됐는데 응답이 끊기면, 뒤로 갔다 다시 보내도 한 번만 나간다 (2.4s)
  ✓  27 [chromium] › e2e/transfer.spec.ts:239:7 › 계좌이체 › 고액 이체의 인증 응답이 끊기면 취소라 하지 않고 거래내역을 보게 한다 (2.5s)
  27 passed (1.5m)
== 2회차 2026-12-30 14:40:07 KST
Running 27 tests using 1 worker
  ✓   1 [chromium] › e2e/account-close.spec.ts:13:7 › 계좌해지 › 잔액이 0원인 계좌는 바로 해지된다 (2.5s)
  ✓   2 [chromium] › e2e/account-close.spec.ts:24:7 › 계좌해지 › 잔액이 남아있으면 해지가 거절된다 (2.9s)
  ✓   3 [chromium] › e2e/account-close.spec.ts:41:7 › 계좌해지 › 가입 중인 상품이 있으면 잔액이 0원이어도 해지가 거절된다 (3.4s)
  ✓   4 [chromium] › e2e/account-close.spec.ts:67:7 › 계좌해지 › 먼저 만든 계좌를 해지하면 홈 대표가 다음 정상 계좌로 바뀌고 입금할 수 있다 (3.7s)
  ✓   5 [chromium] › e2e/auth.spec.ts:6:7 › 로그인/로그아웃 › 올바른 자격증명으로 로그인하면 홈으로 이동한다 (879ms)
  ✓   6 [chromium] › e2e/auth.spec.ts:11:7 › 로그인/로그아웃 › 잘못된 비밀번호면 에러 메시지가 뜨고 로그인 화면에 머무른다 (887ms)
  ✓   7 [chromium] › e2e/auth.spec.ts:21:7 › 로그인/로그아웃 › 로그아웃하면 로그인 화면으로 돌아가고 인증 쿠키가 지워진다 (1.2s)
  ✓   8 [chromium] › e2e/auth.spec.ts:30:7 › 로그인/로그아웃 › 로그인한 적이 있는 기기는 간편비밀번호만 묻고, 아이디 로그인으로 바꿀 수 있다 (1.2s)
  ✓   9 [chromium] › e2e/deposit-withdraw.spec.ts:6:7 › 입출금 › 입금하면 잔액이 늘고, 그 금액을 출금하면 잔액이 원복된다 (1.9s)
  ✓  10 [chromium] › e2e/deposit-withdraw.spec.ts:26:7 › 입출금 › 출금 가능 금액을 초과하면 다음 버튼이 막힌다 (1.6s)
  ✓  11 [chromium] › e2e/product-subscribe.spec.ts:7:5 › 상품 목록에서 J팜을 가입하면 계약번호와 만기일이 뜬다 (2.4s)
  ✓  12 [chromium] › e2e/scheduled-transfer.spec.ts:74:7 › 예약·자동이체 › 등록한 자동이체가 예정일에 실행되고 결과가 보이며, 취소하면 멈춘다 (55.4s)
  ✓  13 [chromium] › e2e/scheduled-transfer.spec.ts:120:7 › 예약·자동이체 › 1천만 원을 넘으면 인증해야 시작된다 (4.1s)
  ✓  14 [chromium] › e2e/scheduled-transfer.spec.ts:135:7 › 예약·자동이체 › 진행 중인 예약이 있으면 출금 계좌를 해지할 수 없고, 취소하면 해지된다 (4.5s)
  ✓  15 [chromium] › e2e/signup.spec.ts:6:5 › 신규 고객이 회원가입부터 계좌개설까지 마친다 (1.9s)
  ✓  16 [chromium] › e2e/signup.spec.ts:20:5 › 인증번호를 틀리면 넘어가지 못하고, 비밀번호 단계에서 뒤로 가도 입력이 남는다 (1.3s)
  ✓  17 [chromium] › e2e/signup.spec.ts:46:5 › 가입이 끝난 뒤 계좌개설에서 뒤로 가도 가입 요청이 다시 나가지 않는다 (1.7s)
  ✓  18 [chromium] › e2e/signup.spec.ts:59:5 › 이미 가입한 휴대폰번호면 로그인으로 안내한다 (3.2s)
  ✓  19 [chromium] › e2e/transfer.spec.ts:27:7 › 계좌이체 › 임계금액 이하 이체는 OTP 없이 바로 완료된다 (2.3s)
  ✓  20 [chromium] › e2e/transfer.spec.ts:54:7 › 계좌이체 › 없는 계좌번호로는 다음 단계로 갈 수 없다 (1.0s)
  ✓  21 [chromium] › e2e/transfer.spec.ts:62:7 › 계좌이체 › 임계금액 초과 이체는 OTP 인증 후 완료된다 (2.3s)
  ✓  22 [chromium] › e2e/transfer.spec.ts:87:7 › 계좌이체 › OTP를 틀리면 불일치 안내가 뜬다 (2.3s)
  ✓  23 [chromium] › e2e/transfer.spec.ts:104:7 › 계좌이체 › OTP가 만료되면 지급정지가 풀리고 이체입력 화면으로 돌아간다 (4.2s)
  ✓  24 [chromium] › e2e/transfer.spec.ts:164:9 › 계좌이체 › 늦는 출금 중 취소를 눌러도 같은 출금은 한 번만 처리된다 (2.4s)
  ✓  25 [chromium] › e2e/transfer.spec.ts:164:9 › 계좌이체 › 늦는 출금 중 브라우저 뒤로가기를 눌러도 같은 출금은 한 번만 처리된다 (2.5s)
  ✓  26 [chromium] › e2e/transfer.spec.ts:213:7 › 계좌이체 › 이체는 됐는데 응답이 끊기면, 뒤로 갔다 다시 보내도 한 번만 나간다 (2.5s)
  ✓  27 [chromium] › e2e/transfer.spec.ts:239:7 › 계좌이체 › 고액 이체의 인증 응답이 끊기면 취소라 하지 않고 거래내역을 보게 한다 (2.6s)
  27 passed (2.0m)
```
