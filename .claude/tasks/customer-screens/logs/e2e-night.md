# e2e 실행 기록 (자정 무렵)

명령은 `playwright test --trace off`(로컬 PostgreSQL·Redis, 백엔드 local,seed, 프론트 프로덕션 빌드). 이 시각에는 예약 실행 시험이 건너뛰어져 **미실행**이다.

| 실행 | 결과 | 원인과 처리 |
| --- | --- | --- |
| 1차 묶음 1회차 | 통과 22, 건너뜀 1 | |
| 1차 묶음 2회차 | 실패 5 | 화면 확인과 e2e를 잇달아 돌려 seed 고객의 예금주 조회 10분 30회를 넘었다(429). 제한은 의도대로 동작했다. 시험 시작 때 로컬 Redis의 횟수를 비운다 |
| 2차 묶음 1·2회차 | 각각 실패 3 | seed 고객의 정상 계좌가 20개를 넘어, 새로 연 계좌가 선택 목록 첫 페이지에 없었다. 계좌를 여는 시험은 매번 새 고객으로 가입한다. 화면의 한계는 `docs/11` 21번에 남겼다 |
| 3차 묶음 1·2회차 | 각각 통과 22, 건너뜀 1 | 같은 DB에서 2회 연속 |
| 4차 묶음 1·2회차 | 각각 통과 24, 건너뜀 1 | 검증 1회차 지적을 고친 뒤. 응답만 끊는 시나리오 2건 추가, 같은 DB에서 2회 연속 |
| 5차 묶음 1·2회차 | 각각 통과 24, 건너뜀 1 | 인증번호 중복 제출 수정(서버)까지 넣고 다시 빌드한 뒤, 같은 DB에서 2회 연속 |
| 6차 묶음 1·2회차 | 각각 통과 24, 건너뜀 1 | 검증 2회차 지적을 고친 뒤(커밋 `5719e82`), 같은 DB에서 2회 연속 |

3차 묶음의 출력:

