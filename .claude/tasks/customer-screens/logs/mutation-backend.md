# 서버 시험이 결함을 잡는지 확인

코드를 한 가지씩 일부러 망가뜨리고 해당 시험만 돌린 뒤 되돌렸다.

| 망가뜨린 것 | 실패한 시험 |
| --- | --- |
| 예약의 행 잠금 제거(`ScheduledTransferRepository`의 `for no key update` 3곳) | `ScheduledTransferRaceScenarioTest` 5건: 먼저 실행됐으면 취소가 기다림, 두 서버 동시 실행, 같은 키 동시 등록, 19건에서 동시 등록, 먼저 취소됐으면 넘어감. `*Scheduled*` 61건 중 나머지 56건은 통과 |
| 예약 인증 확인의 출금 계좌 상태 검사 제거 | 인증하는 사이 출금 계좌가 정지되면 시작하지 않는다 |
| 이미 쓴 번호를 만료로 처리(수정 전 동작) | `TransferOtpRaceScenarioTest` 정답만 동시에 넣으면 반드시 한 번 완료된다 |
| 데모 설정과 상관없이 인증번호 노출(가입·예약) | `DemoCodeHiddenIntegrationTest` 2건 |
