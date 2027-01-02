package com.jbank.customer.service;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.then;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;

import com.jbank.customer.domain.CustomerException;
import com.jbank.customer.domain.IdentityVerificationMethod;
import com.jbank.customer.dto.CustomerRegisterRequest;
import com.jbank.global.exception.ErrorCode;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.CannotCreateTransactionException;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.TransactionSystemException;
import org.springframework.transaction.support.AbstractPlatformTransactionManager;
import org.springframework.transaction.support.DefaultTransactionStatus;

/** 가입이 실패했을 때 선점한 인증을 언제 돌려놓는지 확인한다. */
class SignupServiceTest {

  private final PhoneVerificationService phoneVerificationService =
      mock(PhoneVerificationService.class);
  private final CustomerService customerService = mock(CustomerService.class);
  private final CustomerRegisterRequest request =
      new CustomerRegisterRequest(
          "정민성",
          "signup01",
          "password123!",
          "900101-1234567",
          LocalDate.of(1990, 1, 1),
          "010-1234-5678",
          null,
          null,
          IdentityVerificationMethod.FACE_TO_FACE,
          null,
          null,
          UUID.randomUUID());
  private final PhoneVerificationService.Claim claim =
      new PhoneVerificationService.Claim("id", "hash", Instant.now().plusSeconds(60));

  @BeforeEach
  void claimSucceeds() {
    given(phoneVerificationService.claim(any(), any())).willReturn(claim);
  }

  @Test
  void 가입이_거절돼_되돌려지면_인증을_돌려놓는다() {
    given(customerService.register(request))
        .willThrow(new CustomerException(ErrorCode.ACC_001_DUPLICATE_RESIDENT_REG_NO));

    assertThatThrownBy(() -> service(new StubTransactionManager(null, null)).register(request))
        .isInstanceOf(CustomerException.class);

    then(phoneVerificationService).should().restore(claim);
  }

  @Test
  void 커밋_여부를_모르면_인증을_돌려놓지_않는다() {
    RuntimeException lost = new TransactionSystemException("커밋 응답을 받지 못함");

    assertThatThrownBy(() -> service(new StubTransactionManager(null, lost)).register(request))
        .isSameAs(lost);

    then(phoneVerificationService).should(never()).restore(any());
  }

  @Test
  void 트랜잭션을_시작하지_못하면_저장된_것이_없으므로_인증을_돌려놓는다() {
    RuntimeException noConnection = new CannotCreateTransactionException("연결 없음");

    assertThatThrownBy(
            () -> service(new StubTransactionManager(noConnection, null)).register(request))
        .isSameAs(noConnection);

    then(customerService).shouldHaveNoInteractions();
    then(phoneVerificationService).should().restore(claim);
  }

  private SignupService service(AbstractPlatformTransactionManager transactionManager) {
    return new SignupService(phoneVerificationService, customerService, transactionManager);
  }

  /** 시작과 커밋에서 정해진 예외를 던진다. */
  private static class StubTransactionManager extends AbstractPlatformTransactionManager {

    private final transient RuntimeException onBegin;
    private final transient RuntimeException onCommit;

    StubTransactionManager(RuntimeException onBegin, RuntimeException onCommit) {
      this.onBegin = onBegin;
      this.onCommit = onCommit;
    }

    @Override
    protected Object doGetTransaction() {
      return new Object();
    }

    @Override
    protected void doBegin(Object transaction, TransactionDefinition definition) {
      if (onBegin != null) {
        throw onBegin;
      }
    }

    @Override
    protected void doCommit(DefaultTransactionStatus status) {
      if (onCommit != null) {
        throw onCommit;
      }
    }

    @Override
    protected void doRollback(DefaultTransactionStatus status) {}
  }
}
