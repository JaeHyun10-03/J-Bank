package com.jbank.admin.service;

import com.jbank.account.domain.Account;
import com.jbank.account.repository.AccountRepository;
import com.jbank.admin.dto.AdminAccountDetail;
import com.jbank.admin.dto.AdminAccountSummary;
import com.jbank.admin.dto.AdminCustomerDetail;
import com.jbank.admin.dto.AdminCustomerSearchRequest;
import com.jbank.admin.dto.AdminCustomerSummary;
import com.jbank.admin.dto.AdminGradeHistory;
import com.jbank.admin.dto.AdminReleaseRequest;
import com.jbank.admin.dto.AdminTransaction;
import com.jbank.admin.repository.AdminCustomerRepository;
import com.jbank.admin.repository.AdminReleaseRequestRepository;
import com.jbank.auth.config.OperatorViewer;
import com.jbank.customer.domain.Customer;
import com.jbank.customer.domain.CustomerRiskAssessmentHistory;
import com.jbank.customer.repository.CustomerRepository;
import com.jbank.customer.repository.CustomerRiskAssessmentHistoryRepository;
import com.jbank.global.exception.DomainException;
import com.jbank.global.exception.ErrorCode;
import com.jbank.global.paging.Cursor;
import com.jbank.global.paging.CursorPage;
import com.jbank.ledger.domain.LedgerEntry;
import com.jbank.ledger.repository.LedgerEntryRepository;
import com.jbank.transfer.domain.Transaction;
import com.jbank.transfer.domain.TransactionType;
import com.jbank.transfer.dto.TransactionDirection;
import com.jbank.transfer.repository.AccountHolder;
import com.jbank.transfer.repository.TransactionRepository;
import java.math.BigDecimal;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.data.domain.Limit;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 운영자의 고객·계좌·거래 조회. 볼 때마다 누가 봤는지를 같은 트랜잭션에 남긴다. */
@Service
public class AdminCustomerService {

  private static final int MIN_NAME_LENGTH = 2;

  private final AdminCustomerRepository adminCustomerRepository;
  private final CustomerRepository customerRepository;
  private final CustomerRiskAssessmentHistoryRepository historyRepository;
  private final AccountRepository accountRepository;
  private final TransactionRepository transactionRepository;
  private final LedgerEntryRepository ledgerEntryRepository;
  private final AdminReleaseRequestRepository adminReleaseRequestRepository;
  private final PersonalDataAccess personalDataAccess;

  public AdminCustomerService(
      AdminCustomerRepository adminCustomerRepository,
      CustomerRepository customerRepository,
      CustomerRiskAssessmentHistoryRepository historyRepository,
      AccountRepository accountRepository,
      TransactionRepository transactionRepository,
      LedgerEntryRepository ledgerEntryRepository,
      AdminReleaseRequestRepository adminReleaseRequestRepository,
      PersonalDataAccess personalDataAccess) {
    this.adminCustomerRepository = adminCustomerRepository;
    this.customerRepository = customerRepository;
    this.historyRepository = historyRepository;
    this.accountRepository = accountRepository;
    this.transactionRepository = transactionRepository;
    this.ledgerEntryRepository = ledgerEntryRepository;
    this.adminReleaseRequestRepository = adminReleaseRequestRepository;
    this.personalDataAccess = personalDataAccess;
  }

  @Transactional
  public CursorPage<AdminCustomerSummary> search(
      AdminCustomerSearchRequest request, OperatorViewer viewer) {
    // 값을 넣어 보고 나오는지로 가린 이름이나 계좌번호를 알아낼 수 없게 한다.
    if (viewer.demo() && request.hasKeyword()) {
      throw new DomainException(ErrorCode.COMMON_003_FORBIDDEN, "체험 계정은 검색할 수 없습니다");
    }
    int size = request.sizeOrDefault();
    CursorPage<AdminCustomerSummary> page =
        CursorPage.of(
            find(request, before(request.cursor()), Limit.of(size + 1)),
            size,
            customer -> Cursor.of(Long.parseLong(customer.customerId())),
            Function.identity());
    return personalDataAccess.list(viewer, "CUSTOMER_SEARCH", page, DemoView::customerSummary);
  }

  private List<AdminCustomerSummary> find(
      AdminCustomerSearchRequest request, Long before, Limit limit) {
    if (!request.hasKeyword()) {
      return adminCustomerRepository.findRecent(before, limit);
    }
    if (request.searchType() == null) {
      throw invalid("검색어의 종류를 골라주세요");
    }
    String keyword = request.keyword().trim();
    return switch (request.searchType()) {
      case CUSTOMER_ID ->
          adminCustomerRepository.findByCustomerId(parseCustomerId(keyword), before);
      case LOGIN_ID -> adminCustomerRepository.findByLoginId(keyword, before);
      case ACCOUNT_NUMBER -> adminCustomerRepository.findByAccountNumber(keyword, before);
      case NAME -> {
        if (keyword.codePointCount(0, keyword.length()) < MIN_NAME_LENGTH) {
          throw invalid("이름은 " + MIN_NAME_LENGTH + "자 이상 입력해주세요");
        }
        // %와 _를 글자 그대로 찾는다. 그대로 넘기면 '%%'만으로 모든 고객이 나온다.
        String escaped = keyword.replace("!", "!!").replace("%", "!%").replace("_", "!_");
        yield adminCustomerRepository.findByNamePattern(escaped + "%", before, limit);
      }
    };
  }

