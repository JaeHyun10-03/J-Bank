package com.jbank.product.service;

import com.jbank.account.domain.Account;
import com.jbank.account.repository.AccountRepository;
import com.jbank.common.BankDay;
import com.jbank.global.paging.StablePageable;
import com.jbank.global.response.PageResponse;
import com.jbank.product.domain.ContractPayout;
import com.jbank.product.domain.ContractStatus;
import com.jbank.product.domain.ContractTerms;
import com.jbank.product.domain.DepositInterest;
import com.jbank.product.domain.PayoutIssue;
import com.jbank.product.domain.Product;
import com.jbank.product.domain.ProductContract;
import com.jbank.product.dto.ContractPayoutResponse;
import com.jbank.product.dto.ContractSummaryResponse;
import com.jbank.product.repository.ContractPayoutRepository;
import com.jbank.product.repository.ProductContractRepository;
import com.jbank.product.repository.ProductRepository;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 고객이 보는 계약. 받은 금액은 지급 기록에서만 읽고, 기록이 없는 예전 계약의 금액을 계산해 채우지 않는다. */
@Service
public class ContractQueryService {

  private final ProductContractRepository contractRepository;
  private final ContractPayoutRepository payoutRepository;
  private final ProductRepository productRepository;
  private final AccountRepository accountRepository;
  private final ContractTermsReader termsReader;
  private final Clock clock;

  public ContractQueryService(
      ProductContractRepository contractRepository,
      ContractPayoutRepository payoutRepository,
      ProductRepository productRepository,
      AccountRepository accountRepository,
      ContractTermsReader termsReader,
      Clock clock) {
    this.contractRepository = contractRepository;
    this.payoutRepository = payoutRepository;
    this.productRepository = productRepository;
    this.accountRepository = accountRepository;
    this.termsReader = termsReader;
    this.clock = clock;
  }

  @Transactional(readOnly = true)
  public PageResponse<ContractSummaryResponse> list(Long customerId, Pageable pageable) {
    Page<ProductContract> page =
        contractRepository.findByCustomerId(customerId, StablePageable.of(pageable, "contractId"));
    List<ContractSummaryResponse> content = summarize(customerId, page.getContent());
    return new PageResponse<>(
        content, page.getNumber(), page.getSize(), page.getTotalElements(), page.getTotalPages());
  }

  /** 받지 못한 돈이 있는 계약 모두. 목록의 뒤쪽에 있는 계약도 첫 화면에서 알리려고 따로 준다. 지급 보류 계약은 뺀다. */
  @Transactional(readOnly = true)
  public List<ContractSummaryResponse> listUnpaid(Long customerId) {
    List<ProductContract> contracts =
        contractRepository.findAllById(findUnpaidIds(customerId)).stream()
            .sorted(Comparator.comparing(ProductContract::getContractId))
            .toList();
    return summarize(customerId, contracts).stream()
        .filter(contract -> contract.payoutIssue() == PayoutIssue.UNPAID)
        .toList();
  }

  /** 고객이 아직 받지 못한 계약의 번호. 지급 보류 계약도 들어 있다. */
  public Set<Long> findUnpaidIds(Long customerId) {
    LocalDate tomorrow = BankDay.of(clock.instant()).plusDays(1);
    return contractRepository.findUnpaidIds(customerId, BankDay.startOf(tomorrow));
  }

  private List<ContractSummaryResponse> summarize(
      Long customerId, List<ProductContract> contracts) {
    if (contracts.isEmpty()) {
      return List.of();
    }
    // 계약마다 조회하지 않고 종류마다 한 번에 읽는다.
    List<Long> contractIds = contracts.stream().map(ProductContract::getContractId).toList();
    Map<Long, ContractPayout> payouts =
        byKey(payoutRepository.findByContractIdIn(contractIds), ContractPayout::getContractId);
    Map<String, Product> products =
        byKey(
            productRepository.findAllById(
                contracts.stream()
                    .map(ProductContract::getProductCode)
                    .collect(Collectors.toSet())),
            Product::getProductCode);
    Map<Long, Account> accounts =
        byKey(
            accountRepository.findAllById(
                Stream.concat(
                        contracts.stream().map(ProductContract::getAccountId),
                        payouts.values().stream().map(ContractPayout::getAccountId))
                    .collect(Collectors.toSet())),
            Account::getAccountId);
    Set<Long> subscriptionPaidIds = contractRepository.findPaidIn(contractIds);
    Set<Long> unpaidIds = findUnpaidIds(customerId);

    return contracts.stream()
        .map(
            contract -> {
              Long contractId = contract.getContractId();
              Account account = accounts.get(contract.getAccountId());
              ContractPayout payout = payouts.get(contractId);
              PayoutIssue issue =
                  issueOf(
                      contract,
                      subscriptionPaidIds.contains(contractId),
                      unpaidIds.contains(contractId));
              return new ContractSummaryResponse(
                  String.valueOf(contractId),
                  contract.getProductCode(),
                  products.get(contract.getProductCode()).getProductName(),
                  contract.getSubscriptionAmount(),
                  contract.getSubscribedAt(),
                  contract.getMaturityAt(),
                  contract.getStatus(),
                  interestRateOf(contract),
                  account.getAccountNumber(),
                  account.getStatus(),
                  receivableAmount(contract, issue),
                  issue,
                  payout == null
                      ? null
                      : ContractPayoutResponse.of(
                          payout, accounts.get(payout.getAccountId()).getAccountNumber()));
            })
        .toList();
  }

  private static PayoutIssue issueOf(
      ProductContract contract, boolean subscriptionPaid, boolean unpaid) {
    if (!subscriptionPaid && (unpaid || contract.getStatus() == ContractStatus.ACTIVE)) {
      return PayoutIssue.ON_HOLD;
    }
    return unpaid ? PayoutIssue.UNPAID : null;
  }

  /** 끝난 예전 계약의 금리는 알 수 없다. 지금의 상품 금리로 채우면 틀린 금리를 보이게 된다. */
  private BigDecimal interestRateOf(ProductContract contract) {
    if (contract.getStatus() == ContractStatus.ACTIVE) {
      return termsReader.termsOf(contract).interestRate();
    }
    return contract.getTerms().map(ContractTerms::interestRate).orElse(null);
  }

  private BigDecimal receivableAmount(ProductContract contract, PayoutIssue issue) {
    if (issue == PayoutIssue.ON_HOLD) {
      return null;
    }
    if (contract.getStatus() == ContractStatus.ACTIVE) {
      return contract
          .getSubscriptionAmount()
          .add(DepositInterest.atMaturity(contract, termsReader.termsOf(contract)).net());
    }
    // 이자는 예전에 받았고 원금만 남았다.
    return issue == PayoutIssue.UNPAID ? contract.getSubscriptionAmount() : null;
  }

  private static <K, V> Map<K, V> byKey(List<V> values, Function<V, K> key) {
    return values.stream().collect(Collectors.toMap(key, Function.identity()));
  }
}
