package com.jbank.batch.interest;

import com.jbank.account.domain.Account;
import com.jbank.account.domain.AccountException;
import com.jbank.account.domain.AccountStatus;
import com.jbank.account.repository.AccountRepository;
import com.jbank.common.event.AuditEvent;
import com.jbank.global.exception.ErrorCode;
import com.jbank.product.domain.ContractPayout;
import com.jbank.product.domain.ContractStatus;
import com.jbank.product.domain.DepositInterest;
import com.jbank.product.domain.PayoutType;
import com.jbank.product.domain.ProductContract;
import com.jbank.product.repository.ProductContractRepository;
import com.jbank.product.service.ContractPayer;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.batch.item.Chunk;
import org.springframework.batch.item.ItemWriter;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Component;

/**
 * 계약 하나당 원금·세후 이자 입금과 지급 기록, 계약 만기 전환을 한 청크 트랜잭션 안에서 처리한다. 하나라도 실패하면 모두 되돌아간다. 계약을 끝내는 문장이 가입 중인
 * 계약에서만 성공하고 지급 기록이 계약마다 하나뿐이라, 같은 계약의 원금·이자가 두 번 지급되지 않는다.
 */
@Component
public class MaturedContractInterestItemWriter implements ItemWriter<MaturedContractInterest> {

  private static final Logger log =
      LoggerFactory.getLogger(MaturedContractInterestItemWriter.class);

  private final AccountRepository accountRepository;
  private final ProductContractRepository productContractRepository;
  private final ContractPayer contractPayer;
  private final ApplicationEventPublisher eventPublisher;

  public MaturedContractInterestItemWriter(
      AccountRepository accountRepository,
      ProductContractRepository productContractRepository,
      ContractPayer contractPayer,
      ApplicationEventPublisher eventPublisher) {
    this.accountRepository = accountRepository;
    this.productContractRepository = productContractRepository;
    this.contractPayer = contractPayer;
    this.eventPublisher = eventPublisher;
  }

  @Override
  public void write(Chunk<? extends MaturedContractInterest> chunk) {
    // 가입 출금은 계약이 생길 때 정해져 바뀌지 않으므로, 잠그기 전에 묶음 전체를 한 번에 확인해도 된다.
    List<Long> contractIds =
        chunk.getItems().stream().map(item -> item.contract().getContractId()).toList();
    Set<Long> paidContractIds = productContractRepository.findPaidIn(contractIds);
    for (MaturedContractInterest item : chunk) {
      ProductContract contract = item.contract();
      if (!paidContractIds.contains(contract.getContractId())) {
        // 고객의 돈이 빠지지 않은 가입이다. 지급하면 은행이 없던 돈을 주게 된다.
        log.warn(
            "만기 지급 보류: 가입금이 계좌에서 빠지지 않아 운영자 확인이 필요합니다. contractId={}, accountId={}",
            contract.getContractId(),
            contract.getAccountId());
        continue;
      }
      payMaturity(contract, item.interest());
    }
  }

  private void payMaturity(ProductContract contract, DepositInterest interest) {
    Account account =
        accountRepository
            .findByIdForUpdate(contract.getAccountId())
            .orElseThrow(() -> new AccountException(ErrorCode.COMMON_004_NOT_FOUND));

    // 상태는 반드시 잠근 뒤에 본다. 가입 상품이 있으면 해지가 거절되지만, 그 규칙이 생기기 전에 해지된 계좌가
    // 있을 수 있다. 해지 계좌에 입금하면 고객이 찾을 수 없는 돈이 되므로 계약을 그대로 두고 매 실행마다 알린다.
    // 계약은 잠그지 않는다. 잠근 채 다음 계좌를 기다리면 그 계좌로 받는 미지급금 지급과 서로 기다린다.
    if (account.getStatus() == AccountStatus.CLOSED) {
      log.warn(
          "만기 지급 보류: 가입 계좌가 해지되어 운영자 확인이 필요합니다. contractId={}, accountId={}",
          contract.getContractId(),
          account.getAccountId());
      return;
    }

    // 배치가 계약을 읽은 뒤 잠그기 전에 고객이 중도해지했을 수 있다. 그 계약만 건너뛴다.
    if (productContractRepository.finishIfActive(contract.getContractId(), ContractStatus.MATURED)
        == 0) {
      log.info("만기 지급 건너뜀: 이미 끝난 계약입니다. contractId={}", contract.getContractId());
      return;
    }

    ContractPayout payout =
        contractPayer.pay(
            contract, PayoutType.MATURITY, account, interest, OffsetDateTime.now(), null);
    audit(
        "MATURITY_PRINCIPAL_PAID",
        payout.getPrincipalTransactionId(),
        account,
        payout.getPrincipal());
    payout
        .getInterestTransactionId()
        .ifPresent(id -> audit("INTEREST_PAID", id, account, interest.net()));
  }

  private void audit(String eventType, Long transactionId, Account account, BigDecimal amount) {
    eventPublisher.publishEvent(
        AuditEvent.bySystem(
            eventType,
            "TRANSACTION",
            transactionId,
            Map.of(
                "accountId", String.valueOf(account.getAccountId()),
                "amount", amount.toPlainString())));
  }
}