```
== 1회차 2026-12-25 00:47:12 KST
Running 23 tests using 1 worker
  ✓   1 [chromium] › e2e/account-close.spec.ts:13:7 › 계좌해지 › 잔액이 0원인 계좌는 바로 해지된다 (3.1s)
  ✓   2 [chromium] › e2e/account-close.spec.ts:24:7 › 계좌해지 › 잔액이 남아있으면 해지가 거절된다 (3.3s)
  ✓   3 [chromium] › e2e/account-close.spec.ts:41:7 › 계좌해지 › 가입 중인 상품이 있으면 잔액이 0원이어도 해지가 거절된다 (3.9s)
  ✓   4 [chromium] › e2e/account-close.spec.ts:67:7 › 계좌해지 › 먼저 만든 계좌를 해지하면 홈 대표가 다음 정상 계좌로 바뀌고 입금할 수 있다 (4.2s)
  ✓   5 [chromium] › e2e/auth.spec.ts:6:7 › 로그인/로그아웃 › 올바른 자격증명으로 로그인하면 홈으로 이동한다 (985ms)
  ✓   6 [chromium] › e2e/auth.spec.ts:11:7 › 로그인/로그아웃 › 잘못된 비밀번호면 에러 메시지가 뜨고 로그인 화면에 머무른다 (933ms)
  ✓   7 [chromium] › e2e/auth.spec.ts:21:7 › 로그인/로그아웃 › 로그아웃하면 로그인 화면으로 돌아가고 인증 쿠키가 지워진다 (1.5s)
  ✓   8 [chromium] › e2e/auth.spec.ts:30:7 › 로그인/로그아웃 › 로그인한 적이 있는 기기는 간편비밀번호만 묻고, 아이디 로그인으로 바꿀 수 있다 (1.3s)
  ✓   9 [chromium] › e2e/deposit-withdraw.spec.ts:6:7 › 입출금 › 입금하면 잔액이 늘고, 그 금액을 출금하면 잔액이 원복된다 (2.1s)
  ✓  10 [chromium] › e2e/deposit-withdraw.spec.ts:26:7 › 입출금 › 출금 가능 금액을 초과하면 다음 버튼이 막힌다 (1.9s)
  ✓  11 [chromium] › e2e/product-subscribe.spec.ts:7:5 › 상품 목록에서 J팜을 가입하면 계약번호와 만기일이 뜬다 (2.6s)
  -  12 [chromium] › e2e/scheduled-transfer.spec.ts:74:7 › 예약·자동이체 › 등록한 자동이체가 예정일에 실행되고 결과가 보이며, 취소하면 멈춘다
  ✓  13 [chromium] › e2e/scheduled-transfer.spec.ts:120:7 › 예약·자동이체 › 1천만 원을 넘으면 인증해야 시작된다 (4.7s)
  ✓  14 [chromium] › e2e/scheduled-transfer.spec.ts:135:7 › 예약·자동이체 › 진행 중인 예약이 있으면 출금 계좌를 해지할 수 없고, 취소하면 해지된다 (5.1s)
  ✓  15 [chromium] › e2e/signup.spec.ts:6:5 › 신규 고객이 회원가입부터 계좌개설까지 마친다 (2.3s)
  ✓  16 [chromium] › e2e/signup.spec.ts:20:5 › 인증번호를 틀리면 넘어가지 못하고, 비밀번호 단계에서 뒤로 가도 입력이 남는다 (1.4s)
  ✓  17 [chromium] › e2e/signup.spec.ts:46:5 › 가입이 끝난 뒤 계좌개설에서 뒤로 가도 가입 요청이 다시 나가지 않는다 (2.0s)
  ✓  18 [chromium] › e2e/signup.spec.ts:59:5 › 이미 가입한 휴대폰번호면 로그인으로 안내한다 (3.9s)
  ✓  19 [chromium] › e2e/transfer.spec.ts:27:7 › 계좌이체 › 임계금액 이하 이체는 OTP 없이 바로 완료된다 (2.6s)
  ✓  20 [chromium] › e2e/transfer.spec.ts:54:7 › 계좌이체 › 없는 계좌번호로는 다음 단계로 갈 수 없다 (1.2s)
  ✓  21 [chromium] › e2e/transfer.spec.ts:62:7 › 계좌이체 › 임계금액 초과 이체는 OTP 인증 후 완료된다 (2.6s)
  ✓  22 [chromium] › e2e/transfer.spec.ts:87:7 › 계좌이체 › OTP를 틀리면 불일치 안내가 뜬다 (2.6s)
  ✓  23 [chromium] › e2e/transfer.spec.ts:104:7 › 계좌이체 › OTP가 만료되면 지급정지가 풀리고 이체입력 화면으로 돌아간다 (2.9s)
  1 skipped
  22 passed (1.0m)
== 2회차 2026-12-25 00:48:15 KST
Running 23 tests using 1 worker
  ✓   1 [chromium] › e2e/account-close.spec.ts:13:7 › 계좌해지 › 잔액이 0원인 계좌는 바로 해지된다 (2.9s)
  ✓   2 [chromium] › e2e/account-close.spec.ts:24:7 › 계좌해지 › 잔액이 남아있으면 해지가 거절된다 (3.3s)
  ✓   3 [chromium] › e2e/account-close.spec.ts:41:7 › 계좌해지 › 가입 중인 상품이 있으면 잔액이 0원이어도 해지가 거절된다 (4.1s)
  ✓   4 [chromium] › e2e/account-close.spec.ts:67:7 › 계좌해지 › 먼저 만든 계좌를 해지하면 홈 대표가 다음 정상 계좌로 바뀌고 입금할 수 있다 (4.3s)
  ✓   5 [chromium] › e2e/auth.spec.ts:6:7 › 로그인/로그아웃 › 올바른 자격증명으로 로그인하면 홈으로 이동한다 (1.0s)
  ✓   6 [chromium] › e2e/auth.spec.ts:11:7 › 로그인/로그아웃 › 잘못된 비밀번호면 에러 메시지가 뜨고 로그인 화면에 머무른다 (878ms)
  ✓   7 [chromium] › e2e/auth.spec.ts:21:7 › 로그인/로그아웃 › 로그아웃하면 로그인 화면으로 돌아가고 인증 쿠키가 지워진다 (1.4s)
  ✓   8 [chromium] › e2e/auth.spec.ts:30:7 › 로그인/로그아웃 › 로그인한 적이 있는 기기는 간편비밀번호만 묻고, 아이디 로그인으로 바꿀 수 있다 (1.3s)
  ✓   9 [chromium] › e2e/deposit-withdraw.spec.ts:6:7 › 입출금 › 입금하면 잔액이 늘고, 그 금액을 출금하면 잔액이 원복된다 (2.0s)
  ✓  10 [chromium] › e2e/deposit-withdraw.spec.ts:26:7 › 입출금 › 출금 가능 금액을 초과하면 다음 버튼이 막힌다 (1.8s)
  ✓  11 [chromium] › e2e/product-subscribe.spec.ts:7:5 › 상품 목록에서 J팜을 가입하면 계약번호와 만기일이 뜬다 (2.5s)
  -  12 [chromium] › e2e/scheduled-transfer.spec.ts:74:7 › 예약·자동이체 › 등록한 자동이체가 예정일에 실행되고 결과가 보이며, 취소하면 멈춘다
  ✓  13 [chromium] › e2e/scheduled-transfer.spec.ts:120:7 › 예약·자동이체 › 1천만 원을 넘으면 인증해야 시작된다 (4.9s)
  ✓  14 [chromium] › e2e/scheduled-transfer.spec.ts:135:7 › 예약·자동이체 › 진행 중인 예약이 있으면 출금 계좌를 해지할 수 없고, 취소하면 해지된다 (5.2s)
  ✓  15 [chromium] › e2e/signup.spec.ts:6:5 › 신규 고객이 회원가입부터 계좌개설까지 마친다 (2.2s)
  ✓  16 [chromium] › e2e/signup.spec.ts:20:5 › 인증번호를 틀리면 넘어가지 못하고, 비밀번호 단계에서 뒤로 가도 입력이 남는다 (1.5s)
  ✓  17 [chromium] › e2e/signup.spec.ts:46:5 › 가입이 끝난 뒤 계좌개설에서 뒤로 가도 가입 요청이 다시 나가지 않는다 (2.0s)
  ✓  18 [chromium] › e2e/signup.spec.ts:59:5 › 이미 가입한 휴대폰번호면 로그인으로 안내한다 (3.9s)
  ✓  19 [chromium] › e2e/transfer.spec.ts:27:7 › 계좌이체 › 임계금액 이하 이체는 OTP 없이 바로 완료된다 (2.6s)
  ✓  20 [chromium] › e2e/transfer.spec.ts:54:7 › 계좌이체 › 없는 계좌번호로는 다음 단계로 갈 수 없다 (1.2s)
  ✓  21 [chromium] › e2e/transfer.spec.ts:62:7 › 계좌이체 › 임계금액 초과 이체는 OTP 인증 후 완료된다 (2.7s)
  ✓  22 [chromium] › e2e/transfer.spec.ts:87:7 › 계좌이체 › OTP를 틀리면 불일치 안내가 뜬다 (2.6s)
  ✓  23 [chromium] › e2e/transfer.spec.ts:104:7 › 계좌이체 › OTP가 만료되면 지급정지가 풀리고 이체입력 화면으로 돌아간다 (2.8s)
  1 skipped
  22 passed (1.0m)
```

