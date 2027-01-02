package com.jbank.product.repository;

import com.jbank.product.domain.ContractPayout;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.repository.Repository;

/** 지급 기록은 추가만 한다. 수정·삭제 메서드를 의도적으로 노출하지 않는다. */
public interface ContractPayoutRepository extends Repository<ContractPayout, Long> {

  ContractPayout save(ContractPayout payout);

  Optional<ContractPayout> findByIdempotencyKey(String idempotencyKey);

  List<ContractPayout> findByContractIdIn(Collection<Long> contractIds);
}
