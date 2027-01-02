# 날짜 기준을 고치기 전 코드의 실패 확인 (REQ-14)

`CtrDetectionTasklet`과 `InterestMaturityJobConfig`만 고치기 전(`b2cc862`)으로 되돌린 별도 폴더에서 지금의 시험을 돌렸다.

```
gradlew test --tests '*CtrDetectionJobIntegrationTest' --tests '*InterestMaturityJobIntegrationTest'
CtrDetectionJobIntegrationTest > 기준일은_서버_시간대와_관계없이_한국_시각의_하루다 > [1] zone=UTC, day=2026-09-10 FAILED
InterestMaturityJobIntegrationTest > 만기_판정은_서버_시간대와_관계없이_한국_시각의_하루다 > [1] zone=UTC, day=2019-03-10 FAILED
19 tests completed, 2 failed
```

- 고액현금거래: 그날의 합계 1,500원이어야 하는데 9시간 밀린 하루의 60,800원이 나왔다.
- 만기이자: 아직 만기가 아닌 계약 두 건이 `ACTIVE`가 아니라 `MATURED`가 됐다.
- 서버 시간대가 Asia/Seoul인 시험은 통과했다. 시간대 때문에 생긴 결함이 맞다. 고친 코드에서는 모두 통과한다(`verify`).