4차 묶음의 출력:

```
== 1회차 2026-12-25 01:16:22 KST
Running 25 tests using 1 worker
  ✓   1 [chromium] › e2e/account-close.spec.ts:13:7 › 계좌해지 › 잔액이 0원인 계좌는 바로 해지된다 (3.3s)
  ✓   2 [chromium] › e2e/account-close.spec.ts:24:7 › 계좌해지 › 잔액이 남아있으면 해지가 거절된다 (3.5s)
  ✓   3 [chromium] › e2e/account-close.spec.ts:41:7 › 계좌해지 › 가입 중인 상품이 있으면 잔액이 0원이어도 해지가 거절된다 (4.2s)
  ✓   4 [chromium] › e2e/account-close.spec.ts:67:7 › 계좌해지 › 먼저 만든 계좌를 해지하면 홈 대표가 다음 정상 계좌로 바뀌고 입금할 수 있다 (4.3s)
  ✓   5 [chromium] › e2e/auth.spec.ts:6:7 › 로그인/로그아웃 › 올바른 자격증명으로 로그인하면 홈으로 이동한다 (1.1s)
  ✓   6 [chromium] › e2e/auth.spec.ts:11:7 › 로그인/로그아웃 › 잘못된 비밀번호면 에러 메시지가 뜨고 로그인 화면에 머무른다 (1.0s)
  ✓   7 [chromium] › e2e/auth.spec.ts:21:7 › 로그인/로그아웃 › 로그아웃하면 로그인 화면으로 돌아가고 인증 쿠키가 지워진다 (1.5s)
  ✓   8 [chromium] › e2e/auth.spec.ts:30:7 › 로그인/로그아웃 › 로그인한 적이 있는 기기는 간편비밀번호만 묻고, 아이디 로그인으로 바꿀 수 있다 (1.4s)
  ✓   9 [chromium] › e2e/deposit-withdraw.spec.ts:6:7 › 입출금 › 입금하면 잔액이 늘고, 그 금액을 출금하면 잔액이 원복된다 (2.1s)
  ✓  10 [chromium] › e2e/deposit-withdraw.spec.ts:26:7 › 입출금 › 출금 가능 금액을 초과하면 다음 버튼이 막힌다 (1.8s)
  ✓  11 [chromium] › e2e/product-subscribe.spec.ts:7:5 › 상품 목록에서 J팜을 가입하면 계약번호와 만기일이 뜬다 (2.4s)
  -  12 [chromium] › e2e/scheduled-transfer.spec.ts:74:7 › 예약·자동이체 › 등록한 자동이체가 예정일에 실행되고 결과가 보이며, 취소하면 멈춘다
  ✓  13 [chromium] › e2e/scheduled-transfer.spec.ts:120:7 › 예약·자동이체 › 1천만 원을 넘으면 인증해야 시작된다 (4.8s)
  ✓  14 [chromium] › e2e/scheduled-transfer.spec.ts:135:7 › 예약·자동이체 › 진행 중인 예약이 있으면 출금 계좌를 해지할 수 없고, 취소하면 해지된다 (5.3s)
  ✓  15 [chromium] › e2e/signup.spec.ts:6:5 › 신규 고객이 회원가입부터 계좌개설까지 마친다 (2.3s)
  ✓  16 [chromium] › e2e/signup.spec.ts:20:5 › 인증번호를 틀리면 넘어가지 못하고, 비밀번호 단계에서 뒤로 가도 입력이 남는다 (1.5s)
  ✓  17 [chromium] › e2e/signup.spec.ts:46:5 › 가입이 끝난 뒤 계좌개설에서 뒤로 가도 가입 요청이 다시 나가지 않는다 (2.0s)
  ✓  18 [chromium] › e2e/signup.spec.ts:59:5 › 이미 가입한 휴대폰번호면 로그인으로 안내한다 (3.8s)
  ✓  19 [chromium] › e2e/transfer.spec.ts:27:7 › 계좌이체 › 임계금액 이하 이체는 OTP 없이 바로 완료된다 (2.7s)
  ✓  20 [chromium] › e2e/transfer.spec.ts:54:7 › 계좌이체 › 없는 계좌번호로는 다음 단계로 갈 수 없다 (1.3s)
  ✓  21 [chromium] › e2e/transfer.spec.ts:62:7 › 계좌이체 › 임계금액 초과 이체는 OTP 인증 후 완료된다 (2.6s)
  ✓  22 [chromium] › e2e/transfer.spec.ts:87:7 › 계좌이체 › OTP를 틀리면 불일치 안내가 뜬다 (2.7s)
  ✓  23 [chromium] › e2e/transfer.spec.ts:104:7 › 계좌이체 › OTP가 만료되면 지급정지가 풀리고 이체입력 화면으로 돌아간다 (2.9s)
  ✓  24 [chromium] › e2e/transfer.spec.ts:140:7 › 계좌이체 › 이체는 됐는데 응답이 끊기면, 뒤로 갔다 다시 보내도 한 번만 나간다 (2.9s)
  ✓  25 [chromium] › e2e/transfer.spec.ts:165:7 › 계좌이체 › 고액 이체의 인증 응답이 끊기면 취소라 하지 않고 거래내역을 보게 한다 (2.8s)
  1 skipped
  24 passed (1.1m)
== 2회차 2026-12-25 01:17:31 KST
Running 25 tests using 1 worker
  ✓   1 [chromium] › e2e/account-close.spec.ts:13:7 › 계좌해지 › 잔액이 0원인 계좌는 바로 해지된다 (3.0s)
  ✓   2 [chromium] › e2e/account-close.spec.ts:24:7 › 계좌해지 › 잔액이 남아있으면 해지가 거절된다 (3.5s)
  ✓   3 [chromium] › e2e/account-close.spec.ts:41:7 › 계좌해지 › 가입 중인 상품이 있으면 잔액이 0원이어도 해지가 거절된다 (4.0s)
  ✓   4 [chromium] › e2e/account-close.spec.ts:67:7 › 계좌해지 › 먼저 만든 계좌를 해지하면 홈 대표가 다음 정상 계좌로 바뀌고 입금할 수 있다 (4.0s)
  ✓   5 [chromium] › e2e/auth.spec.ts:6:7 › 로그인/로그아웃 › 올바른 자격증명으로 로그인하면 홈으로 이동한다 (972ms)
  ✓   6 [chromium] › e2e/auth.spec.ts:11:7 › 로그인/로그아웃 › 잘못된 비밀번호면 에러 메시지가 뜨고 로그인 화면에 머무른다 (845ms)
  ✓   7 [chromium] › e2e/auth.spec.ts:21:7 › 로그인/로그아웃 › 로그아웃하면 로그인 화면으로 돌아가고 인증 쿠키가 지워진다 (1.3s)
  ✓   8 [chromium] › e2e/auth.spec.ts:30:7 › 로그인/로그아웃 › 로그인한 적이 있는 기기는 간편비밀번호만 묻고, 아이디 로그인으로 바꿀 수 있다 (1.3s)
  ✓   9 [chromium] › e2e/deposit-withdraw.spec.ts:6:7 › 입출금 › 입금하면 잔액이 늘고, 그 금액을 출금하면 잔액이 원복된다 (2.1s)
  ✓  10 [chromium] › e2e/deposit-withdraw.spec.ts:26:7 › 입출금 › 출금 가능 금액을 초과하면 다음 버튼이 막힌다 (1.8s)
  ✓  11 [chromium] › e2e/product-subscribe.spec.ts:7:5 › 상품 목록에서 J팜을 가입하면 계약번호와 만기일이 뜬다 (2.5s)
  -  12 [chromium] › e2e/scheduled-transfer.spec.ts:74:7 › 예약·자동이체 › 등록한 자동이체가 예정일에 실행되고 결과가 보이며, 취소하면 멈춘다
  ✓  13 [chromium] › e2e/scheduled-transfer.spec.ts:120:7 › 예약·자동이체 › 1천만 원을 넘으면 인증해야 시작된다 (4.9s)
  ✓  14 [chromium] › e2e/scheduled-transfer.spec.ts:135:7 › 예약·자동이체 › 진행 중인 예약이 있으면 출금 계좌를 해지할 수 없고, 취소하면 해지된다 (5.3s)
  ✓  15 [chromium] › e2e/signup.spec.ts:6:5 › 신규 고객이 회원가입부터 계좌개설까지 마친다 (2.3s)
  ✓  16 [chromium] › e2e/signup.spec.ts:20:5 › 인증번호를 틀리면 넘어가지 못하고, 비밀번호 단계에서 뒤로 가도 입력이 남는다 (1.6s)
  ✓  17 [chromium] › e2e/signup.spec.ts:46:5 › 가입이 끝난 뒤 계좌개설에서 뒤로 가도 가입 요청이 다시 나가지 않는다 (2.2s)
  ✓  18 [chromium] › e2e/signup.spec.ts:59:5 › 이미 가입한 휴대폰번호면 로그인으로 안내한다 (3.9s)
  ✓  19 [chromium] › e2e/transfer.spec.ts:27:7 › 계좌이체 › 임계금액 이하 이체는 OTP 없이 바로 완료된다 (2.7s)
  ✓  20 [chromium] › e2e/transfer.spec.ts:54:7 › 계좌이체 › 없는 계좌번호로는 다음 단계로 갈 수 없다 (1.3s)
  ✓  21 [chromium] › e2e/transfer.spec.ts:62:7 › 계좌이체 › 임계금액 초과 이체는 OTP 인증 후 완료된다 (2.7s)
  ✓  22 [chromium] › e2e/transfer.spec.ts:87:7 › 계좌이체 › OTP를 틀리면 불일치 안내가 뜬다 (2.6s)
  ✓  23 [chromium] › e2e/transfer.spec.ts:104:7 › 계좌이체 › OTP가 만료되면 지급정지가 풀리고 이체입력 화면으로 돌아간다 (3.0s)
  ✓  24 [chromium] › e2e/transfer.spec.ts:140:7 › 계좌이체 › 이체는 됐는데 응답이 끊기면, 뒤로 갔다 다시 보내도 한 번만 나간다 (2.9s)
  ✓  25 [chromium] › e2e/transfer.spec.ts:165:7 › 계좌이체 › 고액 이체의 인증 응답이 끊기면 취소라 하지 않고 거래내역을 보게 한다 (3.0s)
  1 skipped
  24 passed (1.1m)
```

