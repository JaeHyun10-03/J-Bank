# 프론트 단위 시험이 결함을 잡는지 확인

코드를 한 군데씩 일부러 망가뜨리고 `jest __tests__`를 돌린 뒤 되돌렸다. 망가뜨리지 않으면 90건이 통과한다.

| 망가뜨린 것 | 실패한 시험 |
| --- | --- |
| `lib/recipients.ts` 조회 키에서 계좌번호 제거 | 늦게 온 이전 조회 응답이 새 계좌의 이름을 덮지 않는다 |
| `lib/money-request.ts` 매번 새 멱등키 | 송금·예약 등록에서 응답이 끊긴 뒤 같은 키를 쓴다(2건) |
| `lib/transactions.ts` 날짜 묶음을 UTC로 | 한국 시간으로 날짜를 묶는다 |
| `app/signup/use-signup-guard.ts` 가입 완료 확인 제거 | 뒤로 가서 가입 화면을 열어도 홈으로 보낸다 |
| `app/scheduled-transfers/new/page.tsx` 인증 만료 뒤에도 같은 키 | 다시 등록할 때 새 멱등키를 쓴다(2건) |
