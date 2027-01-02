package com.jbank.customer.service;

import com.jbank.customer.dto.CustomerRegisterRequest;
import com.jbank.customer.dto.CustomerRegisterResponse;
import java.util.concurrent.atomic.AtomicInteger;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * API로 들어온 가입. 휴대폰 인증을 먼저 선점한 뒤 고객을 만든다. 선점은 Redis라 DB 트랜잭션과 함께 되돌려지지 않으므로, DB가 되돌려진 것이 확인될 때만 인증을
 * 돌려놓는다. 커밋 여부를 모르면 돌려놓지 않는다 — 이미 만들어진 고객의 인증을 한 번 더 쓰게 할 수 있다.
 */
@Service
public class SignupService {

  private final PhoneVerificationService phoneVerificationService;
  private final CustomerService customerService;
  private final TransactionTemplate transactionTemplate;

  public SignupService(
      PhoneVerificationService phoneVerificationService,
      CustomerService customerService,
      PlatformTransactionManager transactionManager) {
    this.phoneVerificationService = phoneVerificationService;
    this.customerService = customerService;
    this.transactionTemplate = new TransactionTemplate(transactionManager);
  }

  public CustomerRegisterResponse register(CustomerRegisterRequest request) {
    PhoneVerificationService.Claim claim =
        phoneVerificationService.claim(request.phoneVerificationId(), request.phone());

    // 트랜잭션을 시작하지 못했으면 저장된 것도 없으므로 되돌려진 것과 같다.
    AtomicInteger outcome = new AtomicInteger(TransactionSynchronization.STATUS_ROLLED_BACK);
    try {
      return transactionTemplate.execute(
          status -> {
            outcome.set(TransactionSynchronization.STATUS_UNKNOWN);
            TransactionSynchronizationManager.registerSynchronization(
                new TransactionSynchronization() {
                  @Override
                  public void afterCompletion(int completionStatus) {
                    outcome.set(completionStatus);
                  }
                });
            return customerService.register(request);
          });
    } catch (RuntimeException e) {
      if (outcome.get() == TransactionSynchronization.STATUS_ROLLED_BACK) {
        phoneVerificationService.restore(claim);
      }
      throw e;
    }
  }
}
