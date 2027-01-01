# 전체 e2e 결과

`playwright test --trace off`. 백엔드는 지금 코드의 jar로 만든 컨테이너(체험 로그인과 인증번호 노출 켬), 로그는 실제 alloy와 Loki, 프론트는 프로덕션 빌드다. 같은 DB에서 2회 연속 통과, 건너뜀 0.

그 전에 실패한 것과 원인:

| 실행 | 실패 | 원인과 처리 |
| --- | --- | --- |
| 어드민 로그 시험 1차 | 3건 중 2건 | 시험을 쓰면서 난 실패. 배치를 돌리는 도우미가 `core` 프로필을 빠뜨렸다 |
| 어드민 로그 시험 2차 | 3건 중 1건 | 메뉴를 누른 직후 새로고침해 이동이 끊겼다. 주소로 이동하게 바꿨다. 배치 로그는 Loki에서 찾았다 |
| 전체 1차 | 기존 시험 "이상거래를 맡아 의심으로 확정" 1건 | 결론을 저장하는 동안 창 뒤의 목록 조건을 바꿔, 저장 전에 나간 조회가 마지막 결과로 남았다. 저장 중에는 창이 닫히지 않아 사람은 목록을 만질 수 없다. 창이 닫히기를 기다리게 시험을 고쳤다 |

어드민 로그 시험은 배치 컨테이너를 실제로 돌리고 수집을 기다려 한 건이 30초쯤 걸린다.

고친 뒤 2회 연속 통과했고, 로그 검색을 나눠 찾게 바꾼 다음(`ae33d3d`) 그 코드로 처음부터 다시 2회 돌렸다. 아래가 그 결과다(34건 2회 통과).

