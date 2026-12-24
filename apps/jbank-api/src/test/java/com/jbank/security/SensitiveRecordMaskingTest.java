package com.jbank.security;

import static org.assertj.core.api.Assertions.assertThat;

import com.jbank.auth.dto.LoginRequest;
import com.jbank.auth.dto.LoginResponse;
import com.jbank.auth.dto.RefreshResponse;
import com.jbank.auth.service.AuthResult;
import com.jbank.customer.dto.CustomerRegisterRequest;
import com.jbank.customer.dto.EddRegisterRequest;
import com.jbank.customer.dto.PhoneVerificationConfirmRequest;
import com.jbank.transfer.dto.OtpVerificationRequest;
import com.jbank.transfer.dto.RecipientResponse;
import com.jbank.transfer.dto.TransactionSummaryResponse;
import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import java.lang.reflect.Array;
import java.lang.reflect.Constructor;
import java.lang.reflect.RecordComponent;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.springframework.web.bind.annotation.CookieValue;

/**
 * Spring MVC는 웹 로그를 DEBUG·TRACE로 켜면 요청·응답 본문과 컨트롤러 인자를 toString으로 남긴다. 민감한 필드를 가진 record가 toString을
 * 가리지 않으면 여기서 실패한다. 새 민감 필드가 생기면 아래 이름 목록에 더한다.
 */
class SensitiveRecordMaskingTest {

  private static final Set<String> SENSITIVE_PARTS =
      Set.of(
          "password",
          "token",
          "secret",
          "otp",
          "residentregno",
          "phone",
          "address",
          "birthdate",
          "occupation",
          "transactionpurpose",
          "fundsource",
          "supportingdocument");

  // productName처럼 민감하지 않은 이름이 걸리지 않게 정확히 같을 때만 본다.
  private static final Set<String> SENSITIVE_NAMES =
      Set.of("name", "customername", "recipientname", "counterpartyname");

  private static final String TEXT_MARK = "SENSITIVE-MARK";
  private static final LocalDate DATE_MARK = LocalDate.of(1912, 3, 4);

  private final List<Class<?>> mainClasses =
      new ClassFileImporter()
              .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
              .importPackages("com.jbank")
              .stream()
              .<Class<?>>map(JavaClass::reflect)
              .toList();

  @Test
  void 민감한_필드를_가진_record는_toString에서_값을_가린다() {
    List<String> leaks =
        mainClasses.stream().filter(Class::isRecord).flatMap(type -> leaks(type).stream()).toList();

    assertThat(leaks).as("toString에 값이 드러나는 필드").isEmpty();
  }

  @Test
  void 알려진_대상이_검사_목록에_들어온다() {
    List<Class<?>> checked =
        mainClasses.stream()
            .filter(Class::isRecord)
            .filter(type -> Arrays.stream(type.getRecordComponents()).anyMatch(this::isSensitive))
            .toList();

    assertThat(checked)
        .contains(
            LoginRequest.class,
            LoginResponse.class,
            RefreshResponse.class,
            AuthResult.class,
            CustomerRegisterRequest.class,
            EddRegisterRequest.class,
            OtpVerificationRequest.class,
            PhoneVerificationConfirmRequest.class,
            RecipientResponse.class,
            TransactionSummaryResponse.class)
        // 중첩 private record도 찾는지 확인한다.
        .anyMatch(type -> type.getName().equals("com.jbank.auth.service.AuthService$Tokens"));
  }

  @Test
  void 가리지_않은_record는_필드_이름으로_잡아낸다() {
    assertThat(leaks(Unmasked.class))
        .containsExactlyInAnyOrder("Unmasked.name", "Unmasked.password", "Unmasked.birthDate");
    assertThat(leaks(Masked.class)).isEmpty();
  }

  @Test
  void 쿠키_값을_문자열로_받는_컨트롤러가_없다() {
    assertThat(mainClasses.stream().flatMap(type -> stringCookies(type).stream()).toList())
        .as("인자 로그에 쿠키 원문이 찍히는 메서드")
        .isEmpty();
    // 검사 자체가 문자열 쿠키를 잡아내는지 확인한다.
    assertThat(stringCookies(StringCookieController.class))
        .containsExactly("StringCookieController.refresh");
  }

  /** 민감한 필드에만 표식을 넣어 record를 만들고, toString에 표식이 드러난 필드를 돌려준다. */
  private List<String> leaks(Class<?> type) {
    List<String> leaks = new ArrayList<>();
    for (RecordComponent target : type.getRecordComponents()) {
      if (isSensitive(target)) {
        String mark = target.getType() == String.class ? TEXT_MARK : DATE_MARK.toString();
        if (instantiate(type, target).toString().contains(mark)) {
          leaks.add(type.getSimpleName() + "." + target.getName());
        }
      }
    }
    return leaks;
  }

  // 만료 시각(OffsetDateTime)처럼 이름만 비슷한 필드는 타입으로 걸러낸다.
  private boolean isSensitive(RecordComponent component) {
    if (component.getType() != String.class && component.getType() != LocalDate.class) {
      return false;
    }
    String name = component.getName().toLowerCase(Locale.ROOT);
    return SENSITIVE_NAMES.contains(name) || SENSITIVE_PARTS.stream().anyMatch(name::contains);
  }

  private static Object instantiate(Class<?> type, RecordComponent target) {
    RecordComponent[] components = type.getRecordComponents();
    Object[] args = new Object[components.length];
    for (int i = 0; i < components.length; i++) {
      Class<?> argType = components[i].getType();
      if (components[i].getName().equals(target.getName())) {
        args[i] = argType == String.class ? TEXT_MARK : DATE_MARK;
      } else if (argType.isPrimitive()) {
        args[i] = Array.get(Array.newInstance(argType, 1), 0); // 기본형의 기본값
      }
    }
    try {
      Constructor<?> constructor =
          type.getDeclaredConstructor(
              Arrays.stream(components).map(RecordComponent::getType).toArray(Class<?>[]::new));
      constructor.setAccessible(true);
      return constructor.newInstance(args);
    } catch (ReflectiveOperationException e) {
      throw new AssertionError(type.getName() + "을 만들 수 없어 가림을 확인하지 못했다", e);
    }
  }

  private static List<String> stringCookies(Class<?> type) {
    return Arrays.stream(type.getDeclaredMethods())
        .filter(
            method ->
                Arrays.stream(method.getParameters())
                    .anyMatch(
                        parameter ->
                            parameter.isAnnotationPresent(CookieValue.class)
                                && parameter.getType() == String.class))
        .map(method -> type.getSimpleName() + "." + method.getName())
        .toList();
  }

  private record Unmasked(
      String name,
      String password,
      LocalDate birthDate,
      String productName,
      OffsetDateTime tokenExpiresAt) {}

  private record Masked(String password, int count) {
    @Override
    public String toString() {
      return "Masked[password=***, count=" + count + "]";
    }
  }

  private static class StringCookieController {
    void refresh(@CookieValue("refresh_token") String refreshToken) {}
  }
}
