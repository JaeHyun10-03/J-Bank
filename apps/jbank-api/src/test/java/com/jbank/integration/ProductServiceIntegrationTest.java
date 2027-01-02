package com.jbank.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.jbank.account.domain.Account;
import com.jbank.account.domain.AccountException;
import com.jbank.account.domain.AccountStatus;
import com.jbank.account.domain.AccountType;
import com.jbank.account.repository.AccountRepository;
import com.jbank.common.BankDay;
import com.jbank.common.crypto.HmacKeyHolder;
import com.jbank.common.crypto.PiiEncryptionKeyHolder;
import com.jbank.customer.domain.Customer;
import com.jbank.customer.domain.CustomerStatus;
import com.jbank.customer.domain.IdentityVerificationMethod;
import com.jbank.customer.domain.KycGrade;
import com.jbank.customer.domain.RiskLevel;
import com.jbank.customer.repository.CustomerRepository;
import com.jbank.global.config.ClockConfig;
import com.jbank.global.exception.ErrorCode;
import com.jbank.global.response.PageResponse;
import com.jbank.ledger.service.LedgerPosting;
import com.jbank.product.domain.Product;
import com.jbank.product.domain.ProductException;
import com.jbank.product.domain.ProductStatus;
import com.jbank.product.dto.ProductSubscribeRequest;
import com.jbank.product.dto.ProductSubscribeResponse;
import com.jbank.product.dto.ProductSummaryResponse;
import com.jbank.product.repository.ProductContractRepository;
import com.jbank.product.repository.ProductRepository;
import com.jbank.product.service.ContractQueryService;
import com.jbank.product.service.ContractTermsReader;
import com.jbank.product.service.ProductService;
import com.jbank.transfer.domain.TransactionException;
import com.jbank.transfer.service.IdempotencyRecovery;
import com.jbank.transfer.service.WithdrawalService;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.Base64;
import java.util.List;
import java.util.UUID;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.context.annotation.Import;
import org.springframework.data.domain.PageRequest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

@DataJpaTest
@Testcontainers
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import({
  LedgerPosting.class,
  PiiEncryptionKeyHolder.class,
  HmacKeyHolder.class,
  ProductService.class,
  ContractQueryService.class,
  ContractTermsReader.class,
  ClockConfig.class,
  WithdrawalService.class,
  IdempotencyRecovery.class
})
class ProductServiceIntegrationTest {

  @Container
  static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine");

  @DynamicPropertySource
  static void overrideProperties(DynamicPropertyRegistry registry) {
    registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
    registry.add("spring.datasource.username", POSTGRES::getUsername);
    registry.add("spring.datasource.password", POSTGRES::getPassword);
    registry.add("jbank.crypto.pii-key", () -> Base64.getEncoder().encodeToString(new byte[32]));
    registry.add("jbank.crypto.hash-key", () -> Base64.getEncoder().encodeToString(new byte[32]));
  }

  @Autowired private ProductRepository productRepository;
  @Autowired private ProductContractRepository productContractRepository;
  @Autowired private CustomerRepository customerRepository;
  @Autowired private AccountRepository accountRepository;
  @Autowired private ProductService productService;
  @Autowired private ContractQueryService contractQueryService;
  @Autowired private JdbcTemplate jdbcTemplate;

  @Test
  void 판매중인_상품만_목록에_나온다() {
    productRepository.saveAndFlush(
        new Product(
            "SAV-12M-001",
            "정기적금 12개월",
            new BigDecimal("0.0320"),
            new BigDecimal("100000.00"),
            12,
            ProductStatus.ON_SALE));
    productRepository.saveAndFlush(
        new Product(
            "SAV-OLD-001",
            "단종된 상품",
            new BigDecimal("0.0100"),
            new BigDecimal("10000.00"),
            6,
            ProductStatus.DISCONTINUED));

    PageResponse<ProductSummaryResponse> response = productService.list(PageRequest.of(0, 20));

    assertThat(response.content())
        .extracting(ProductSummaryResponse::productCode)
        .contains("SAV-12M-001")
        .doesNotContain("SAV-OLD-001");
  }

