package com.jbank.admin.repository;

import com.jbank.admin.dto.AdminCustomerSummary;
import com.jbank.customer.domain.Customer;
import java.util.List;
import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

/**
 * 운영자의 고객 검색. 결과가 최대 100건이라 필요한 열만 읽는다. 엔티티로 읽으면 쓰지도 않을 주민등록번호와 주소까지 복호화한다.
 *
 * <p>모두 고객번호의 내림차순(최근 가입순)이고, before보다 작은 번호부터 읽는다.
 */
public interface AdminCustomerRepository extends Repository<Customer, Long> {

  String SELECT =
      "select new com.jbank.admin.dto.AdminCustomerSummary("
          + "cast(c.customerId as string), c.name, c.loginId, c.status, c.kycGrade, c.createdAt) "
          + "from Customer c where c.customerId < :before ";
  String NEWEST_FIRST = "order by c.customerId desc";

  @Query(SELECT + NEWEST_FIRST)
  List<AdminCustomerSummary> findRecent(@Param("before") Long before, Limit limit);

  @Query(SELECT + "and c.customerId = :customerId")
  List<AdminCustomerSummary> findByCustomerId(
      @Param("customerId") Long customerId, @Param("before") Long before);

  @Query(SELECT + "and c.loginId = :loginId")
  List<AdminCustomerSummary> findByLoginId(
      @Param("loginId") String loginId, @Param("before") Long before);

  @Query(
      SELECT
          + "and c.customerId = (select a.customerId from Account a where a.accountNumber = :accountNumber)")
  List<AdminCustomerSummary> findByAccountNumber(
      @Param("accountNumber") String accountNumber, @Param("before") Long before);

  /**
   * @param pattern 특수문자를 '!'로 피한 LIKE 패턴
   */
  @Query(SELECT + "and c.name like :pattern escape '!' " + NEWEST_FIRST)
  List<AdminCustomerSummary> findByNamePattern(
      @Param("pattern") String pattern, @Param("before") Long before, Limit limit);
}
