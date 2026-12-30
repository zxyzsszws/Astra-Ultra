package com.astra.app;

import com.astra.app.exception.ApiExceptionHandler;
import com.astra.app.security.SecurityConfig;
import com.astra.common.error.BusinessException;
import com.astra.common.error.ErrorCode;
import com.astra.core.api.CurrentUserProvider;
import com.astra.core.api.JwtTokenVerifier;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@WebMvcTest(controllers = WebContractTest.Probe.class)
@Import({SecurityConfig.class, ApiExceptionHandler.class, WebContractTest.Probe.class})
class WebContractTest {
  @Autowired MockMvc mvc;
  @MockBean JwtTokenVerifier tokens;
  @MockBean CurrentUserProvider users;

  @RestController
  static class Probe {
    @PostMapping("/api/auth/login")
    String login() {
      throw new BusinessException(ErrorCode.CONFLICT, "冲突");
    }
  }

  @Test
  void rejectsUnauthenticatedApiRequests() throws Exception {
    mvc.perform(get("/api/auth/me")).andExpect(status().isUnauthorized())
        .andExpect(jsonPath("$.code").value("UNAUTHORIZED"))
        .andExpect(jsonPath("$.requestId").isNotEmpty());
  }

  @Test
  void translatesBusinessFailure() throws Exception {
    mvc.perform(post("/api/auth/login")).andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("CONFLICT"))
        .andExpect(jsonPath("$.requestId").isNotEmpty());
  }
}
