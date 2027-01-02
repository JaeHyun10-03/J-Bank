package com.jbank.auth.config;

/**
 * 조회 요청을 보낸 운영자. 컨트롤러 인자로 받는다.
 *
 * @param demo 체험 계정이면 true. 개인정보를 가린 값만 줘야 한다.
 */
public record OperatorViewer(Long operatorId, boolean demo) {}