  @Test
  void 정상_가입이면_계약이_생성되고_만기일이_가입기간만큼_더해진다() {
    Product product = saveProduct("SAV-12M-002", 12, ProductStatus.ON_SALE);
    Long customerId = saveCustomer();
    Account account = saveAccount(customerId, AccountStatus.ACTIVE);

    ProductSubscribeResponse response =
        productService.subscribe(
            product.getProductCode(),
            new ProductSubscribeRequest(account.getAccountNumber(), new BigDecimal("100000.00")),
            UUID.randomUUID().toString(),
            customerId);

    assertThat(response.productCode()).isEqualTo(product.getProductCode());
    assertThat(response.maturityAt()).isEqualTo(BankDay.plusMonths(response.subscribedAt(), 12));
    assertThat(productContractRepository.findByCustomerId(customerId, PageRequest.of(0, 20)))
        .hasSize(1);
    assertThat(
            jdbcTemplate.queryForObject(
                "select interest_rate || ' ' || contract_period_months || ' ' || early_termination_rule"
                    + " from product_contracts where contract_id = ?",
                String.class,
                Long.valueOf(response.contractNumber())))
        .isEqualTo("0.0320 12 V1");
  }

  @Test
  void 최소가입금액_미달이면_거절한다() {
    Product product = saveProduct("SAV-12M-003", 12, ProductStatus.ON_SALE);
    Long customerId = saveCustomer();
    Account account = saveAccount(customerId, AccountStatus.ACTIVE);

    assertThatThrownBy(
            () ->
                productService.subscribe(
                    product.getProductCode(),
                    new ProductSubscribeRequest(account.getAccountNumber(), new BigDecimal("1.00")),
                    UUID.randomUUID().toString(),
                    customerId))
        .isInstanceOf(ProductException.class)
        .satisfies(
            ex ->
                assertThat(((ProductException) ex).getErrorCode())
                    .isEqualTo(ErrorCode.PRD_001_MIN_AMOUNT_NOT_MET));
  }

  @Test
  void 판매중지_상품이면_거절한다() {
    Product product = saveProduct("SAV-OLD-002", 12, ProductStatus.DISCONTINUED);
    Long customerId = saveCustomer();
    Account account = saveAccount(customerId, AccountStatus.ACTIVE);

    assertThatThrownBy(
            () ->
                productService.subscribe(
                    product.getProductCode(),
                    new ProductSubscribeRequest(
                        account.getAccountNumber(), new BigDecimal("100000.00")),
                    UUID.randomUUID().toString(),
                    customerId))
        .isInstanceOf(ProductException.class)
        .satisfies(
            ex ->
                assertThat(((ProductException) ex).getErrorCode())
                    .isEqualTo(ErrorCode.PRD_002_PRODUCT_NOT_AVAILABLE));
  }

  @Test
  void 계좌소유자가_아니면_거절한다() {
    Product product = saveProduct("SAV-12M-004", 12, ProductStatus.ON_SALE);
    Long ownerId = saveCustomer();
    Long requesterId = saveCustomer();
    Account account = saveAccount(ownerId, AccountStatus.ACTIVE);

    assertThatThrownBy(
            () ->
                productService.subscribe(
                    product.getProductCode(),
                    new ProductSubscribeRequest(
                        account.getAccountNumber(), new BigDecimal("100000.00")),
                    UUID.randomUUID().toString(),
                    requesterId))
        .isInstanceOf(AccountException.class)
        .satisfies(
            ex ->
                assertThat(((AccountException) ex).getErrorCode())
                    .isEqualTo(ErrorCode.COMMON_003_FORBIDDEN));
  }

  @Test
  void 정지된_계좌는_가입할_수_없다() {
    Product product = saveProduct("SAV-12M-005", 12, ProductStatus.ON_SALE);
    Long customerId = saveCustomer();
    Account account = saveAccount(customerId, AccountStatus.SUSPENDED);

    assertThatThrownBy(
            () ->
                productService.subscribe(
                    product.getProductCode(),
                    new ProductSubscribeRequest(
                        account.getAccountNumber(), new BigDecimal("100000.00")),
                    UUID.randomUUID().toString(),
                    customerId))
        .isInstanceOf(AccountException.class)
        .satisfies(
            ex ->
                assertThat(((AccountException) ex).getErrorCode())
                    .isEqualTo(ErrorCode.ACC_009_ACCOUNT_STATUS_INVALID));
  }

