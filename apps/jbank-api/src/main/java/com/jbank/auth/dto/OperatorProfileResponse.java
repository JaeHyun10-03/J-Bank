package com.jbank.auth.dto;

import com.jbank.auth.domain.Operator;
import com.jbank.auth.domain.OperatorRole;
import com.jbank.common.masking.PersonalDataMask;

/** 로그인한 운영자 자신의 정보. 화면은 이 역할로 메뉴와 버튼을 고르지만, 실제 권한은 서버가 요청마다 판정한다. */
public record OperatorProfileResponse(
    String operatorId, String loginId, OperatorRole role, boolean passwordChangeRequired) {

  public static OperatorProfileResponse from(Operator operator) {
    return new OperatorProfileResponse(
        String.valueOf(operator.getOperatorId()),
        operator.getRole() == OperatorRole.DEMO
            ? PersonalDataMask.loginId(operator.getLoginId())
            : operator.getLoginId(),
        operator.getRole(),
        operator.isPasswordChangeRequired());
  }
}
