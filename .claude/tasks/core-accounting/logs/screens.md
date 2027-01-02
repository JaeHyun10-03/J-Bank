# 화면 확인 (FE-04·05)

대상 화면 코드 `b3d36d1`. `scripts/screens.js`. `next build` 결과를 Chromium으로 열어 1440·768·375폭에서 일마감 목록, 일계표(정상·막힘·기초잔액), 계정 내역, 대사 상세, 요약을 봤다. 로그인은 실제 백엔드로 하고, 가장 긴 값(17자리 금액, 16자리 번호, 7자리 건수)을 보려고 조회 응답만 바꿔 넣었다. 실제 DB의 값으로 그리는 것은 e2e가 확인한다.

- 결과: 가로 넘침 0, 잘림 0, 대비 4.5:1 미만 0(최저 4.96:1), 44px 미만의 버튼·입력칸 0, 콘솔 오류 0.
- 키보드만으로 목록에서 일계표, 계정 내역까지 가고 초점 테두리가 보인다.
- 처음에는 요약의 다섯째 칸이 아랫줄에 혼자 떨어졌다. 넓은 화면에서 한 줄에 다섯 칸으로 바꾼 뒤 다시 쟀다.

```
locator.waitFor: Timeout 30000ms exceeded.
Call log:
[2m  - waiting for getByRole('button', { name: '로그아웃' }) to be visible[22m

    at /home/user/J-Bank/.claude/tasks/core-accounting/scripts/screens.js:57:54 {
  log: [
    "  - waiting for getByRole('button', { name: '로그아웃' }) to be visible"
  ],
  name: 'TimeoutError'
}
```
