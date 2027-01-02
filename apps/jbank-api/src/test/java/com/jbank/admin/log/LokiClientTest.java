package com.jbank.admin.log;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.jbank.global.exception.DomainException;
import com.jbank.global.exception.ErrorCode;
import java.net.ServerSocket;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class LokiClientTest {

  @ParameterizedTest
  @ValueSource(strings = {"", " ", "loki:3100", "주소 아님"})
  void 주소가_없거나_잘못됐으면_503이다(String url) {
    assertUnavailable(url);
  }

  @Test
  void 연결을_거부하면_503이다() throws Exception {
    int port;
    try (ServerSocket socket = new ServerSocket(0)) {
      port = socket.getLocalPort();
    }
    assertUnavailable("http://localhost:" + port);
  }

  private static void assertUnavailable(String url) {
    LokiClient client = new LokiClient(url, new ObjectMapper());
    assertThatThrownBy(() -> client.findNewest("{service=\"api\"}", 1, 2, 1))
        .isInstanceOf(DomainException.class)
        .extracting(e -> ((DomainException) e).getErrorCode())
        .isEqualTo(ErrorCode.COMMON_011_SERVICE_UNAVAILABLE);
  }
}