```
== 1회차 2027-01-01 23:17:27 KST
Running 34 tests using 1 worker
  ✓   1 [chromium] › e2e/account-close.spec.ts:13:7 › 계좌해지 › 잔액이 0원인 계좌는 바로 해지된다 (3.1s)
  ✓   2 [chromium] › e2e/account-close.spec.ts:24:7 › 계좌해지 › 잔액이 남아있으면 해지가 거절된다 (3.3s)
  ✓   3 [chromium] › e2e/account-close.spec.ts:41:7 › 계좌해지 › 가입 중인 상품이 있으면 잔액이 0원이어도 해지가 거절된다 (4.2s)
  ✓   4 [chromium] › e2e/account-close.spec.ts:67:7 › 계좌해지 › 먼저 만든 계좌를 해지하면 홈 대표가 다음 정상 계좌로 바뀌고 입금할 수 있다 (3.8s)
  ✓   5 [chromium] › e2e/admin-logs.spec.ts:37:7 › 어드민 로그와 배치 › 감사로그의 요청 번호에서 그 요청의 서버 로그로 이어진다 (5.2s)
  ✓   6 [chromium] › e2e/admin-logs.spec.ts:76:7 › 어드민 로그와 배치 › 장부가 어긋나면 요약에서 알고, 어긋난 계좌와 배치 로그를 찾는다 (29.4s)
  ✓   7 [chromium] › e2e/admin-logs.spec.ts:126:7 › 어드민 로그와 배치 › 하루 1천만 원 이상의 현금 거래가 목록에 나오고 체험 계정에는 가려진다 (16.4s)
  ✓   8 [chromium] › e2e/admin.spec.ts:82:7 › 어드민 › 정지하면 고객의 이체가 막히고, 다른 운영자가 승인해야 다시 보낼 수 있다 (11.2s)
  ✓   9 [chromium] › e2e/admin.spec.ts:144:7 › 어드민 › 이상거래를 맡아 의심으로 확정하면 다시 바꿀 수 없고 계좌는 그대로다 (5.4s)
  ✓  10 [chromium] › e2e/admin.spec.ts:177:7 › 어드민 › 체험은 가린 값만 보고 아무것도 바꾸지 못한다 (4.0s)
  ✓  11 [chromium] › e2e/admin.spec.ts:201:7 › 어드민 › 한 브라우저에서 고객과 운영자가 서로를 로그아웃시키지 않는다 (4.9s)
  ✓  12 [chromium] › e2e/auth.spec.ts:6:7 › 로그인/로그아웃 › 올바른 자격증명으로 로그인하면 홈으로 이동한다 (907ms)
  ✓  13 [chromium] › e2e/auth.spec.ts:11:7 › 로그인/로그아웃 › 잘못된 비밀번호면 에러 메시지가 뜨고 로그인 화면에 머무른다 (850ms)
  ✓  14 [chromium] › e2e/auth.spec.ts:21:7 › 로그인/로그아웃 › 로그아웃하면 로그인 화면으로 돌아가고 인증 쿠키가 지워진다 (1.2s)
  ✓  15 [chromium] › e2e/auth.spec.ts:30:7 › 로그인/로그아웃 › 로그인한 적이 있는 기기는 간편비밀번호만 묻고, 아이디 로그인으로 바꿀 수 있다 (1.1s)
  ✓  16 [chromium] › e2e/deposit-withdraw.spec.ts:6:7 › 입출금 › 입금하면 잔액이 늘고, 그 금액을 출금하면 잔액이 원복된다 (1.7s)
  ✓  17 [chromium] › e2e/deposit-withdraw.spec.ts:26:7 › 입출금 › 출금 가능 금액을 초과하면 다음 버튼이 막힌다 (1.4s)
  ✓  18 [chromium] › e2e/product-subscribe.spec.ts:7:5 › 상품 목록에서 J팜을 가입하면 계약번호와 만기일이 뜬다 (2.2s)
  ✓  19 [chromium] › e2e/scheduled-transfer.spec.ts:74:7 › 예약·자동이체 › 등록한 자동이체가 예정일에 실행되고 결과가 보이며, 취소하면 멈춘다 (39.5s)
  ✓  20 [chromium] › e2e/scheduled-transfer.spec.ts:120:7 › 예약·자동이체 › 1천만 원을 넘으면 인증해야 시작된다 (4.5s)
  ✓  21 [chromium] › e2e/scheduled-transfer.spec.ts:135:7 › 예약·자동이체 › 진행 중인 예약이 있으면 출금 계좌를 해지할 수 없고, 취소하면 해지된다 (4.6s)
  ✓  22 [chromium] › e2e/signup.spec.ts:6:5 › 신규 고객이 회원가입부터 계좌개설까지 마친다 (2.1s)
  ✓  23 [chromium] › e2e/signup.spec.ts:20:5 › 인증번호를 틀리면 넘어가지 못하고, 비밀번호 단계에서 뒤로 가도 입력이 남는다 (1.3s)
  ✓  24 [chromium] › e2e/signup.spec.ts:46:5 › 가입이 끝난 뒤 계좌개설에서 뒤로 가도 가입 요청이 다시 나가지 않는다 (1.9s)
  ✓  25 [chromium] › e2e/signup.spec.ts:59:5 › 이미 가입한 휴대폰번호면 로그인으로 안내한다 (3.4s)
  ✓  26 [chromium] › e2e/transfer.spec.ts:27:7 › 계좌이체 › 임계금액 이하 이체는 OTP 없이 바로 완료된다 (2.4s)
  ✓  27 [chromium] › e2e/transfer.spec.ts:54:7 › 계좌이체 › 없는 계좌번호로는 다음 단계로 갈 수 없다 (1.2s)
  ✓  28 [chromium] › e2e/transfer.spec.ts:62:7 › 계좌이체 › 임계금액 초과 이체는 OTP 인증 후 완료된다 (2.6s)
  ✓  29 [chromium] › e2e/transfer.spec.ts:87:7 › 계좌이체 › OTP를 틀리면 불일치 안내가 뜬다 (2.6s)
  ✓  30 [chromium] › e2e/transfer.spec.ts:104:7 › 계좌이체 › OTP가 만료되면 지급정지가 풀리고 이체입력 화면으로 돌아간다 (4.8s)
  ✓  31 [chromium] › e2e/transfer.spec.ts:164:9 › 계좌이체 › 늦는 출금 중 취소를 눌러도 같은 출금은 한 번만 처리된다 (2.9s)
  ✓  32 [chromium] › e2e/transfer.spec.ts:164:9 › 계좌이체 › 늦는 출금 중 브라우저 뒤로가기를 눌러도 같은 출금은 한 번만 처리된다 (2.9s)
  ✓  33 [chromium] › e2e/transfer.spec.ts:213:7 › 계좌이체 › 이체는 됐는데 응답이 끊기면, 뒤로 갔다 다시 보내도 한 번만 나간다 (2.9s)
  ✓  34 [chromium] › e2e/transfer.spec.ts:239:7 › 계좌이체 › 고액 이체의 인증 응답이 끊기면 취소라 하지 않고 거래내역을 보게 한다 (2.8s)
  34 passed (3.1m)
== 2회차 2027-01-01 23:20:32 KST
Running 34 tests using 1 worker
  ✓   1 [chromium] › e2e/account-close.spec.ts:13:7 › 계좌해지 › 잔액이 0원인 계좌는 바로 해지된다 (2.7s)
  ✓   2 [chromium] › e2e/account-close.spec.ts:24:7 › 계좌해지 › 잔액이 남아있으면 해지가 거절된다 (3.0s)
  ✓   3 [chromium] › e2e/account-close.spec.ts:41:7 › 계좌해지 › 가입 중인 상품이 있으면 잔액이 0원이어도 해지가 거절된다 (3.7s)
  ✓   4 [chromium] › e2e/account-close.spec.ts:67:7 › 계좌해지 › 먼저 만든 계좌를 해지하면 홈 대표가 다음 정상 계좌로 바뀌고 입금할 수 있다 (3.7s)
  ✓   5 [chromium] › e2e/admin-logs.spec.ts:37:7 › 어드민 로그와 배치 › 감사로그의 요청 번호에서 그 요청의 서버 로그로 이어진다 (5.4s)
  ✓   6 [chromium] › e2e/admin-logs.spec.ts:76:7 › 어드민 로그와 배치 › 장부가 어긋나면 요약에서 알고, 어긋난 계좌와 배치 로그를 찾는다 (29.1s)
  ✓   7 [chromium] › e2e/admin-logs.spec.ts:126:7 › 어드민 로그와 배치 › 하루 1천만 원 이상의 현금 거래가 목록에 나오고 체험 계정에는 가려진다 (16.6s)
  ✓   8 [chromium] › e2e/admin.spec.ts:82:7 › 어드민 › 정지하면 고객의 이체가 막히고, 다른 운영자가 승인해야 다시 보낼 수 있다 (11.8s)
  ✓   9 [chromium] › e2e/admin.spec.ts:144:7 › 어드민 › 이상거래를 맡아 의심으로 확정하면 다시 바꿀 수 없고 계좌는 그대로다 (5.9s)
  ✓  10 [chromium] › e2e/admin.spec.ts:177:7 › 어드민 › 체험은 가린 값만 보고 아무것도 바꾸지 못한다 (4.4s)
  ✓  11 [chromium] › e2e/admin.spec.ts:201:7 › 어드민 › 한 브라우저에서 고객과 운영자가 서로를 로그아웃시키지 않는다 (5.5s)
  ✓  12 [chromium] › e2e/auth.spec.ts:6:7 › 로그인/로그아웃 › 올바른 자격증명으로 로그인하면 홈으로 이동한다 (969ms)
  ✓  13 [chromium] › e2e/auth.spec.ts:11:7 › 로그인/로그아웃 › 잘못된 비밀번호면 에러 메시지가 뜨고 로그인 화면에 머무른다 (999ms)
  ✓  14 [chromium] › e2e/auth.spec.ts:21:7 › 로그인/로그아웃 › 로그아웃하면 로그인 화면으로 돌아가고 인증 쿠키가 지워진다 (1.2s)
  ✓  15 [chromium] › e2e/auth.spec.ts:30:7 › 로그인/로그아웃 › 로그인한 적이 있는 기기는 간편비밀번호만 묻고, 아이디 로그인으로 바꿀 수 있다 (1.2s)
  ✓  16 [chromium] › e2e/deposit-withdraw.spec.ts:6:7 › 입출금 › 입금하면 잔액이 늘고, 그 금액을 출금하면 잔액이 원복된다 (1.8s)
  ✓  17 [chromium] › e2e/deposit-withdraw.spec.ts:26:7 › 입출금 › 출금 가능 금액을 초과하면 다음 버튼이 막힌다 (1.5s)
  ✓  18 [chromium] › e2e/product-subscribe.spec.ts:7:5 › 상품 목록에서 J팜을 가입하면 계약번호와 만기일이 뜬다 (2.1s)
  ✓  19 [chromium] › e2e/scheduled-transfer.spec.ts:74:7 › 예약·자동이체 › 등록한 자동이체가 예정일에 실행되고 결과가 보이며, 취소하면 멈춘다 (30.1s)
  ✓  20 [chromium] › e2e/scheduled-transfer.spec.ts:120:7 › 예약·자동이체 › 1천만 원을 넘으면 인증해야 시작된다 (4.3s)
  ✓  21 [chromium] › e2e/scheduled-transfer.spec.ts:135:7 › 예약·자동이체 › 진행 중인 예약이 있으면 출금 계좌를 해지할 수 없고, 취소하면 해지된다 (4.6s)
  ✓  22 [chromium] › e2e/signup.spec.ts:6:5 › 신규 고객이 회원가입부터 계좌개설까지 마친다 (1.9s)
  ✓  23 [chromium] › e2e/signup.spec.ts:20:5 › 인증번호를 틀리면 넘어가지 못하고, 비밀번호 단계에서 뒤로 가도 입력이 남는다 (1.3s)
  ✓  24 [chromium] › e2e/signup.spec.ts:46:5 › 가입이 끝난 뒤 계좌개설에서 뒤로 가도 가입 요청이 다시 나가지 않는다 (1.6s)
  ✓  25 [chromium] › e2e/signup.spec.ts:59:5 › 이미 가입한 휴대폰번호면 로그인으로 안내한다 (3.2s)
  ✓  26 [chromium] › e2e/transfer.spec.ts:27:7 › 계좌이체 › 임계금액 이하 이체는 OTP 없이 바로 완료된다 (2.3s)
  ✓  27 [chromium] › e2e/transfer.spec.ts:54:7 › 계좌이체 › 없는 계좌번호로는 다음 단계로 갈 수 없다 (1.0s)
  ✓  28 [chromium] › e2e/transfer.spec.ts:62:7 › 계좌이체 › 임계금액 초과 이체는 OTP 인증 후 완료된다 (2.3s)
  ✓  29 [chromium] › e2e/transfer.spec.ts:87:7 › 계좌이체 › OTP를 틀리면 불일치 안내가 뜬다 (2.4s)
  ✓  30 [chromium] › e2e/transfer.spec.ts:104:7 › 계좌이체 › OTP가 만료되면 지급정지가 풀리고 이체입력 화면으로 돌아간다 (4.0s)
  ✓  31 [chromium] › e2e/transfer.spec.ts:164:9 › 계좌이체 › 늦는 출금 중 취소를 눌러도 같은 출금은 한 번만 처리된다 (2.6s)
  ✓  32 [chromium] › e2e/transfer.spec.ts:164:9 › 계좌이체 › 늦는 출금 중 브라우저 뒤로가기를 눌러도 같은 출금은 한 번만 처리된다 (2.5s)
  ✓  33 [chromium] › e2e/transfer.spec.ts:213:7 › 계좌이체 › 이체는 됐는데 응답이 끊기면, 뒤로 갔다 다시 보내도 한 번만 나간다 (2.4s)
  ✓  34 [chromium] › e2e/transfer.spec.ts:239:7 › 계좌이체 › 고액 이체의 인증 응답이 끊기면 취소라 하지 않고 거래내역을 보게 한다 (2.4s)
  34 passed (2.9m)
```

