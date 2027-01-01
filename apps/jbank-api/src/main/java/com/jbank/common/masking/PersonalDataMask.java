package com.jbank.common.masking;

import java.time.LocalDate;

/** 개인정보를 일부만 남기고 가린다. 값이 없으면 null을 그대로 둔다. */
public final class PersonalDataMask {

  private static final int VISIBLE_DIGITS = 4;
  private static final int VISIBLE_LOGIN_ID = 2;

  private PersonalDataMask() {}

  /** 첫 글자만 남긴다. 한 글자 이름은 남기면 전부 드러나므로 모두 가린다. */
  public static String name(String name) {
    if (name == null) {
      return null;
    }
    // 이모지나 확장 한자처럼 char 두 개로 된 글자를 반으로 자르지 않는다.
    return name.codePointCount(0, name.length()) < 2
        ? "**"
        : name.substring(0, name.offsetByCodePoints(0, 1)) + "**";
  }

  /** 앞 두 글자만 남긴다. 세 글자 이하면 모두 가린다. */
  public static String loginId(String loginId) {
    if (loginId == null) {
      return null;
    }
    return loginId.length() <= VISIBLE_LOGIN_ID + 1
        ? "***"
        : loginId.substring(0, VISIBLE_LOGIN_ID) + "***";
  }

  /** 전화번호와 계좌번호. 끝 네 자리만 남긴다. */
  public static String number(String number) {
    if (number == null) {
      return null;
    }
    return number.length() <= VISIBLE_DIGITS
        ? "***"
        : "***" + number.substring(number.length() - VISIBLE_DIGITS);
  }

  /** 연도만 남긴다. */
  public static String birthDate(LocalDate birthDate) {
    return birthDate == null ? null : String.valueOf(birthDate.getYear());
  }
}