5차 묶음의 출력:

```
== 1회차 2026-12-25 01:27:33 KST
Running 25 tests using 1 worker
  ✓   1 [chromium] › e2e/account-close.spec.ts:13:7 › 계좌해지 › 잔액이 0원인 계좌는 바로 해지된다 (3.7s)
  ✓   2 [chromium] › e2e/account-close.spec.ts:24:7 › 계좌해지 › 잔액이 남아있으면 해지가 거절된다 (3.3s)
  ✓   3 [chromium] › e2e/account-close.spec.ts:41:7 › 계좌해지 › 가입 중인 상품이 있으면 잔액이 0원이어도 해지가 거절된다 (4.0s)
  ✓   4 [chromium] › e2e/account-close.spec.ts:67:7 › 계좌해지 › 먼저 만든 계좌를 해지하면 홈 대표가 다음 정상 계좌로 바뀌고 입금할 수 있다 (4.3s)
  ✓   5 [chromium] › e2e/auth.spec.ts:6:7 › 로그인/로그아웃 › 올바른 자격증명으로 로그인하면 홈으로 이동한다 (1.2s)
  ✓   6 [chromium] › e2e/auth.spec.ts:11:7 › 로그인/로그아웃 › 잘못된 비밀번호면 에러 메시지가 뜨고 로그인 화면에 머무른다 (1.1s)
  ✓   7 [chromium] › e2e/auth.spec.ts:21:7 › 로그인/로그아웃 › 로그아웃하면 로그인 화면으로 돌아가고 인증 쿠키가 지워진다 (1.4s)
  ✓   8 [chromium] › e2e/auth.spec.ts:30:7 › 로그인/로그아웃 › 로그인한 적이 있는 기기는 간편비밀번호만 묻고, 아이디 로그인으로 바꿀 수 있다 (1.3s)
  ✓   9 [chromium] › e2e/deposit-withdraw.spec.ts:6:7 › 입출금 › 입금하면 잔액이 늘고, 그 금액을 출금하면 잔액이 원복된다 (2.1s)
  ✓  10 [chromium] › e2e/deposit-withdraw.spec.ts:26:7 › 입출금 › 출금 가능 금액을 초과하면 다음 버튼이 막힌다 (1.7s)
  ✓  11 [chromium] › e2e/product-subscribe.spec.ts:7:5 › 상품 목록에서 J팜을 가입하면 계약번호와 만기일이 뜬다 (2.6s)
  -  12 [chromium] › e2e/scheduled-transfer.spec.ts:74:7 › 예약·자동이체 › 등록한 자동이체가 예정일에 실행되고 결과가 보이며, 취소하면 멈춘다
  ✓  13 [chromium] › e2e/scheduled-transfer.spec.ts:120:7 › 예약·자동이체 › 1천만 원을 넘으면 인증해야 시작된다 (5.0s)
  ✓  14 [chromium] › e2e/scheduled-transfer.spec.ts:135:7 › 예약·자동이체 › 진행 중인 예약이 있으면 출금 계좌를 해지할 수 없고, 취소하면 해지된다 (5.3s)
  ✓  15 [chromium] › e2e/signup.spec.ts:6:5 › 신규 고객이 회원가입부터 계좌개설까지 마친다 (2.2s)
  ✓  16 [chromium] › e2e/signup.spec.ts:20:5 › 인증번호를 틀리면 넘어가지 못하고, 비밀번호 단계에서 뒤로 가도 입력이 남는다 (1.4s)
  ✓  17 [chromium] › e2e/signup.spec.ts:46:5 › 가입이 끝난 뒤 계좌개설에서 뒤로 가도 가입 요청이 다시 나가지 않는다 (2.0s)
  ✓  18 [chromium] › e2e/signup.spec.ts:59:5 › 이미 가입한 휴대폰번호면 로그인으로 안내한다 (3.8s)
  ✓  19 [chromium] › e2e/transfer.spec.ts:27:7 › 계좌이체 › 임계금액 이하 이체는 OTP 없이 바로 완료된다 (2.7s)
  ✓  20 [chromium] › e2e/transfer.spec.ts:54:7 › 계좌이체 › 없는 계좌번호로는 다음 단계로 갈 수 없다 (1.2s)
  ✓  21 [chromium] › e2e/transfer.spec.ts:62:7 › 계좌이체 › 임계금액 초과 이체는 OTP 인증 후 완료된다 (2.6s)
  ✓  22 [chromium] › e2e/transfer.spec.ts:87:7 › 계좌이체 › OTP를 틀리면 불일치 안내가 뜬다 (2.2s)
  ✓  23 [chromium] › e2e/transfer.spec.ts:104:7 › 계좌이체 › OTP가 만료되면 지급정지가 풀리고 이체입력 화면으로 돌아간다 (2.6s)
  ✓  24 [chromium] › e2e/transfer.spec.ts:140:7 › 계좌이체 › 이체는 됐는데 응답이 끊기면, 뒤로 갔다 다시 보내도 한 번만 나간다 (2.6s)
  ✓  25 [chromium] › e2e/transfer.spec.ts:165:7 › 계좌이체 › 고액 이체의 인증 응답이 끊기면 취소라 하지 않고 거래내역을 보게 한다 (2.7s)
  1 skipped
  24 passed (1.1m)
== 2회차 2026-12-25 01:28:41 KST
Running 25 tests using 1 worker
  ✓   1 [chromium] › e2e/account-close.spec.ts:13:7 › 계좌해지 › 잔액이 0원인 계좌는 바로 해지된다 (2.8s)
  ✓   2 [chromium] › e2e/account-close.spec.ts:24:7 › 계좌해지 › 잔액이 남아있으면 해지가 거절된다 (3.0s)
  ✓   3 [chromium] › e2e/account-close.spec.ts:41:7 › 계좌해지 › 가입 중인 상품이 있으면 잔액이 0원이어도 해지가 거절된다 (3.6s)
  ✓   4 [chromium] › e2e/account-close.spec.ts:67:7 › 계좌해지 › 먼저 만든 계좌를 해지하면 홈 대표가 다음 정상 계좌로 바뀌고 입금할 수 있다 (3.6s)
  ✓   5 [chromium] › e2e/auth.spec.ts:6:7 › 로그인/로그아웃 › 올바른 자격증명으로 로그인하면 홈으로 이동한다 (862ms)
  ✓   6 [chromium] › e2e/auth.spec.ts:11:7 › 로그인/로그아웃 › 잘못된 비밀번호면 에러 메시지가 뜨고 로그인 화면에 머무른다 (754ms)
  ✓   7 [chromium] › e2e/auth.spec.ts:21:7 › 로그인/로그아웃 › 로그아웃하면 로그인 화면으로 돌아가고 인증 쿠키가 지워진다 (1.2s)
  ✓   8 [chromium] › e2e/auth.spec.ts:30:7 › 로그인/로그아웃 › 로그인한 적이 있는 기기는 간편비밀번호만 묻고, 아이디 로그인으로 바꿀 수 있다 (1.1s)
  ✓   9 [chromium] › e2e/deposit-withdraw.spec.ts:6:7 › 입출금 › 입금하면 잔액이 늘고, 그 금액을 출금하면 잔액이 원복된다 (1.8s)
  ✓  10 [chromium] › e2e/deposit-withdraw.spec.ts:26:7 › 입출금 › 출금 가능 금액을 초과하면 다음 버튼이 막힌다 (1.5s)
  ✓  11 [chromium] › e2e/product-subscribe.spec.ts:7:5 › 상품 목록에서 J팜을 가입하면 계약번호와 만기일이 뜬다 (2.3s)
  -  12 [chromium] › e2e/scheduled-transfer.spec.ts:74:7 › 예약·자동이체 › 등록한 자동이체가 예정일에 실행되고 결과가 보이며, 취소하면 멈춘다
  ✓  13 [chromium] › e2e/scheduled-transfer.spec.ts:120:7 › 예약·자동이체 › 1천만 원을 넘으면 인증해야 시작된다 (4.2s)
  ✓  14 [chromium] › e2e/scheduled-transfer.spec.ts:135:7 › 예약·자동이체 › 진행 중인 예약이 있으면 출금 계좌를 해지할 수 없고, 취소하면 해지된다 (4.9s)
  ✓  15 [chromium] › e2e/signup.spec.ts:6:5 › 신규 고객이 회원가입부터 계좌개설까지 마친다 (2.0s)
  ✓  16 [chromium] › e2e/signup.spec.ts:20:5 › 인증번호를 틀리면 넘어가지 못하고, 비밀번호 단계에서 뒤로 가도 입력이 남는다 (1.3s)
  ✓  17 [chromium] › e2e/signup.spec.ts:46:5 › 가입이 끝난 뒤 계좌개설에서 뒤로 가도 가입 요청이 다시 나가지 않는다 (1.8s)
  ✓  18 [chromium] › e2e/signup.spec.ts:59:5 › 이미 가입한 휴대폰번호면 로그인으로 안내한다 (3.7s)
  ✓  19 [chromium] › e2e/transfer.spec.ts:27:7 › 계좌이체 › 임계금액 이하 이체는 OTP 없이 바로 완료된다 (2.4s)
  ✓  20 [chromium] › e2e/transfer.spec.ts:54:7 › 계좌이체 › 없는 계좌번호로는 다음 단계로 갈 수 없다 (1.0s)
  ✓  21 [chromium] › e2e/transfer.spec.ts:62:7 › 계좌이체 › 임계금액 초과 이체는 OTP 인증 후 완료된다 (2.4s)
  ✓  22 [chromium] › e2e/transfer.spec.ts:87:7 › 계좌이체 › OTP를 틀리면 불일치 안내가 뜬다 (2.4s)
  ✓  23 [chromium] › e2e/transfer.spec.ts:104:7 › 계좌이체 › OTP가 만료되면 지급정지가 풀리고 이체입력 화면으로 돌아간다 (2.6s)
  ✓  24 [chromium] › e2e/transfer.spec.ts:140:7 › 계좌이체 › 이체는 됐는데 응답이 끊기면, 뒤로 갔다 다시 보내도 한 번만 나간다 (2.4s)
  ✓  25 [chromium] › e2e/transfer.spec.ts:165:7 › 계좌이체 › 고액 이체의 인증 응답이 끊기면 취소라 하지 않고 거래내역을 보게 한다 (2.6s)
  1 skipped
  24 passed (59.7s)
```