## 결과 검증 뒤의 재실행

결과 검증에서 고친 코드(`beae74a`)로 2회 돌렸다. **33건 통과, 1건 건너뜀이라 완료 기준(건너뜀 0)을 채우지 못했다.** 자정을 넘겨 시작해, 09:00(한국 시간)부터 실행되는 자동이체 시험이 건너뛰어졌다. 09:00 이후에 전체를 다시 2회 돌린다.

```
== 1회차 2027-01-01 23:59:50 KST
Running 34 tests using 1 worker
  ✓   1 [chromium] › e2e/account-close.spec.ts:13:7 › 계좌해지 › 잔액이 0원인 계좌는 바로 해지된다 (3.7s)
  ✓   2 [chromium] › e2e/account-close.spec.ts:24:7 › 계좌해지 › 잔액이 남아있으면 해지가 거절된다 (3.7s)
  ✓   3 [chromium] › e2e/account-close.spec.ts:41:7 › 계좌해지 › 가입 중인 상품이 있으면 잔액이 0원이어도 해지가 거절된다 (4.3s)
  ✓   4 [chromium] › e2e/account-close.spec.ts:67:7 › 계좌해지 › 먼저 만든 계좌를 해지하면 홈 대표가 다음 정상 계좌로 바뀌고 입금할 수 있다 (4.3s)
  ✓   5 [chromium] › e2e/admin-logs.spec.ts:37:7 › 어드민 로그와 배치 › 감사로그의 요청 번호에서 그 요청의 서버 로그로 이어진다 (6.7s)
  ✓   6 [chromium] › e2e/admin-logs.spec.ts:76:7 › 어드민 로그와 배치 › 장부가 어긋나면 요약에서 알고, 어긋난 계좌와 배치 로그를 찾는다 (32.8s)
  ✓   7 [chromium] › e2e/admin-logs.spec.ts:126:7 › 어드민 로그와 배치 › 하루 1천만 원 이상의 현금 거래가 목록에 나오고 체험 계정에는 가려진다 (18.9s)
  ✓   8 [chromium] › e2e/admin.spec.ts:82:7 › 어드민 › 정지하면 고객의 이체가 막히고, 다른 운영자가 승인해야 다시 보낼 수 있다 (13.7s)
  ✓   9 [chromium] › e2e/admin.spec.ts:144:7 › 어드민 › 이상거래를 맡아 의심으로 확정하면 다시 바꿀 수 없고 계좌는 그대로다 (6.1s)
  ✓  10 [chromium] › e2e/admin.spec.ts:177:7 › 어드민 › 체험은 가린 값만 보고 아무것도 바꾸지 못한다 (4.7s)
  ✓  11 [chromium] › e2e/admin.spec.ts:201:7 › 어드민 › 한 브라우저에서 고객과 운영자가 서로를 로그아웃시키지 않는다 (5.7s)
  ✓  12 [chromium] › e2e/auth.spec.ts:6:7 › 로그인/로그아웃 › 올바른 자격증명으로 로그인하면 홈으로 이동한다 (1.1s)
  ✓  13 [chromium] › e2e/auth.spec.ts:11:7 › 로그인/로그아웃 › 잘못된 비밀번호면 에러 메시지가 뜨고 로그인 화면에 머무른다 (1.0s)
  ✓  14 [chromium] › e2e/auth.spec.ts:21:7 › 로그인/로그아웃 › 로그아웃하면 로그인 화면으로 돌아가고 인증 쿠키가 지워진다 (1.3s)
  ✓  15 [chromium] › e2e/auth.spec.ts:30:7 › 로그인/로그아웃 › 로그인한 적이 있는 기기는 간편비밀번호만 묻고, 아이디 로그인으로 바꿀 수 있다 (1.3s)
  ✓  16 [chromium] › e2e/deposit-withdraw.spec.ts:6:7 › 입출금 › 입금하면 잔액이 늘고, 그 금액을 출금하면 잔액이 원복된다 (2.0s)
  ✓  17 [chromium] › e2e/deposit-withdraw.spec.ts:26:7 › 입출금 › 출금 가능 금액을 초과하면 다음 버튼이 막힌다 (1.8s)
  ✓  18 [chromium] › e2e/product-subscribe.spec.ts:7:5 › 상품 목록에서 J팜을 가입하면 계약번호와 만기일이 뜬다 (2.4s)
  -  19 [chromium] › e2e/scheduled-transfer.spec.ts:74:7 › 예약·자동이체 › 등록한 자동이체가 예정일에 실행되고 결과가 보이며, 취소하면 멈춘다
  ✓  20 [chromium] › e2e/scheduled-transfer.spec.ts:120:7 › 예약·자동이체 › 1천만 원을 넘으면 인증해야 시작된다 (5.0s)
  ✓  21 [chromium] › e2e/scheduled-transfer.spec.ts:135:7 › 예약·자동이체 › 진행 중인 예약이 있으면 출금 계좌를 해지할 수 없고, 취소하면 해지된다 (5.4s)
  ✓  22 [chromium] › e2e/signup.spec.ts:6:5 › 신규 고객이 회원가입부터 계좌개설까지 마친다 (2.2s)
  ✓  23 [chromium] › e2e/signup.spec.ts:20:5 › 인증번호를 틀리면 넘어가지 못하고, 비밀번호 단계에서 뒤로 가도 입력이 남는다 (1.5s)
  ✓  24 [chromium] › e2e/signup.spec.ts:46:5 › 가입이 끝난 뒤 계좌개설에서 뒤로 가도 가입 요청이 다시 나가지 않는다 (2.0s)
  ✓  25 [chromium] › e2e/signup.spec.ts:59:5 › 이미 가입한 휴대폰번호면 로그인으로 안내한다 (3.7s)
  ✓  26 [chromium] › e2e/transfer.spec.ts:27:7 › 계좌이체 › 임계금액 이하 이체는 OTP 없이 바로 완료된다 (2.6s)
  ✓  27 [chromium] › e2e/transfer.spec.ts:54:7 › 계좌이체 › 없는 계좌번호로는 다음 단계로 갈 수 없다 (1.2s)
  ✓  28 [chromium] › e2e/transfer.spec.ts:62:7 › 계좌이체 › 임계금액 초과 이체는 OTP 인증 후 완료된다 (2.6s)
  ✓  29 [chromium] › e2e/transfer.spec.ts:87:7 › 계좌이체 › OTP를 틀리면 불일치 안내가 뜬다 (2.6s)
  ✓  30 [chromium] › e2e/transfer.spec.ts:104:7 › 계좌이체 › OTP가 만료되면 지급정지가 풀리고 이체입력 화면으로 돌아간다 (4.5s)
  ✓  31 [chromium] › e2e/transfer.spec.ts:164:9 › 계좌이체 › 늦는 출금 중 취소를 눌러도 같은 출금은 한 번만 처리된다 (2.8s)
  ✓  32 [chromium] › e2e/transfer.spec.ts:164:9 › 계좌이체 › 늦는 출금 중 브라우저 뒤로가기를 눌러도 같은 출금은 한 번만 처리된다 (2.9s)
  ✓  33 [chromium] › e2e/transfer.spec.ts:213:7 › 계좌이체 › 이체는 됐는데 응답이 끊기면, 뒤로 갔다 다시 보내도 한 번만 나간다 (2.9s)
  ✓  34 [chromium] › e2e/transfer.spec.ts:239:7 › 계좌이체 › 고액 이체의 인증 응답이 끊기면 취소라 하지 않고 거래내역을 보게 한다 (2.9s)
  1 skipped
  33 passed (2.8m)
== 2회차 2027-01-02 00:02:36 KST
Running 34 tests using 1 worker
  ✓   1 [chromium] › e2e/account-close.spec.ts:13:7 › 계좌해지 › 잔액이 0원인 계좌는 바로 해지된다 (3.0s)
  ✓   2 [chromium] › e2e/account-close.spec.ts:24:7 › 계좌해지 › 잔액이 남아있으면 해지가 거절된다 (3.4s)
  ✓   3 [chromium] › e2e/account-close.spec.ts:41:7 › 계좌해지 › 가입 중인 상품이 있으면 잔액이 0원이어도 해지가 거절된다 (4.0s)
  ✓   4 [chromium] › e2e/account-close.spec.ts:67:7 › 계좌해지 › 먼저 만든 계좌를 해지하면 홈 대표가 다음 정상 계좌로 바뀌고 입금할 수 있다 (3.9s)
  ✓   5 [chromium] › e2e/admin-logs.spec.ts:37:7 › 어드민 로그와 배치 › 감사로그의 요청 번호에서 그 요청의 서버 로그로 이어진다 (5.5s)
  ✓   6 [chromium] › e2e/admin-logs.spec.ts:76:7 › 어드민 로그와 배치 › 장부가 어긋나면 요약에서 알고, 어긋난 계좌와 배치 로그를 찾는다 (30.9s)
  ✓   7 [chromium] › e2e/admin-logs.spec.ts:126:7 › 어드민 로그와 배치 › 하루 1천만 원 이상의 현금 거래가 목록에 나오고 체험 계정에는 가려진다 (18.7s)
  ✓   8 [chromium] › e2e/admin.spec.ts:82:7 › 어드민 › 정지하면 고객의 이체가 막히고, 다른 운영자가 승인해야 다시 보낼 수 있다 (12.6s)
  ✓   9 [chromium] › e2e/admin.spec.ts:144:7 › 어드민 › 이상거래를 맡아 의심으로 확정하면 다시 바꿀 수 없고 계좌는 그대로다 (6.4s)
  ✓  10 [chromium] › e2e/admin.spec.ts:177:7 › 어드민 › 체험은 가린 값만 보고 아무것도 바꾸지 못한다 (5.0s)
  ✓  11 [chromium] › e2e/admin.spec.ts:201:7 › 어드민 › 한 브라우저에서 고객과 운영자가 서로를 로그아웃시키지 않는다 (5.9s)
  ✓  12 [chromium] › e2e/auth.spec.ts:6:7 › 로그인/로그아웃 › 올바른 자격증명으로 로그인하면 홈으로 이동한다 (1.0s)
  ✓  13 [chromium] › e2e/auth.spec.ts:11:7 › 로그인/로그아웃 › 잘못된 비밀번호면 에러 메시지가 뜨고 로그인 화면에 머무른다 (883ms)
  ✓  14 [chromium] › e2e/auth.spec.ts:21:7 › 로그인/로그아웃 › 로그아웃하면 로그인 화면으로 돌아가고 인증 쿠키가 지워진다 (1.3s)
  ✓  15 [chromium] › e2e/auth.spec.ts:30:7 › 로그인/로그아웃 › 로그인한 적이 있는 기기는 간편비밀번호만 묻고, 아이디 로그인으로 바꿀 수 있다 (1.2s)
  ✓  16 [chromium] › e2e/deposit-withdraw.spec.ts:6:7 › 입출금 › 입금하면 잔액이 늘고, 그 금액을 출금하면 잔액이 원복된다 (1.9s)
  ✓  17 [chromium] › e2e/deposit-withdraw.spec.ts:26:7 › 입출금 › 출금 가능 금액을 초과하면 다음 버튼이 막힌다 (1.6s)
  ✓  18 [chromium] › e2e/product-subscribe.spec.ts:7:5 › 상품 목록에서 J팜을 가입하면 계약번호와 만기일이 뜬다 (2.3s)
  -  19 [chromium] › e2e/scheduled-transfer.spec.ts:74:7 › 예약·자동이체 › 등록한 자동이체가 예정일에 실행되고 결과가 보이며, 취소하면 멈춘다
  ✓  20 [chromium] › e2e/scheduled-transfer.spec.ts:120:7 › 예약·자동이체 › 1천만 원을 넘으면 인증해야 시작된다 (4.7s)
  ✓  21 [chromium] › e2e/scheduled-transfer.spec.ts:135:7 › 예약·자동이체 › 진행 중인 예약이 있으면 출금 계좌를 해지할 수 없고, 취소하면 해지된다 (5.1s)
  ✓  22 [chromium] › e2e/signup.spec.ts:6:5 › 신규 고객이 회원가입부터 계좌개설까지 마친다 (2.2s)
  ✓  23 [chromium] › e2e/signup.spec.ts:20:5 › 인증번호를 틀리면 넘어가지 못하고, 비밀번호 단계에서 뒤로 가도 입력이 남는다 (1.4s)
  ✓  24 [chromium] › e2e/signup.spec.ts:46:5 › 가입이 끝난 뒤 계좌개설에서 뒤로 가도 가입 요청이 다시 나가지 않는다 (1.9s)
  ✓  25 [chromium] › e2e/signup.spec.ts:59:5 › 이미 가입한 휴대폰번호면 로그인으로 안내한다 (3.7s)
  ✓  26 [chromium] › e2e/transfer.spec.ts:27:7 › 계좌이체 › 임계금액 이하 이체는 OTP 없이 바로 완료된다 (2.6s)
  ✓  27 [chromium] › e2e/transfer.spec.ts:54:7 › 계좌이체 › 없는 계좌번호로는 다음 단계로 갈 수 없다 (1.2s)
  ✓  28 [chromium] › e2e/transfer.spec.ts:62:7 › 계좌이체 › 임계금액 초과 이체는 OTP 인증 후 완료된다 (2.5s)
  ✓  29 [chromium] › e2e/transfer.spec.ts:87:7 › 계좌이체 › OTP를 틀리면 불일치 안내가 뜬다 (2.7s)
  ✓  30 [chromium] › e2e/transfer.spec.ts:104:7 › 계좌이체 › OTP가 만료되면 지급정지가 풀리고 이체입력 화면으로 돌아간다 (4.8s)
  ✓  31 [chromium] › e2e/transfer.spec.ts:164:9 › 계좌이체 › 늦는 출금 중 취소를 눌러도 같은 출금은 한 번만 처리된다 (2.9s)
  ✓  32 [chromium] › e2e/transfer.spec.ts:164:9 › 계좌이체 › 늦는 출금 중 브라우저 뒤로가기를 눌러도 같은 출금은 한 번만 처리된다 (2.9s)
  ✓  33 [chromium] › e2e/transfer.spec.ts:213:7 › 계좌이체 › 이체는 됐는데 응답이 끊기면, 뒤로 갔다 다시 보내도 한 번만 나간다 (2.9s)
  ✓  34 [chromium] › e2e/transfer.spec.ts:239:7 › 계좌이체 › 고액 이체의 인증 응답이 끊기면 취소라 하지 않고 거래내역을 보게 한다 (3.1s)
  1 skipped
  33 passed (2.6m)
```
