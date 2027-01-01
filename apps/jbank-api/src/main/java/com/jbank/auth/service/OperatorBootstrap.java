package com.jbank.auth.service;

import com.jbank.auth.domain.Operator;
import com.jbank.auth.domain.OperatorRole;
import com.jbank.auth.repository.OperatorRepository;
import java.nio.charset.StandardCharsets;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * 운영자가 한 명도 없을 때만 환경변수로 받은 값으로 최초 운영자를 만든다(ADR 0016). 이미 있으면 설정값을 보지도 않으므로, 만든 뒤에는 환경변수에서 비밀번호를 지워도
 * 된다. 배치 JVM은 api와 같은 이미지라 여기서는 제외한다.
 */
@Profile("!batch")
@Component
public class OperatorBootstrap implements ApplicationRunner {

  private static final Logger log = LoggerFactory.getLogger(OperatorBootstrap.class);
  private static final int MIN_PASSWORD_LENGTH = 12;
  private static final int MAX_LOGIN_ID_LENGTH = 50;

  private final OperatorRepository operatorRepository;
  private final PasswordEncoder passwordEncoder;
  private final String loginId;
  private final String password;

  public OperatorBootstrap(
      OperatorRepository operatorRepository,
      PasswordEncoder passwordEncoder,
      @Value("${jbank.operator.login-id:}") String loginId,
      @Value("${jbank.operator.password:}") String password) {
    this.operatorRepository = operatorRepository;
    this.passwordEncoder = passwordEncoder;
    this.loginId = loginId;
    this.password = password;
  }

  @Override
  @Transactional
  public void run(ApplicationArguments args) {
    // 두 프로세스가 동시에 떠도 한쪽이 커밋한 뒤에 다른 쪽이 인원을 세게 한다. 유니크 제약만으로는 늦은 쪽의
    // 기동이 실패하거나, 로그인ID가 다르면 두 명이 만들어진다. 락은 트랜잭션이 끝나면 풀린다.
    operatorRepository.lockForBootstrap();
    // 체험 계정은 아무것도 바꿀 수 없으므로 운영자가 있는 것으로 치지 않는다.
    if (operatorRepository.existsByRoleNot(OperatorRole.DEMO)) {
      return;
    }
    if (loginId.isBlank() && password.isBlank()) {
      log.warn("운영자 계정이 없습니다. 운영자 API를 쓰려면 최초 계정 환경변수를 설정하고 다시 기동하세요.");
      return;
    }
    validate();
    operatorRepository.save(
        new Operator(loginId, passwordEncoder.encode(password), OperatorRole.ADMIN, false));
    log.info("최초 운영자 계정을 만들었습니다. 이제 환경변수에서 비밀번호를 지워도 됩니다.");
  }

  // 잘못된 값으로 조용히 뜨면 운영자가 없는 채로 배포된 사실을 늦게 알게 된다. 값 자체는 메시지에 넣지 않는다.
  private void validate() {
    if (loginId.isBlank() || password.isBlank()) {
      throw new IllegalStateException(
          "JBANK_OPERATOR_LOGIN_ID와 JBANK_OPERATOR_PASSWORD는 함께 설정해야 합니다");
    }
    if (loginId.length() > MAX_LOGIN_ID_LENGTH) {
      throw new IllegalStateException(
          "JBANK_OPERATOR_LOGIN_ID는 " + MAX_LOGIN_ID_LENGTH + "자를 넘을 수 없습니다");
    }
    if (password.length() < MIN_PASSWORD_LENGTH) {
      throw new IllegalStateException(
          "JBANK_OPERATOR_PASSWORD는 " + MIN_PASSWORD_LENGTH + "자 이상이어야 합니다");
    }
    if (password.getBytes(StandardCharsets.UTF_8).length > OperatorAuthService.MAX_PASSWORD_BYTES) {
      throw new IllegalStateException(
          "JBANK_OPERATOR_PASSWORD는 " + OperatorAuthService.MAX_PASSWORD_BYTES + "바이트를 넘을 수 없습니다");
    }
  }
}
