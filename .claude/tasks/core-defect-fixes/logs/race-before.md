# 수정 전 코드에서 재현한 가입 경합

커밋 11(가입 시 계좌 잠금) 직전 코드에 `SubscribeCloseRaceScenarioTest`를 실행한 실패 메시지다. 4건 모두 실패했다.

```text
## 같은_계좌로_동시에_두_번_가입해도_교착_없이_둘_다_정확히_출금된다()
org.opentest4j.AssertionFailedError: [잔액과 원장 합 (0번째: [OK, OK])] 
expected: 0.00
 but was: 100000.00
['at app//com.jbank.concurrency.SubscribeCloseRaceScenarioTest.assertConsistent(SubscribeCloseRaceScenarioTest.java:243)', 'at app//com.jbank.concurrency.SubscribeCloseRaceScenarioTest.같은_계좌로_동시에_두_번_가입해도_교착_없이_둘_다_정확히_출금된다(SubscribeCloseRaceScenarioTest.java:144)']
## 출금_해지와_가입을_동시에_20번_실행해도_해지된_계좌에_계약이_남지_않는다()
org.opentest4j.AssertionFailedError: [해지된 계좌에 가입 중인 계약이 남음 (0번째: [OK, OK,OK])] 
Expecting value to be false but was true
['at app//com.jbank.concurrency.SubscribeCloseRaceScenarioTest.assertConsistent(SubscribeCloseRaceScenarioTest.java:234)', 'at app//com.jbank.concurrency.SubscribeCloseRaceScenarioTest.출금_해지와_가입을_동시에_20번_실행해도_해지된_계좌에_계약이_남지_않는다(SubscribeCloseRaceScenarioTest.java:127)']
## 한_건만_가입할_잔액이면_동시에_두_번_가입해도_한_건만_성공한다()
java.lang.AssertionError: 
Expecting actual:
  ["OK", "OK"]
to contain exactly in any order:
  ["OK", "TXN_001_INSUFFICIENT_BALANCE"]
elements not found:
  ["TXN_001_INSUFFICIENT_BALANCE"]
and elements not expected:
  ["OK"]

['at com.jbank.concurrency.SubscribeCloseRaceScenarioTest.한_건만_가입할_잔액이면_동시에_두_번_가입해도_한_건만_성공한다(SubscribeCloseRaceScenarioTest.java:161)']
## 가입이_계좌를_읽은_뒤에_온_출금과_해지는_가입이_끝날_때까지_기다린다()
org.opentest4j.AssertionFailedError: [잔액과 원장 합 (가입=OK, 출금·해지=OK,OK)] 
expected: -100000.00
 but was: 0.00
['at app//com.jbank.concurrency.SubscribeCloseRaceScenarioTest.assertConsistent(SubscribeCloseRaceScenarioTest.java:243)', 'at app//com.jbank.concurrency.SubscribeCloseRaceScenarioTest.가입이_계좌를_읽은_뒤에_온_출금과_해지는_가입이_끝날_때까지_기다린다(SubscribeCloseRaceScenarioTest.java:109)']
```
