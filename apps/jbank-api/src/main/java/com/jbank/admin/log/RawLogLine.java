package com.jbank.admin.log;

/**
 * 저장소에 있는 그대로의 한 줄. 가리기 전이라 이 패키지 밖으로 내보내지 않는다.
 *
 * @param at 에포크 나노초
 */
record RawLogLine(long at, String service, String container, String line) {}
