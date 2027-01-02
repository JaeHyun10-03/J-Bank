# 부팅 작업 시험

`bash infra/compose/tests/boot-test.sh`를 2027-01-02에 작업 컨테이너(util-linux flock, GNU date, python3)에서 돌린 결과.
일마감은 CTR 뒤, 원장 대사 앞에서 돌고, 막혀도 대사와 이상거래 탐지가 이어진다.

```
ok   정상 종료
ok   최신 revision으로 교체
ok   배치 순서·따라잡기 날짜
ok   중단 기록 정리 SQL(잡·스텝)
ok   정리 SQL이 잡 실행도 바꿈
ok   두 번째 부팅 정상 종료
ok   두 번째 부팅 교체 없음
ok   두 번째 부팅은 대사만
ok   이자 건너뜀 기록
ok   라벨 없음 → 교체 안 함
ok   라벨 없음이어도 배치 실행
ok   같은 revision → 교체 안 함
ok   pull 실패 → 유지
ok   pull 실패여도 배치 실행·정상 종료
ok   git 실패 기록
ok   git 실패여도 교체·배치
ok   준비 초과 → 실패 종료
ok   준비 초과 → 배치·교체 없음
ok   중간 실패 → 실패 종료
ok   실패한 날 이후 CTR 미실행
ok   실패해도 대사·FDS 실행
ok   다음 부팅에서 실패한 날부터 재시도
ok   일마감 막힘 → 실패 종료
ok   일마감 막힘 → 뒤의 날은 돌리지 않음
ok   일마감 막힘 → 대사 실행
ok   일마감 막힘 → FDS 실행
ok   다음 부팅에서 막힌 날부터 재시도
ok   기록 없음 → 어제만
ok   CD 먼저 → 부팅은 기다렸다가 Y를 봄(최종 Y)
ok   CD 먼저 → 부팅은 교체 안 함
ok   부팅 먼저 → CD가 기다렸다가 배포(교착 없음)
ok   부팅 먼저 → X 교체 뒤 Y 배포, 최종 Y
boot-test: 32 통과, 0 실패
```
