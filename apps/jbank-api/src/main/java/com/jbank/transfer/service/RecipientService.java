package com.jbank.transfer.service;

import com.jbank.account.domain.Account;
import com.jbank.account.domain.AccountStatus;
import com.jbank.account.repository.AccountRepository;
import com.jbank.customer.repository.CustomerRepository;
import com.jbank.global.exception.ErrorCode;
import com.jbank.transfer.domain.TransactionException;
import com.jbank.transfer.dto.RecipientResponse;
import com.jbank.transfer.repository.TransactionRepository;
import java.util.List;
import org.springframework.data.domain.Limit;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 송금 전에 받는 사람을 확인하는 조회. 이름을 돌려주는 곳은 거래할 수 있는 계좌일 때뿐이다. */
@Service
public class RecipientService {

  private static final Limit RECENT_LIMIT = Limit.of(5);

  private final AccountRepository accountRepository;
  private final CustomerRepository customerRepository;
  private final TransactionRepository transactionRepository;
  private final RecipientLookupLimit lookupLimit;

  public RecipientService(
      AccountRepository accountRepository,
      CustomerRepository customerRepository,
      TransactionRepository transactionRepository,
      RecipientLookupLimit lookupLimit) {
    this.accountRepository = accountRepository;
    this.customerRepository = customerRepository;
    this.transactionRepository = transactionRepository;
    this.lookupLimit = lookupLimit;
  }

  @Transactional(readOnly = true)
  public RecipientResponse lookup(String accountNumber, Long customerId) {
    lookupLimit.acquire(customerId);
    Account account =
        accountRepository
            .findByAccountNumber(accountNumber)
            .orElseThrow(
                () -> new TransactionException(ErrorCode.TXN_003_COUNTERPARTY_ACCOUNT_NOT_FOUND));
    if (account.getStatus() != AccountStatus.ACTIVE) {
      throw new TransactionException(ErrorCode.TXN_004_COUNTERPARTY_ACCOUNT_INVALID);
    }
    String name =
        customerRepository
            .findNameById(account.getCustomerId())
            .orElseThrow(() -> new IllegalStateException("계좌의 고객이 없습니다"));
    return new RecipientResponse(account.getAccountNumber(), name);
  }

  /** 이미 돈을 보낸 상대라 조회 횟수에 넣지 않는다. */
  @Transactional(readOnly = true)
  public List<RecipientResponse> recent(Long customerId) {
    return transactionRepository.findRecentRecipients(customerId, RECENT_LIMIT);
  }
}
