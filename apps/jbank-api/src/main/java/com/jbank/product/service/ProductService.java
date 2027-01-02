package com.jbank.product.service;

import com.jbank.account.domain.Account;
import com.jbank.account.domain.AccountException;
import com.jbank.account.domain.AccountStatus;
import com.jbank.account.repository.AccountRepository;
import com.jbank.common.BankDay;
import com.jbank.global.exception.ErrorCode;
import com.jbank.global.paging.StablePageable;
import com.jbank.global.response.PageResponse;
import com.jbank.product.domain.Product;
import com.jbank.product.domain.ProductContract;
import com.jbank.product.domain.ProductException;
import com.jbank.product.domain.ProductStatus;
import com.jbank.product.dto.ContractSummaryResponse;
import com.jbank.product.dto.ProductSubscribeRequest;
import com.jbank.product.dto.ProductSubscribeResponse;
import com.jbank.product.dto.ProductSummaryResponse;
import com.jbank.product.repository.ProductContractRepository;
import com.jbank.product.repository.ProductRepository;
import com.jbank.transfer.service.IdempotencyRecovery;
import com.jbank.transfer.service.WithdrawalService;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.OffsetDateTime;
import java.time.temporal.ChronoUnit;
import java.util.Optional;
import java.util.function.Supplier;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ProductService {

  private final ProductRepository productRepository;
  private final ProductContractRepository productContractRepository;
  private final AccountRepository accountRepository;
  private final WithdrawalService withdrawalService;
  private final IdempotencyRecovery idempotencyRecovery;

  public ProductService(
      ProductRepository productRepository,
      ProductContractRepository productContractRepository,
      AccountRepository accountRepository,
      WithdrawalService withdrawalService,
      IdempotencyRecovery idempotencyRecovery) {
    this.productRepository = productRepository;
    this.productContractRepository = productContractRepository;
    this.accountRepository = accountRepository;
    this.withdrawalService = withdrawalService;
    this.idempotencyRecovery = idempotencyRecovery;
  }

  @Transactional(readOnly = true)
  public PageResponse<ProductSummaryResponse> list(Pageable pageable) {
    Page<Product> page =
        productRepository.findByStatus(
            ProductStatus.ON_SALE, StablePageable.of(pageable, "productCode"));
    return PageResponse.from(page.map(ProductService::toSummary));
  }

  /**
   * 가입한다. 같은 키와 같은 내용으로 다시 보내면 새로 가입하지 않고 처음 결과를 돌려준다.
   *
   * @param idempotencyKey 고객이 만든 UUID. 거절된 가입의 키는 남지 않아 다시 쓸 수 있다.
   */
  @Transactional
  public ProductSubscribeResponse subscribe(
      String productCode,
      ProductSubscribeRequest request,
      String idempotencyKey,
      Long requestingCustomerId) {
    // 저장하는 자릿수로 맞춘다. 맞추지 않으면 다시 보낸 금액이 저장된 금액과 달라 보인다.
    BigDecimal amount = request.subscriptionAmount().setScale(2, RoundingMode.HALF_UP);
    Supplier<Optional<ProductSubscribeResponse>> firstResult =
        () ->
            productContractRepository
                .findByIdempotencyKey(idempotencyKey)
                .map(
                    contract ->
                        replay(
                            contract,
                            productCode,
                            request.accountNumber(),
                            amount,
                            requestingCustomerId));
    Optional<ProductSubscribeResponse> replayed = firstResult.get();
    if (replayed.isPresent()) {
      return replayed.get();
    }

    // 이 트랜잭션에서 계좌를 처음 읽을 때부터 잠근다. 락 없이 먼저 읽으면 영속성 컨텍스트가 그 값을 붙들고 있어,
    // 뒤에 WithdrawalService가 잠그며 다시 읽어도 옛 상태·잔액으로 판정한다. 그러면 동시에 두 번 가입했을 때 돈은
    // 한 번만 빠지고, 그 사이 해지된 계좌에도 가입된다.
    Account account =
        accountRepository
            .findByAccountNumberForUpdate(request.accountNumber())
            .orElseThrow(() -> new AccountException(ErrorCode.COMMON_004_NOT_FOUND));
    if (!account.getCustomerId().equals(requestingCustomerId)) {
      throw new AccountException(ErrorCode.COMMON_003_FORBIDDEN);
    }
    // 잠금을 기다리는 동안 같은 키의 가입이 끝났을 수 있다. 잔액과 판매 상태보다 먼저 봐야, 한 번 가입할 돈만 있는 계좌에서
    // 나중에 온 요청이 잔액 부족으로 거절되지 않는다.
    replayed = firstResult.get();
    if (replayed.isPresent()) {
      return replayed.get();
    }

    Product product = findSubscribable(productCode, amount);
    if (account.getStatus() != AccountStatus.ACTIVE) {
      throw new AccountException(ErrorCode.ACC_009_ACCOUNT_STATUS_INVALID);
    }
    try {
      return subscribe(product, account, amount, idempotencyKey);
    } catch (DataIntegrityViolationException e) {
      // 다른 계좌로 같은 키를 동시에 보내면 서로 기다리지 않아 여기까지 온다.
      return idempotencyRecovery.recoverInNewTransaction(
          () -> firstResult.get().orElseThrow(() -> e));
    }
  }

  private Product findSubscribable(String productCode, BigDecimal amount) {
    Product product =
        productRepository
            .findByProductCode(productCode)
            .orElseThrow(() -> new ProductException(ErrorCode.COMMON_004_NOT_FOUND));
    if (product.getStatus() != ProductStatus.ON_SALE) {
      throw new ProductException(ErrorCode.PRD_002_PRODUCT_NOT_AVAILABLE);
    }
    if (amount.compareTo(product.getMinSubscriptionAmount()) < 0) {
      throw new ProductException(ErrorCode.PRD_001_MIN_AMOUNT_NOT_MET);
    }
    return product;
  }

  private ProductSubscribeResponse subscribe(
      Product product, Account account, BigDecimal amount, String idempotencyKey) {
    // DB가 저장하는 자릿수로 자른다. 그래야 다시 보낸 요청에 저장된 값을 읽어 줘도 처음 결과와 같다.
    OffsetDateTime subscribedAt = OffsetDateTime.now().truncatedTo(ChronoUnit.MICROS);
    ProductContract contract =
        productContractRepository.save(
            new ProductContract(
                account.getCustomerId(),
                product,
                account.getAccountId(),
                amount,
                subscribedAt,
                BankDay.plusMonths(subscribedAt, product.getContractPeriodMonths()),
                idempotencyKey));
    // 가입 계약·출금·원장 기록이 같은 트랜잭션에 참여하므로 하나라도 실패하면 모두 롤백한다.
    // 같은 키의 거래가 이미 있으면 돈이 빠지지 않은 것이므로 가입도 되돌린다.
    withdrawalService.withdrawForSubscription(
        account.getAccountId(),
        amount,
        "SUBSCRIBE-" + contract.getContractId(),
        account.getCustomerId());
    return toSubscribeResponse(contract);
  }

  /** 이미 가입한 키로 온 요청의 답. 내용이 다르면 거절하고, 남의 키이면 계약이 있다는 것 말고는 알려 주지 않는다. */
  private ProductSubscribeResponse replay(
      ProductContract contract,
      String productCode,
      String accountNumber,
      BigDecimal amount,
      Long requestingCustomerId) {
    if (!contract.getCustomerId().equals(requestingCustomerId)) {
      throw new ProductException(ErrorCode.COMMON_003_FORBIDDEN);
    }
    boolean sameAccount =
        accountRepository
            .findById(contract.getAccountId())
            .filter(account -> account.getAccountNumber().equals(accountNumber))
            .isPresent();
    if (!sameAccount
        || !contract.getProductCode().equals(productCode)
        || contract.getSubscriptionAmount().compareTo(amount) != 0) {
      throw new ProductException(
          ErrorCode.COMMON_005_CONFLICT, "이미 처리한 가입과 내용이 다릅니다. 내 가입상품을 확인한 뒤 다시 시도해주세요");
    }
    return toSubscribeResponse(contract);
  }

  private static ProductSubscribeResponse toSubscribeResponse(ProductContract contract) {
    return new ProductSubscribeResponse(
        String.valueOf(contract.getContractId()),
        contract.getProductCode(),
        contract.getSubscribedAt(),
        contract.getMaturityAt());
  }

  @Transactional(readOnly = true)
  public PageResponse<ContractSummaryResponse> listContracts(Long customerId, Pageable pageable) {
    Page<ProductContract> page =
        productContractRepository.findByCustomerId(
            customerId, StablePageable.of(pageable, "contractId"));
    return PageResponse.from(page.map(ProductService::toContractSummary));
  }

  private static ContractSummaryResponse toContractSummary(ProductContract contract) {
    return new ContractSummaryResponse(
        String.valueOf(contract.getContractId()),
        contract.getProductCode(),
        contract.getSubscriptionAmount(),
        contract.getSubscribedAt(),
        contract.getMaturityAt(),
        contract.getStatus());
  }

  private static ProductSummaryResponse toSummary(Product product) {
    return new ProductSummaryResponse(
        product.getProductCode(),
        product.getProductName(),
        product.getInterestRate(),
        product.getMinSubscriptionAmount(),
        product.getContractPeriodMonths());
  }
}
