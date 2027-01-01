# 수집 경로 확인 (OPS-03·07)

`scripts/pipeline-check.sh`. 저장소의 Compose(`core`·`api`·`observability`)에 지금 코드의 jar로 만든 `jbank-api:local` 이미지를 띄웠다. 이미지는 저장소 Dockerfile의 실행 단계와 같고, 빌드 단계만 로컬에서 만든 jar로 대신했다. DB와 시연 설정만 덮어쓴 파일을 더했다.

```
== 1. 500이 난 요청을 응답의 요청 번호로 찾기
응답 500, 요청 번호 25563119-9a47-419f-a416-861607173c76
통과 | 그 요청의 기록과 오류 | 2줄 | 1310ms
   REQUEST INFO GET /api/v1/admin/ctr-reports 500 93ms | None | 스택 0 자
   SERVER ERROR 예상하지 못한 오류: org.springframework.dao.InvalidDataAccessResourceUsageException | org.postgresql.util.PSQLException | 스택 11188 자
== 2. DB 오류와 값 가리기
통과 | DB 오류 | 1줄 | 626ms
통과 | DB 상세 | 1줄 | 46ms
통과 | DB 로그 100줄에 원문 0건
== 3. 일회성 배치 컨테이너 5회
  1회 11836ms
  2회 11897ms
  3회 11895ms
  4회 12234ms
  5회 11892ms
통과 | 배치의 마지막 줄 | 5줄 | 595ms
== 4. 16KB가 넘는 줄
  컨테이너가 남긴 가장 긴 줄 11904 자
```

- 500 응답의 요청 번호로 요청 기록과 오류 로그를 찾았다. DB 오류와 상세, 배치의 마지막 줄까지 모두 30초 안에 보였다.
- 배치 컨테이너는 12초쯤 돌고 지워졌고 5회 모두 마지막 줄까지 들어왔다. 원장 대사가 남기는 "대사 완료" 줄도 컨테이너마다 한 건씩 있었다(e2e에서 돌린 것까지 11개 모두).
- 16KB가 넘는 줄: 이 확인에서 나온 가장 긴 줄은 11,904자라, 45,213바이트짜리 JSON 한 줄을 남기는 컨테이너를 따로 띄워 봤다. Docker는 16KB마다 나누어 저장하지만 alloy가 다시 이어 한 줄로 넣었다. 모양이 깨지지 않아 한계로 적지 않는다.
- Loki 주소 설정을 비운 경우의 기동과 503은 `LokiClientTest`가 본다. 이 설정을 넣지 않은 나머지 통합 시험은 모두 정상으로 뜬다.
