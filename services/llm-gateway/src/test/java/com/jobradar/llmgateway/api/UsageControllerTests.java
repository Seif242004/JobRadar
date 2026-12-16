package com.jobradar.llmgateway.api;

import static com.jobradar.llmgateway.api.SliceSupport.service;
import static com.jobradar.llmgateway.api.SliceSupport.user;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jobradar.llmgateway.application.UsageQueryService;
import com.jobradar.llmgateway.application.port.UsageSummaryRow;
import com.jobradar.llmgateway.config.SecurityConfig;
import com.jobradar.llmgateway.domain.BudgetLimits;
import com.jobradar.llmgateway.domain.Spend;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(UsageController.class)
@Import(SecurityConfig.class)
@TestPropertySource(properties = "jobradar.security.jwks-uri=http://localhost:1/jwks")
class UsageControllerTests {

    @Autowired
    MockMvc mvc;

    @MockitoBean
    UsageQueryService usage;

    @Test
    void returnsTheCallersOwnUsage() throws Exception {
        LocalDate today = LocalDate.of(2026, 12, 16);
        given(usage.report(eq(SliceSupport.USER_ID), eq(7))).willReturn(new UsageQueryService.UsageReport(
                today.minusDays(6), today,
                List.of(new UsageSummaryRow(today, "groq", "cover_email", 3, 1200, 400, new BigDecimal("0.0012"))),
                new BigDecimal("0.0012"), 3, new Spend(new BigDecimal("0.01"), new BigDecimal("0.0012"), 3),
                new BudgetLimits(new BigDecimal("5"), new BigDecimal("0.5"), 300)));

        mvc.perform(get("/v1/usage").param("days", "7").with(user()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.rows[0].provider").value("groq"))
                .andExpect(jsonPath("$.totalCalls").value(3))
                .andExpect(jsonPath("$.limits.userDailyUsd").value(0.5));
    }

    @Test
    void serviceTokensAreNotAUser() throws Exception {
        given(usage.report(org.mockito.ArgumentMatchers.any(), anyInt())).willReturn(null);

        mvc.perform(get("/v1/usage").with(service()))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void requiresAToken() throws Exception {
        mvc.perform(get("/v1/usage")).andExpect(status().isUnauthorized());
    }
}
