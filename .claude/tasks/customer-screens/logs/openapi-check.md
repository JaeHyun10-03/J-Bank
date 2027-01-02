# OpenAPI와 프론트 타입 비교

CI의 드리프트 검사와 같은 명령을 로컬 API(:8080)에 실행했다.

| 비교 | 결과 |
| --- | --- |
| `curl localhost:8080/v3/api-docs.yaml`과 `contracts/openapi/openapi.yaml`(`diff -u`) | 차이 없음(2076줄), 종료 코드 0 |
| `openapi-typescript contracts/openapi/openapi.yaml`의 출력과 `apps/frontend/types/api.ts` | 차이 없음 |
