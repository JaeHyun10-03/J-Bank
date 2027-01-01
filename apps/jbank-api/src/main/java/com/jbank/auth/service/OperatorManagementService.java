package com.jbank.auth.service;

import com.jbank.auth.AuthException;
import com.jbank.auth.domain.Operator;
import com.jbank.auth.domain.OperatorRole;
import com.jbank.auth.domain.OperatorStatus;
import com.jbank.auth.dto.OperatorCreateRequest;
import com.jbank.auth.dto.OperatorResponse;
import com.jbank.auth.repository.OperatorRepository;
import com.jbank.common.event.AuditEvent;
import com.jbank.global.exception.ErrorCode;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Sort;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 관리자가 다른 운영자를 추가하고 역할·사용 여부·비밀번호를 바꾼다.
 *
 * <p>변경은 한 번에 하나씩 처리하고, 차례가 왔을 때 요청한 사람이 아직 사용 중인 관리자인지 다시 본다. 자기 자신은 바꿀 수 없으므로 변경이 끝날 때마다 요청한 관리자가
 * 남는다. 두 관리자가 서로를 동시에 중지해도 뒤쪽은 이미 관리자가 아니라서 거절되고, 관리자가 0명이 되지 않는다.
 */
@Service
public class OperatorManagementService {

  private static final String CHANGE = "change";

  private final OperatorRepository operatorRepository;
  private final PasswordEncoder passwordEncoder;
  private final LoginAttemptService loginAttemptService;
  private final ApplicationEventPublisher eventPublisher;
  private final TransactionTemplate transactionTemplate;

  public OperatorManagementService(
      OperatorRepository operatorRepository,
      PasswordEncoder passwordEncoder,
      LoginAttemptService loginAttemptService,
      ApplicationEventPublisher eventPublisher,
      TransactionTemplate transactionTemplate) {
    this.operatorRepository = operatorRepository;
    this.passwordEncoder = passwordEncoder;
    this.loginAttemptService = loginAttemptService;
    this.eventPublisher = eventPublisher;
    this.transactionTemplate = transactionTemplate;
  }

  @Transactional(readOnly = true)
  public List<OperatorResponse> list() {
    return operatorRepository.findAll(Sort.by("operatorId")).stream()
        .map(OperatorResponse::from)
        .toList();
  }

  // bcrypt 계산이 오래 걸려, 락과 커넥션을 잡기 전에 끝낸다.
  public OperatorResponse create(OperatorCreateRequest request, Long actorId) {
    requireAssignable(request.role());
    OperatorPasswordPolicy.requireValid(request.temporaryPassword());
    String passwordHash = passwordEncoder.encode(request.temporaryPassword());
    return transactionTemplate.execute(
        status -> {
          lockAndRequireAdmin(actorId);
          if (operatorRepository.findByLoginId(request.loginId()).isPresent()) {
            throw new AuthException(ErrorCode.ACC_011_DUPLICATE_LOGIN_ID);
          }
          Operator created =
              operatorRepository.save(
                  new Operator(request.loginId(), passwordHash, request.role(), true));
          record(
              actorId,
              created.getOperatorId(),
              Map.of(CHANGE, "CREATED", "newRole", request.role().name()));
          return OperatorResponse.from(created);
        });
  }

  @Transactional
  public OperatorResponse changeRole(Long operatorId, OperatorRole role, Long actorId) {
    requireAssignable(role);
    return change(
        operatorId,
        actorId,
        target -> {
          OperatorRole previous = target.getRole();
          if (previous == role) {
            throw new AuthException(ErrorCode.COMMON_005_CONFLICT, "이미 그 역할입니다");
          }
          target.changeRole(role);
          return Map.of(CHANGE, "ROLE", "previousRole", previous.name(), "newRole", role.name());
        });
  }

  /** 중지하면 이미 준 토큰도 폐기한다. 다시 사용하게 해도 예전 토큰은 되살아나지 않는다. */
  @Transactional
  public OperatorResponse changeStatus(Long operatorId, OperatorStatus newStatus, Long actorId) {
    return change(
        operatorId,
        actorId,
        target -> {
          if (target.getStatus() == newStatus) {
            throw new AuthException(ErrorCode.COMMON_005_CONFLICT, "이미 그 상태입니다");
          }
          target.changeStatus(newStatus);
          operatorRepository.revokeTokens(operatorId);
          return Map.of(CHANGE, newStatus == OperatorStatus.ACTIVE ? "ENABLED" : "DISABLED");
        });
  }

  public void resetPassword(Long operatorId, String temporaryPassword, Long actorId) {
    OperatorPasswordPolicy.requireValid(temporaryPassword);
    String passwordHash = passwordEncoder.encode(temporaryPassword);
    OperatorResponse target =
        transactionTemplate.execute(
            status ->
                change(
                    operatorId,
                    actorId,
                    operator -> {
                      operator.changePassword(passwordHash, true);
                      operatorRepository.revokeTokens(operatorId);
                      return Map.of(CHANGE, "PASSWORD_RESET");
                    }));
    // 새 비밀번호를 받은 사람이 바로 로그인할 수 있게 잠금을 푼다. 저장이 되돌려지면 풀지 않도록 커밋한 뒤에 한다.
    loginAttemptService.reset(LoginAttemptService.Subject.OPERATOR, target.loginId());
  }

  private OperatorResponse change(
      Long operatorId, Long actorId, Function<Operator, Map<String, Object>> action) {
    lockAndRequireAdmin(actorId);
    if (operatorId.equals(actorId)) {
      throw new AuthException(
          ErrorCode.COMMON_005_CONFLICT, "자기 계정은 여기서 바꿀 수 없습니다. 다른 관리자에게 요청해주세요");
    }
    Operator target =
        operatorRepository
            .findById(operatorId)
            .orElseThrow(() -> new AuthException(ErrorCode.COMMON_004_NOT_FOUND));
    requireAssignable(target.getRole());
    record(actorId, operatorId, action.apply(target));
    return OperatorResponse.from(target);
  }

  private void lockAndRequireAdmin(Long actorId) {
    operatorRepository.lockForManagement();
    boolean admin =
        operatorRepository
            .findById(actorId)
            .filter(actor -> actor.getStatus() == OperatorStatus.ACTIVE)
            .filter(actor -> actor.getRole() == OperatorRole.ADMIN)
            .isPresent();
    if (!admin) {
      throw new AuthException(ErrorCode.COMMON_003_FORBIDDEN);
    }
  }

  private static void requireAssignable(OperatorRole role) {
    if (role == OperatorRole.DEMO) {
      throw new AuthException(ErrorCode.COMMON_001_VALIDATION_FAILED, "체험 계정은 설정으로만 만들며 바꿀 수 없습니다");
    }
  }

  private void record(Long actorId, Long operatorId, Map<String, Object> detail) {
    eventPublisher.publishEvent(
        AuditEvent.byOperator(actorId, "OPERATOR_CHANGED", "OPERATOR", operatorId, detail));
  }
}