  @Test
  void 고객별_가입계약을_조회한다() {
    Product product = saveProduct("SAV-12M-006", 12, ProductStatus.ON_SALE);
    Long customerId = saveCustomer();
    Long otherCustomerId = saveCustomer();
    Account account = saveAccount(customerId, AccountStatus.ACTIVE);
    productService.subscribe(
        product.getProductCode(),
        new ProductSubscribeRequest(account.getAccountNumber(), new BigDecimal("100000.00")),
        UUID.randomUUID().toString(),
        customerId);

    PageResponse<com.jbank.product.dto.ContractSummaryResponse> response =
        contractQueryService.list(customerId, PageRequest.of(0, 20));

    assertThat(response.totalElements()).isEqualTo(1);
    assertThat(response.content().get(0).productCode()).isEqualTo(product.getProductCode());
    assertThat(contractQueryService.list(otherCustomerId, PageRequest.of(0, 20)).totalElements())
        .isEqualTo(0);
  }

  @Test
  @Transactional(propagation = Propagation.NOT_SUPPORTED)
  void 가입하면_계약_출금_원장이_함께_커밋된다() {
    // given
    Product product = saveProduct("ATOMIC-SUCCESS", 12, ProductStatus.ON_SALE);
    Long customerId = saveCustomer();
    Account account = saveAccount(customerId, AccountStatus.ACTIVE);
    // when
    ProductSubscribeResponse response =
        productService.subscribe(
            product.getProductCode(),
            new ProductSubscribeRequest(account.getAccountNumber(), new BigDecimal("100000")),
            UUID.randomUUID().toString(),
            customerId);
    // then
    assertThat(
            accountRepository
                .findById(account.getAccountId())
                .orElseThrow()
                .getCurrentBalanceCache())
        .isEqualByComparingTo("900000");
    assertThat(productContractRepository.findById(Long.valueOf(response.contractNumber())))
        .isPresent();
    assertThat(
            jdbcTemplate.queryForList(
                "select transaction_type from transactions where idempotency_key = ?",
                String.class,
                "SUBSCRIBE-" + response.contractNumber()))
        .containsExactly("SUBSCRIPTION");
    assertThat(
            jdbcTemplate.queryForObject(
                "select count(*) from ledger_entries where account_id = ? and entry_type = 'DEBIT' and amount = 100000",
                Long.class,
                account.getAccountId()))
        .isEqualTo(1L);
  }

  @Test
  @Transactional(propagation = Propagation.NOT_SUPPORTED)
  void 원장_저장_실패시_계약_거래_잔액이_모두_롤백된다() {
    // given
    Product product = saveProduct("ATOMIC-ROLLBACK", 12, ProductStatus.ON_SALE);
    Long customerId = saveCustomer();
    Account account = saveAccount(customerId, AccountStatus.ACTIVE);
    jdbcTemplate.execute(
        "alter table ledger_entries add constraint force_failure check (entry_id < 0) not valid");
    // when
    try {
      assertThatThrownBy(
              () ->
                  productService.subscribe(
                      product.getProductCode(),
                      new ProductSubscribeRequest(
                          account.getAccountNumber(), new BigDecimal("100000")),
                      UUID.randomUUID().toString(),
                      customerId))
          .isInstanceOf(RuntimeException.class);
    } finally {
      jdbcTemplate.execute("alter table ledger_entries drop constraint force_failure");
    }
    // then
    assertThat(productContractRepository.findByCustomerId(customerId, PageRequest.of(0, 20)))
        .isEmpty();
    assertThat(
            accountRepository
                .findById(account.getAccountId())
                .orElseThrow()
                .getCurrentBalanceCache())
        .isEqualByComparingTo("1000000");
    assertThat(
            jdbcTemplate.queryForObject(
                "select count(*) from transactions where from_account_id = ?",
                Long.class,
                account.getAccountId()))
        .isZero();
    assertThat(
            jdbcTemplate.queryForObject(
                "select count(*) from ledger_entries where account_id = ?",
                Long.class,
                account.getAccountId()))
        .isZero();
  }

  @Test
  @Transactional(propagation = Propagation.NOT_SUPPORTED)
  void 지급정지를_제외한_잔액이_부족하면_계약도_남기지_않는다() {
    // given
    Product product = saveProduct("ATOMIC-HOLD", 12, ProductStatus.ON_SALE);
    Long customerId = saveCustomer();
    Account account = saveAccount(customerId, AccountStatus.ACTIVE);
    account.hold(new BigDecimal("950000"));
    accountRepository.saveAndFlush(account);
    // when
    assertThatThrownBy(
            () ->
                productService.subscribe(
                    product.getProductCode(),
                    new ProductSubscribeRequest(
                        account.getAccountNumber(), new BigDecimal("100000")),
                    UUID.randomUUID().toString(),
                    customerId))
        .isInstanceOf(TransactionException.class);
    // then
    assertThat(productContractRepository.findByCustomerId(customerId, PageRequest.of(0, 20)))
        .isEmpty();
    Account unchanged = accountRepository.findById(account.getAccountId()).orElseThrow();
    assertThat(unchanged.getCurrentBalanceCache()).isEqualByComparingTo("1000000");
    assertThat(unchanged.getHoldAmount()).isEqualByComparingTo("950000");
  }

