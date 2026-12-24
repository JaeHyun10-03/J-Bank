package com.jbank.scheduled.domain;

import com.jbank.global.exception.DomainException;
import com.jbank.global.exception.ErrorCode;

public class ScheduledTransferException extends DomainException {

  public ScheduledTransferException(ErrorCode errorCode) {
    super(errorCode);
  }

  public ScheduledTransferException(ErrorCode errorCode, String message) {
    super(errorCode, message);
  }
}
