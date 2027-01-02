package com.jbank.support.reconciliation.domain;

import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Embedded;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.OrderBy;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** 원장 대사 한 번의 결과. 저장한 뒤에는 고치지 않는다. */
@Entity
@Table(name = "reconciliation_runs")
public class ReconciliationRun {

  /** 저장하는 어긋난 계좌의 최대 수. 장부가 크게 깨졌을 때 결과 저장이 커지지 않게 한다. 전체 건수는 따로 남는다. */
  public static final int MAX_MISMATCHES = 100;

  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  @Column(name = "run_id")
  private Long runId;

  @Column(name = "finished_at", nullable = false)
  private OffsetDateTime finishedAt;

  @Column(name = "checked_accounts", nullable = false)
  private int checkedAccounts;

  @Column(name = "mismatched_accounts", nullable = false)
  private int mismatchedAccounts;

  @Column(name = "transfer_debit_total", nullable = false, precision = 25, scale = 2)
  private BigDecimal transferDebitTotal;

  @Column(name = "transfer_credit_total", nullable = false, precision = 25, scale = 2)
  private BigDecimal transferCreditTotal;

  @Column(name = "unapplied_credit_total", nullable = false, precision = 25, scale = 2)
  private BigDecimal unappliedCreditTotal;

  @Column(name = "transfer_balanced", nullable = false)
  private boolean transferBalanced;

  @Column(name = "stale_credit_count", nullable = false)
  private long staleCreditCount;

  /** 이 검사가 없던 때의 결과에는 없다. */
  @Embedded private GeneralLedgerCheck generalLedger;

  @ElementCollection
  @CollectionTable(name = "reconciliation_mismatches", joinColumns = @JoinColumn(name = "run_id"))
  @OrderBy("accountId")
  private List<AccountMismatch> mismatches = new ArrayList<>();

  protected ReconciliationRun() {}

  /**
   * @param mismatches 어긋난 계좌 전부. 계좌 번호 순으로 앞의 100건만 저장한다.
   */
  public ReconciliationRun(
      int checkedAccounts,
      List<AccountMismatch> mismatches,
      BigDecimal transferDebitTotal,
      BigDecimal transferCreditTotal,
      BigDecimal unappliedCreditTotal,
      long staleCreditCount,
      GeneralLedgerCheck generalLedger) {
    this.finishedAt = OffsetDateTime.now();
    this.checkedAccounts = checkedAccounts;
    this.mismatchedAccounts = mismatches.size();
    this.transferDebitTotal = transferDebitTotal;
    this.transferCreditTotal = transferCreditTotal;
    this.unappliedCreditTotal = unappliedCreditTotal;
    // 차변은 기록됐는데 수신 계좌에 아직 반영되지 않은 금액은 정상이다(ADR 0012).
    this.transferBalanced =
        transferDebitTotal.compareTo(transferCreditTotal.add(unappliedCreditTotal)) == 0;
    this.staleCreditCount = staleCreditCount;
    this.generalLedger = generalLedger;
    this.mismatches =
        new ArrayList<>(
            mismatches.stream()
                .sorted(Comparator.comparing(AccountMismatch::accountId))
                .limit(MAX_MISMATCHES)
                .toList());
  }

  /** 운영자가 확인해야 하는 결과인가. */
  public boolean hasProblem() {
    return mismatchedAccounts > 0
        || !transferBalanced
        || staleCreditCount > 0
        || (generalLedger != null && generalLedger.hasProblem());
  }

  public Long getRunId() {
    return runId;
  }

  public OffsetDateTime getFinishedAt() {
    return finishedAt;
  }

  public int getCheckedAccounts() {
    return checkedAccounts;
  }

  public int getMismatchedAccounts() {
    return mismatchedAccounts;
  }

  public BigDecimal getTransferDebitTotal() {
    return transferDebitTotal;
  }

  public BigDecimal getTransferCreditTotal() {
    return transferCreditTotal;
  }

  public BigDecimal getUnappliedCreditTotal() {
    return unappliedCreditTotal;
  }

  public boolean isTransferBalanced() {
    return transferBalanced;
  }

  public long getStaleCreditCount() {
    return staleCreditCount;
  }

  /** 검사하지 않았으면 null이다. */
  public GeneralLedgerCheck getGeneralLedger() {
    return generalLedger;
  }

  public List<AccountMismatch> getMismatches() {
    return mismatches;
  }
}
