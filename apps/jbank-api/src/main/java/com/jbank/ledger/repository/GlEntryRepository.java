package com.jbank.ledger.repository;

import com.jbank.ledger.domain.GlEntry;
import org.springframework.data.repository.Repository;

/** 고객 원장과 같이 추가만 한다. 수정·삭제 메서드를 의도적으로 노출하지 않는다. */
public interface GlEntryRepository extends Repository<GlEntry, Long> {

  GlEntry save(GlEntry entry);
}