  @Test
  void 상품_행이_갱신돼도_목록_순서는_상품코드_오름차순이다() {
    // given
    saveProduct("ORDER-B", 12, ProductStatus.ON_SALE);
    saveProduct("ORDER-A", 12, ProductStatus.ON_SALE);
    saveProduct("ORDER-C", 12, ProductStatus.ON_SALE);
    forceSequentialScan();

    // when
    jdbcTemplate.update(
        "update products set interest_rate = interest_rate where product_code = 'ORDER-A'");

    // then
    // 다른 테스트가 커밋한 상품이 남아 있을 수 있어 이 테스트의 상품만 본다.
    assertThat(productService.list(PageRequest.of(0, 100)).content())
        .extracting(ProductSummaryResponse::productCode)
        .filteredOn(code -> code.startsWith("ORDER-"))
        .containsExactly("ORDER-A", "ORDER-B", "ORDER-C");
  }

  @Test
  void 계약_행이_갱신돼도_목록_순서는_계약ID_오름차순이다() {
    // given
    Product product = saveProduct("ORDER-CONTRACT", 12, ProductStatus.ON_SALE);
    Long customerId = saveCustomer();
    Account account = saveAccount(customerId, AccountStatus.ACTIVE);
    List<String> subscribedOrder =
        IntStream.range(0, 3)
            .mapToObj(
                i ->
                    productService
                        .subscribe(
                            product.getProductCode(),
                            new ProductSubscribeRequest(
                                account.getAccountNumber(), new BigDecimal("100000.00")),
                            UUID.randomUUID().toString(),
                            customerId)
                        .contractNumber())
            .toList();
    productContractRepository.flush();
    forceSequentialScan();

    // when
    jdbcTemplate.update(
        "update product_contracts set status = status where contract_id = ?",
        Long.valueOf(subscribedOrder.get(0)));

    // then
    assertThat(
            jdbcTemplate.queryForList(
                "select contract_id::text from product_contracts where customer_id = ? order by ctid",
                String.class,
                customerId))
        .isNotEqualTo(subscribedOrder);
    assertThat(contractQueryService.list(customerId, PageRequest.of(0, 20)).content())
        .extracting(com.jbank.product.dto.ContractSummaryResponse::contractNumber)
        .containsExactlyElementsOf(subscribedOrder);
  }

  // ORDER BY가 없으면 행의 물리 순서가 그대로 드러나는 실행계획으로 고정한다. 설정은 테스트 트랜잭션과
  // 함께 사라진다.
  private void forceSequentialScan() {
    jdbcTemplate.execute("set local enable_indexscan = off");
    jdbcTemplate.execute("set local enable_bitmapscan = off");
    jdbcTemplate.execute("set local enable_indexonlyscan = off");
  }

  private Product saveProduct(String productCode, int contractPeriodMonths, ProductStatus status) {
    Product product =
        new Product(
            productCode,
            "정기적금 " + contractPeriodMonths + "개월",
            new BigDecimal("0.0320"),
            new BigDecimal("100000.00"),
            contractPeriodMonths,
            status);
    return productRepository.saveAndFlush(product);
  }

  private Long saveCustomer() {
    Customer customer =
        new Customer(
            "정민성",
            "user-" + System.nanoTime(),
            "hash-" + System.nanoTime(),
            "900101-1234567",
            "hash-" + System.nanoTime(),
            LocalDate.of(1990, 1, 1),
            "010-1234-5678",
            "서울특별시 강남구",
            "회사원",
            IdentityVerificationMethod.FACE_TO_FACE,
            OffsetDateTime.now(),
            KycGrade.GENERAL,
            RiskLevel.LOW,
            null,
            null,
            CustomerStatus.ACTIVE);
    return customerRepository.saveAndFlush(customer).getCustomerId();
  }

  private Account saveAccount(Long customerId, AccountStatus status) {
    Account account =
        new Account(
            "110-" + System.nanoTime(),
            customerId,
            AccountType.CHECKING,
            status,
            new BigDecimal("1000000.00"),
            new BigDecimal("0.00"),
            OffsetDateTime.now());
    return accountRepository.saveAndFlush(account);
  }
}
