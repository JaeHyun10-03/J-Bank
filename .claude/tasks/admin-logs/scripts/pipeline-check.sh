#!/usr/bin/env bash
# 로그가 실제 수집 경로(컨테이너 → alloy → Loki → 어드민 API)를 지나 보이는지 확인한다(OPS-07).
# 로컬 Compose의 core·api·observability 프로필이 떠 있어야 한다. 오류를 내려고 표 이름을 잠깐 바꾸므로
# 운영이나 함께 쓰는 DB에서 돌리지 않는다.
#   COMPOSE_FILE, DB(기본 jbank), OPERATOR, PASSWORD로 환경을 맞춘다.
set -uo pipefail
cd "$(git rev-parse --show-toplevel)/infra/compose"
export COMPOSE_FILE="${COMPOSE_FILE:-docker-compose.yml}"
DB="${DB:-jbank}"
API=http://localhost:8080/api/v1/admin
JAR="$(mktemp)"
FAILED=0
psql() { docker exec compose-postgres-1 psql -q -U jbank -d "$DB" -c "$1"; }
put_table_back() { psql 'alter table if exists ctr_report_queue_away rename to ctr_report_queue' >/dev/null 2>&1; }
trap put_table_back EXIT

curl -sf -o /dev/null -c "$JAR" -H 'Content-Type: application/json' "$API/auth/login" \
  -d "{\"loginId\":\"${OPERATOR:-e2e-admin}\",\"password\":\"${PASSWORD:-e2e-admin-password-1234}\"}" || { echo "로그인 실패"; exit 1; }
TOKEN=$(awk '/OPERATOR-XSRF-TOKEN/ {print $7}' "$JAR")
search() { curl -s -b "$JAR" -H "X-CSRF-TOKEN: $TOKEN" -H 'Content-Type: application/json' "$API/server-logs/search" -d "$1"; }

# wait_for <이름> <검색 조건> <줄 수> : 그만큼 보일 때까지 기다리고 걸린 시간을 적는다.
wait_for() {
  local name="$1" body="$2" wanted="$3" started found=0
  started=$(date +%s%N)
  for _ in $(seq 1 60); do
    found=$(search "$body" | python3 -c 'import json,sys; print(len(json.load(sys.stdin)["data"]["content"]))' 2>/dev/null || echo 0)
    if [ "$found" -ge "$wanted" ]; then
      echo "통과 | $name | ${found}줄 | $(( ($(date +%s%N) - started) / 1000000 ))ms"
      return
    fi
    sleep 0.5
  done
  echo "실패 | $name | ${found}줄(기대 ${wanted}) | 30초 안에 보이지 않음"
  FAILED=1
}

echo "== 1. 500이 난 요청을 응답의 요청 번호로 찾기"
psql 'alter table ctr_report_queue rename to ctr_report_queue_away'
HEADERS=$(curl -s -D - -o /dev/null -b "$JAR" "$API/ctr-reports")
put_table_back
STATUS=$(head -1 <<<"$HEADERS" | awk '{print $2}')
ID=$(grep -i '^x-request-id:' <<<"$HEADERS" | awk '{print $2}' | tr -d '\r')
echo "응답 $STATUS, 요청 번호 $ID"
[ "$STATUS" = 500 ] || FAILED=1
wait_for "그 요청의 기록과 오류" "{\"requestId\":\"$ID\"}" 2
search "{\"requestId\":\"$ID\"}" | python3 -c '
import json, sys
for line in json.load(sys.stdin)["data"]["content"]:
    stack = line["stackTrace"] or ""
    print("  ", line["source"], line["level"], line["message"][:90], "|", line["errorType"], "| 스택", len(stack), "자")'

echo "== 2. DB 오류와 값 가리기"
MARK="pipeline$(date +%s)"
psql "create table ${MARK} (v text primary key); insert into ${MARK} values ('홍길동-${MARK}')" >/dev/null
psql "insert into ${MARK} values ('홍길동-${MARK}')" >/dev/null 2>&1
psql "drop table ${MARK}"
wait_for "DB 오류" "{\"source\":\"DATABASE\",\"minimumLevel\":\"ERROR\",\"keyword\":\"${MARK}_pkey\"}" 1
wait_for "DB 상세" "{\"source\":\"DATABASE\",\"keyword\":\"홍길동-${MARK}) already exists\"}" 1
if search '{"source":"DATABASE","size":100}' | grep -q '홍길동'; then
  echo "실패 | 원문이 보임"
  FAILED=1
else
  echo "통과 | DB 로그 100줄에 원문 0건"
fi

echo "== 3. 일회성 배치 컨테이너 5회"
START=$(date -u +%FT%TZ)
for i in 1 2 3 4 5; do
  began=$(date +%s%N)
  docker compose --profile core --profile api run --rm --no-deps api java -jar /app/app.jar \
    --spring.profiles.active=dev,batch --spring.batch.job.name=ledgerReconciliationJob >/dev/null 2>&1 \
    || { echo "배치 ${i}회 실패"; FAILED=1; }
  echo "  ${i}회 $(( ($(date +%s%N) - began) / 1000000 ))ms"
done
wait_for "배치의 마지막 줄" "{\"source\":\"BATCH\",\"from\":\"$START\",\"keyword\":\"completed with the following parameters\"}" 5

echo "== 4. 16KB가 넘는 줄"
docker logs --since 10m compose-api-1 2>&1 \
  | awk '{ if (length($0) > max) max = length($0) } END { print "  컨테이너가 남긴 가장 긴 줄", max, "자" }'
exit $FAILED
