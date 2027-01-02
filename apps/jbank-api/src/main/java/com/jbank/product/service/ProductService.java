package com.jbank.product.service;

import com.jbank.account.domain.Account;
import com.jbank.account.domain.AccountException;
import com.jbank.account.domain.AccountStatus;
import com.jbank.account.repository.AccountRepository;
import com.jbank.global.exception.ErrorCode;
import com.jbank.global.paging.StablePageable;
import com.jbank.global.response.PageResponse;
import com.jbank.product.domain.ContractStatus;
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
import com.jbank.transfer.service.WithdrawalService;
import java.time.OffsetDateTime;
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

  public ProductService(
      ProductRepository productRepository,
      ProductContractRepository productContractRepository,
      AccountRepository accountRepository,
      WithdrawalService withdrawalService) {
    this.productRepository = productRepository;
    this.productContractRepository = productContractRepository;
    this.accountRepository = accountRepository;
    this.withdrawalService = withdrawalService;
  }

  @Transactional(readOnly = true)
  public PageResponse<ProductSummaryResponse> list(Pageable pageable) {
    Page<Product> page =
        productRepository.findByStatus(
            ProductStatus.ON_SALE, StablePageable.of(pageable, "productCode"));
    return PageResponse.from(page.map(ProductService::toSummary));
  }

  @Transactional
  public ProductSubscribeResponse subscribe(
      String productCode, ProductSubscribeRequest request, Long requestingCustomerId) {
    Product product =
        productRepository
            .findByProductCode(productCode)
            .orElseThrow(() -> new ProductException(ErrorCode.COMMON_004_NOT_FOUND));
    if (product.getStatus() != ProductStatus.ON_SALE) {
      throw new ProductException(ErrorCode.PRD_002_PRODUCT_NOT_AVAILABLE);
    }
    if (request.subscriptionAmount().compareTo(product.getMinSubscriptionAmount()) < 0) {
      throw new ProductException(ErrorCode.PRD_001_MIN_AMOUNT_NOT_MET);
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
    if (account.getStatus() != AccountStatus.ACTIVE) {
      throw new AccountException(ErrorCode.ACC_009_ACCOUNT_STATUS_INVALID);
    }

    OffsetDateTime subscribedAt = OffsetDateTime.now();
    OffsetDateTime maturityAt = subscribedAt.plusMonths(product.getContractPeriodMonths());
    ProductContract contract =
        new ProductContract(
            requestingCustomerId,
            productCode,
            account.getAccountId(),
            request.subscriptionAmount(),
            subscribedAt,
            maturityAt,
            ContractStatus.ACTIVE);
    Long contractId = productContractRepository.save(contract).getContractId();
    // 가입 계약·출금·원장 기록이 같은 트랜잭션에 참여하므로 하나라도 실패하면 모두 롤백한다.
    // 같은 키의 거래가 이미 있으면 돈이 빠지지 않은 것이므로 가입도 되돌린다.
    withdrawalService.withdrawForSubscription(
        account.getAccountId(),
        request.subscriptionAmount(),
        "SUBSCRIBE-" + contractId,
        requestingCustomerId);

    return new ProductSubscribeResponse(
        String.valueOf(contractId), productCode, subscribedAt, maturityAt);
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
