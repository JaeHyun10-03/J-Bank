package com.jbank.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.jbank.auth.domain.Operator;
import com.jbank.auth.domain.OperatorRole;
import com.jbank.auth.repository.OperatorRepository;
import com.jbank.auth.service.OperatorBootstrap;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.annotation.Import;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.containers.PostgreSQLContainer;

/** 최초 운영자 생성 규칙(REQ-04). 동시 기동까지 보려고 실제 PostgreSQL에서 커밋하며 확인한다. */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Transactional(propagation = Propagation.NOT_SUPPORTED)
@Import({
  com.jbank.common.crypto.PiiEncryptionKeyHolder.class,
  com.jbank.common.crypto.HmacKeyHolder.class
})
@ExtendWith(OutputCaptureExtension.class)
class OperatorBootstrapTest {

  private static final String PASSWORD = "bootstrap-pass-1";

  static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine");

  static {
    POSTGRES.start();
  }

  @DynamicPropertySource
  static void overrideProperties(DynamicPropertyRegistry registry) {
    registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
    registry.add("spring.datasource.username", POSTGRES::getUsername);
    registry.add("spring.datasource.password", POSTGRES::getPassword);
    String key = java.util.Base64.getEncoder().encodeToString(new byte[32]);
    registry.add("jbank.crypto.pii-key", () -> key);
    registry.add("jbank.crypto.hash-key", () -> key);
  }

  @Autowired private OperatorRepository operatorRepository;
  @Autowired private PlatformTransactionManager transactionManager;

  private final PasswordEncoder passwordEncoder = new BCryptPasswordEncoder(4);

  @BeforeEach
  void clear() {
    operatorRepository.deleteAll();
  }

  @Test
  void 운영자가_없고_둘_다_있으면_한_명을_만들고_해시만_저장한다(CapturedOutput output) {
    bootstrap("admin", PASSWORD);

    List<Operator> operators = operatorRepository.findAll();
    assertThat(operators).hasSize(1);
    assertThat(operators.get(0).getLoginId()).isEqualTo("admin");
    assertThat(operators.get(0).getPasswordHash()).startsWith("$2").doesNotContain(PASSWORD);
    assertThat(passwordEncoder.matches(PASSWORD, operators.get(0).getPasswordHash())).isTrue();
    assertThat(output).contains("최초 운영자 계정을 만들었습니다").doesNotContain(PASSWORD);
  }

  @Test
  void 체험_계정만_있으면_최초_관리자를_만든다() {
    operatorRepository.save(new Operator("demo-1", "!", OperatorRole.DEMO, false));

    bootstrap("admin", PASSWORD);

    assertThat(operatorRepository.findByLoginId("admin"))
        .hasValueSatisfying(
            admin -> {
              assertThat(admin.getRole()).isEqualTo(OperatorRole.ADMIN);
              assertThat(admin.isPasswordChangeRequired()).isFalse();
            });
  }

  @Test
  void 둘_다_비어_있으면_만들지_않고_기동한다() {
    bootstrap("", "");

    assertThat(operatorRepository.count()).isZero();
  }

  @ParameterizedTest
  @CsvSource(
      value = {"admin,''", "'',bootstrap-pass-1", "admin,12345678901"},
      emptyValue = "")
  void 하나만_있거나_비밀번호가_11자면_이유를_알리고_기동을_중단한다(String loginId, String password) {
    assertThatThrownBy(() -> bootstrap(loginId, password))
        .isInstanceOf(IllegalStateException.class)
        .hasMessageContaining("JBANK_OPERATOR_")
        .satisfies(
            ex -> {
              if (!password.isEmpty()) {
                assertThat(ex.getMessage()).doesNotContain(password);
              }
            });
    assertThat(operatorRepository.count()).isZero();
  }

  @ParameterizedTest
  @ValueSource(ints = {12, 72})
  void 비밀번호_길이_경계_안쪽은_만든다(int length) {
    bootstrap("a".repeat(50), "p".repeat(length));

    assertThat(operatorRepository.count()).isEqualTo(1);
  }

  @Test
  void 비밀번호가_73바이트거나_로그인ID가_51자면_중단한다() {
    assertThatThrownBy(() -> bootstrap("admin", "p".repeat(73)))
        .isInstanceOf(IllegalStateException.class);
    // 글자 수는 25자지만 UTF-8로 75바이트다.
    assertThatThrownBy(() -> bootstrap("admin", "가".repeat(25)))
        .isInstanceOf(IllegalStateException.class);
    assertThatThrownBy(() -> bootstrap("a".repeat(51), PASSWORD))
        .isInstanceOf(IllegalStateException.class);
    assertThat(operatorRepository.count()).isZero();
  }

  @ParameterizedTest
  @CsvSource(
      value = {"other,bootstrap-pass-2", "admin,''", "'',''", "admin,short"},
      emptyValue = "")
  void 운영자가_이미_있으면_설정값을_검사하지_않고_아무것도_바꾸지_않는다(String loginId, String password) {
    bootstrap("admin", PASSWORD);
    String hash = operatorRepository.findAll().get(0).getPasswordHash();

    assertThatCode(() -> bootstrap(loginId, password)).doesNotThrowAnyException();

    assertThat(operatorRepository.findAll())
        .singleElement()
        .satisfies(
            operator -> {
              assertThat(operator.getLoginId()).isEqualTo("admin");
              assertThat(operator.getPasswordHash()).isEqualTo(hash);
            });
  }

  // 로그인ID를 다르게 줘서 유니크 제약이 아니라 락이 막는지까지 확인한다.
  @ParameterizedTest
  @CsvSource({"admin,admin", "admin-a,admin-b"})
  void 두_프로세스가_동시에_기동해도_한_명만_만들고_둘_다_성공한다(String first, String second) throws Exception {
    ExecutorService executor = Executors.newFixedThreadPool(2);
    try {
      for (int i = 0; i < 10; i++) {
        operatorRepository.deleteAll();
        CyclicBarrier barrier = new CyclicBarrier(2);
        Future<?> a = executor.submit(startTogether(barrier, first));
        Future<?> b = executor.submit(startTogether(barrier, second));
        a.get(30, TimeUnit.SECONDS);
        b.get(30, TimeUnit.SECONDS);

        assertThat(operatorRepository.count()).isEqualTo(1);
      }
    } finally {
      executor.shutdownNow();
    }
  }

  @Test
  void 배치_프로파일에는_빈이_없다() {
    ApplicationContextRunner runner =
        new ApplicationContextRunner()
            .withBean(OperatorRepository.class, () -> operatorRepository)
            .withBean(PasswordEncoder.class, () -> passwordEncoder)
            .withUserConfiguration(OperatorBootstrap.class);

    runner.run(context -> assertThat(context).hasSingleBean(OperatorBootstrap.class));
    runner
        .withPropertyValues("spring.profiles.active=batch")
        .run(context -> assertThat(context).doesNotHaveBean(OperatorBootstrap.class));
  }

  private Callable<Void> startTogether(CyclicBarrier barrier, String loginId) {
    return () -> {
      barrier.await(10, TimeUnit.SECONDS);
      bootstrap(loginId, PASSWORD);
      return null;
    };
  }

  /** 설정값만 바꿔 기동 시 실행을 흉내 낸다. 직접 만든 객체라 @Transactional을 같은 범위로 감싼다. */
  private void bootstrap(String loginId, String password) {
    OperatorBootstrap bootstrap =
        new OperatorBootstrap(operatorRepository, passwordEncoder, loginId, password);
    new TransactionTemplate(transactionManager).executeWithoutResult(status -> bootstrap.run(null));
  }
}