6차 묶음의 출력:

```
== 1회차 2026-12-25 01:40:47 KST
Running 25 tests using 1 worker
  ✓   1 [chromium] › e2e/account-close.spec.ts:13:7 › 계좌해지 › 잔액이 0원인 계좌는 바로 해지된다 (3.3s)
  ✓   2 [chromium] › e2e/account-close.spec.ts:24:7 › 계좌해지 › 잔액이 남아있으면 해지가 거절된다 (3.6s)
  ✓   3 [chromium] › e2e/account-close.spec.ts:41:7 › 계좌해지 › 가입 중인 상품이 있으면 잔액이 0원이어도 해지가 거절된다 (4.1s)
  ✓   4 [chromium] › e2e/account-close.spec.ts:67:7 › 계좌해지 › 먼저 만든 계좌를 해지하면 홈 대표가 다음 정상 계좌로 바뀌고 입금할 수 있다 (4.1s)
  ✓   5 [chromium] › e2e/auth.spec.ts:6:7 › 로그인/로그아웃 › 올바른 자격증명으로 로그인하면 홈으로 이동한다 (1.1s)
  ✓   6 [chromium] › e2e/auth.spec.ts:11:7 › 로그인/로그아웃 › 잘못된 비밀번호면 에러 메시지가 뜨고 로그인 화면에 머무른다 (906ms)
  ✓   7 [chromium] › e2e/auth.spec.ts:21:7 › 로그인/로그아웃 › 로그아웃하면 로그인 화면으로 돌아가고 인증 쿠키가 지워진다 (1.4s)
  ✓   8 [chromium] › e2e/auth.spec.ts:30:7 › 로그인/로그아웃 › 로그인한 적이 있는 기기는 간편비밀번호만 묻고, 아이디 로그인으로 바꿀 수 있다 (1.3s)
  ✓   9 [chromium] › e2e/deposit-withdraw.spec.ts:6:7 › 입출금 › 입금하면 잔액이 늘고, 그 금액을 출금하면 잔액이 원복된다 (2.0s)
  ✓  10 [chromium] › e2e/deposit-withdraw.spec.ts:26:7 › 입출금 › 출금 가능 금액을 초과하면 다음 버튼이 막힌다 (1.7s)
  ✓  11 [chromium] › e2e/product-subscribe.spec.ts:7:5 › 상품 목록에서 J팜을 가입하면 계약번호와 만기일이 뜬다 (2.5s)
  -  12 [chromium] › e2e/scheduled-transfer.spec.ts:74:7 › 예약·자동이체 › 등록한 자동이체가 예정일에 실행되고 결과가 보이며, 취소하면 멈춘다
  ✓  13 [chromium] › e2e/scheduled-transfer.spec.ts:120:7 › 예약·자동이체 › 1천만 원을 넘으면 인증해야 시작된다 (4.8s)
  ✓  14 [chromium] › e2e/scheduled-transfer.spec.ts:135:7 › 예약·자동이체 › 진행 중인 예약이 있으면 출금 계좌를 해지할 수 없고, 취소하면 해지된다 (5.2s)
  ✓  15 [chromium] › e2e/signup.spec.ts:6:5 › 신규 고객이 회원가입부터 계좌개설까지 마친다 (2.1s)
  ✓  16 [chromium] › e2e/signup.spec.ts:20:5 › 인증번호를 틀리면 넘어가지 못하고, 비밀번호 단계에서 뒤로 가도 입력이 남는다 (1.4s)
  ✓  17 [chromium] › e2e/signup.spec.ts:46:5 › 가입이 끝난 뒤 계좌개설에서 뒤로 가도 가입 요청이 다시 나가지 않는다 (1.9s)
  ✓  18 [chromium] › e2e/signup.spec.ts:59:5 › 이미 가입한 휴대폰번호면 로그인으로 안내한다 (3.6s)
  ✓  19 [chromium] › e2e/transfer.spec.ts:27:7 › 계좌이체 › 임계금액 이하 이체는 OTP 없이 바로 완료된다 (2.4s)
  ✓  20 [chromium] › e2e/transfer.spec.ts:54:7 › 계좌이체 › 없는 계좌번호로는 다음 단계로 갈 수 없다 (1.1s)
  ✓  21 [chromium] › e2e/transfer.spec.ts:62:7 › 계좌이체 › 임계금액 초과 이체는 OTP 인증 후 완료된다 (2.6s)
  ✓  22 [chromium] › e2e/transfer.spec.ts:87:7 › 계좌이체 › OTP를 틀리면 불일치 안내가 뜬다 (2.5s)
  ✓  23 [chromium] › e2e/transfer.spec.ts:104:7 › 계좌이체 › OTP가 만료되면 지급정지가 풀리고 이체입력 화면으로 돌아간다 (2.7s)
  ✓  24 [chromium] › e2e/transfer.spec.ts:140:7 › 계좌이체 › 이체는 됐는데 응답이 끊기면, 뒤로 갔다 다시 보내도 한 번만 나간다 (2.7s)
  ✓  25 [chromium] › e2e/transfer.spec.ts:166:7 › 계좌이체 › 고액 이체의 인증 응답이 끊기면 취소라 하지 않고 거래내역을 보게 한다 (2.6s)
  1 skipped
  24 passed (1.1m)
== 2회차 2026-12-25 01:41:54 KST
Running 25 tests using 1 worker
  ✓   1 [chromium] › e2e/account-close.spec.ts:13:7 › 계좌해지 › 잔액이 0원인 계좌는 바로 해지된다 (2.7s)
  ✓   2 [chromium] › e2e/account-close.spec.ts:24:7 › 계좌해지 › 잔액이 남아있으면 해지가 거절된다 (3.1s)
  ✓   3 [chromium] › e2e/account-close.spec.ts:41:7 › 계좌해지 › 가입 중인 상품이 있으면 잔액이 0원이어도 해지가 거절된다 (3.9s)
  ✓   4 [chromium] › e2e/account-close.spec.ts:67:7 › 계좌해지 › 먼저 만든 계좌를 해지하면 홈 대표가 다음 정상 계좌로 바뀌고 입금할 수 있다 (3.8s)
  ✓   5 [chromium] › e2e/auth.spec.ts:6:7 › 로그인/로그아웃 › 올바른 자격증명으로 로그인하면 홈으로 이동한다 (864ms)
  ✓   6 [chromium] › e2e/auth.spec.ts:11:7 › 로그인/로그아웃 › 잘못된 비밀번호면 에러 메시지가 뜨고 로그인 화면에 머무른다 (751ms)
  ✓   7 [chromium] › e2e/auth.spec.ts:21:7 › 로그인/로그아웃 › 로그아웃하면 로그인 화면으로 돌아가고 인증 쿠키가 지워진다 (1.2s)
  ✓   8 [chromium] › e2e/auth.spec.ts:30:7 › 로그인/로그아웃 › 로그인한 적이 있는 기기는 간편비밀번호만 묻고, 아이디 로그인으로 바꿀 수 있다 (1.1s)
  ✓   9 [chromium] › e2e/deposit-withdraw.spec.ts:6:7 › 입출금 › 입금하면 잔액이 늘고, 그 금액을 출금하면 잔액이 원복된다 (1.8s)
  ✓  10 [chromium] › e2e/deposit-withdraw.spec.ts:26:7 › 입출금 › 출금 가능 금액을 초과하면 다음 버튼이 막힌다 (1.7s)
  ✓  11 [chromium] › e2e/product-subscribe.spec.ts:7:5 › 상품 목록에서 J팜을 가입하면 계약번호와 만기일이 뜬다 (2.4s)
  -  12 [chromium] › e2e/scheduled-transfer.spec.ts:74:7 › 예약·자동이체 › 등록한 자동이체가 예정일에 실행되고 결과가 보이며, 취소하면 멈춘다
  ✓  13 [chromium] › e2e/scheduled-transfer.spec.ts:120:7 › 예약·자동이체 › 1천만 원을 넘으면 인증해야 시작된다 (4.5s)
  ✓  14 [chromium] › e2e/scheduled-transfer.spec.ts:135:7 › 예약·자동이체 › 진행 중인 예약이 있으면 출금 계좌를 해지할 수 없고, 취소하면 해지된다 (4.6s)
  ✓  15 [chromium] › e2e/signup.spec.ts:6:5 › 신규 고객이 회원가입부터 계좌개설까지 마친다 (2.0s)
  ✓  16 [chromium] › e2e/signup.spec.ts:20:5 › 인증번호를 틀리면 넘어가지 못하고, 비밀번호 단계에서 뒤로 가도 입력이 남는다 (1.4s)
  ✓  17 [chromium] › e2e/signup.spec.ts:46:5 › 가입이 끝난 뒤 계좌개설에서 뒤로 가도 가입 요청이 다시 나가지 않는다 (2.0s)
  ✓  18 [chromium] › e2e/signup.spec.ts:59:5 › 이미 가입한 휴대폰번호면 로그인으로 안내한다 (3.5s)
  ✓  19 [chromium] › e2e/transfer.spec.ts:27:7 › 계좌이체 › 임계금액 이하 이체는 OTP 없이 바로 완료된다 (2.5s)
  ✓  20 [chromium] › e2e/transfer.spec.ts:54:7 › 계좌이체 › 없는 계좌번호로는 다음 단계로 갈 수 없다 (1.1s)
  ✓  21 [chromium] › e2e/transfer.spec.ts:62:7 › 계좌이체 › 임계금액 초과 이체는 OTP 인증 후 완료된다 (2.5s)
  ✓  22 [chromium] › e2e/transfer.spec.ts:87:7 › 계좌이체 › OTP를 틀리면 불일치 안내가 뜬다 (2.4s)
  ✓  23 [chromium] › e2e/transfer.spec.ts:104:7 › 계좌이체 › OTP가 만료되면 지급정지가 풀리고 이체입력 화면으로 돌아간다 (2.7s)
  ✓  24 [chromium] › e2e/transfer.spec.ts:140:7 › 계좌이체 › 이체는 됐는데 응답이 끊기면, 뒤로 갔다 다시 보내도 한 번만 나간다 (2.7s)
  ✓  25 [chromium] › e2e/transfer.spec.ts:166:7 › 계좌이체 › 고액 이체의 인증 응답이 끊기면 취소라 하지 않고 거래내역을 보게 한다 (2.8s)
  1 skipped
  24 passed (1.0m)
```
