package com.jbank.customer.repository;

import com.jbank.customer.domain.Customer;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface CustomerRepository extends JpaRepository<Customer, Long> {

  Optional<Customer> findByResidentRegNoHash(String residentRegNoHash);

  Optional<Customer> findByLoginId(String loginId);

  // 이름만 필요할 때 쓴다. 엔티티로 읽으면 암호화된 실명번호·연락처·주소까지 복호화한다.
  @Query("select c.name from Customer c where c.customerId = :customerId")
  Optional<String> findNameById(@Param("customerId") Long customerId);
}
