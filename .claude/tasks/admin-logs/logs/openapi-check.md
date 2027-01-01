# OpenAPI 계약 확인

바꾼 백엔드를 체험 설정을 켠 상태와 끈 상태로 각각 띄워 `curl localhost:8080/v3/api-docs.yaml`을 받았다. 두 결과가 같고(`cmp` 차이 없음), 이것을 `contracts/openapi/openapi.yaml`에 커밋했다. 프론트 타입 `types/api.ts`는 이 파일에서 `openapi-typescript`로 만들었다.