  @Transactional
  public AdminCustomerDetail getCustomer(Long customerId, OperatorViewer viewer) {
    Customer customer = customerRepository.findById(customerId).orElseThrow(this::notFound);
    List<AdminGradeHistory> history =
        historyRepository.findByCustomerId(customerId).stream()
            .sorted(Comparator.comparing(CustomerRiskAssessmentHistory::getAssessmentId).reversed())
            .map(AdminGradeHistory::from)
            .toList();
    List<AdminAccountSummary> accounts =
        accountRepository.findByCustomerId(customerId).stream()
            .sorted(Comparator.comparing(Account::getAccountId))
            .map(AdminAccountSummary::from)
            .toList();
    return personalDataAccess.detail(
        viewer,
        "CUSTOMER_DETAIL",
        "CUSTOMER",
        customerId,
        AdminCustomerDetail.of(customer, history, accounts),
        DemoView::customerDetail);
  }

  @Transactional
  public AdminAccountDetail getAccount(Long accountId, OperatorViewer viewer) {
    Account account = accountRepository.findById(accountId).orElseThrow(this::notFound);
    String customerName =
        customerRepository.findNameById(account.getCustomerId()).orElseThrow(this::notFound);
    AdminReleaseRequest latestReleaseRequest =
        adminReleaseRequestRepository.findNewestByAccount(accountId, Limit.of(1)).stream()
            .findFirst()
            .orElse(null);
    return personalDataAccess.detail(
        viewer,
        "ACCOUNT_DETAIL",
        "ACCOUNT",
        accountId,
        AdminAccountDetail.of(account, customerName, latestReleaseRequest),
        DemoView::accountDetail);
  }

  @Transactional
  public CursorPage<AdminTransaction> getTransactions(
      Long accountId, String cursor, int size, OperatorViewer viewer) {
    if (!accountRepository.existsById(accountId)) {
      throw notFound();
    }
    List<Transaction> rows =
        transactionRepository.findNewestByAccount(accountId, before(cursor), size + 1);
    Map<Long, AccountHolder> counterparties = loadCounterparties(accountId, rows);
    Map<Long, BigDecimal> balances = loadBalances(accountId, rows);
    CursorPage<AdminTransaction> page =
        CursorPage.of(
            rows,
            size,
            row -> Cursor.of(row.getTransactionId()),
            row -> toTransaction(accountId, row, counterparties, balances));
    return personalDataAccess.list(
        viewer, "ACCOUNT_TRANSACTIONS", "ACCOUNT", accountId, page, DemoView::transaction);
  }

  // 거래마다 조회하지 않도록 한 쪽 분량의 상대 계좌와 거래 뒤 잔액을 한 번에 읽는다.
  private Map<Long, AccountHolder> loadCounterparties(Long accountId, List<Transaction> rows) {
    Set<Long> accountIds =
        rows.stream()
            .map(row -> counterpartyId(accountId, row))
            .filter(Objects::nonNull)
            .collect(Collectors.toSet());
    return transactionRepository.findHolders(accountIds).stream()
        .collect(Collectors.toMap(AccountHolder::accountId, Function.identity()));
  }

  private Map<Long, BigDecimal> loadBalances(Long accountId, List<Transaction> rows) {
    List<Long> ids = rows.stream().map(Transaction::getTransactionId).toList();
    return ledgerEntryRepository.findByAccountIdAndTransactionIdIn(accountId, ids).stream()
        .collect(
            Collectors.toMap(LedgerEntry::getTransactionId, LedgerEntry::getBalanceAfterSnapshot));
  }

  private static Long counterpartyId(Long accountId, Transaction row) {
    if (row.getTransactionType() != TransactionType.TRANSFER) {
      return null;
    }
    return accountId.equals(row.getFromAccountId()) ? row.getToAccountId() : row.getFromAccountId();
  }

  private static AdminTransaction toTransaction(
      Long accountId,
      Transaction row,
      Map<Long, AccountHolder> counterparties,
      Map<Long, BigDecimal> balances) {
    Long counterpartyId = counterpartyId(accountId, row);
    AccountHolder counterparty = counterpartyId == null ? null : counterparties.get(counterpartyId);
    return new AdminTransaction(
        String.valueOf(row.getTransactionId()),
        row.getTransactionType(),
        row.getStatus(),
        accountId.equals(row.getFromAccountId())
            ? TransactionDirection.OUT
            : TransactionDirection.IN,
        row.getAmount(),
        balances.get(row.getTransactionId()),
        row.getMemo(),
        counterpartyId == null ? null : String.valueOf(counterpartyId),
        counterparty == null ? null : counterparty.accountNumber(),
        counterparty == null ? null : counterparty.recipientName(),
        row.getCreatedAt(),
        row.getProcessedAt());
  }

  private static Long before(String encodedCursor) {
    Cursor cursor = Cursor.parseId(encodedCursor);
    return cursor == null ? Long.MAX_VALUE : cursor.id();
  }

  private static Long parseCustomerId(String keyword) {
    try {
      return Long.valueOf(keyword);
    } catch (NumberFormatException e) {
      throw invalid("고객번호는 숫자로 입력해주세요");
    }
  }

  private static DomainException invalid(String message) {
    return new DomainException(ErrorCode.COMMON_001_VALIDATION_FAILED, message);
  }

  private DomainException notFound() {
    return new DomainException(ErrorCode.COMMON_004_NOT_FOUND);
  }
}
