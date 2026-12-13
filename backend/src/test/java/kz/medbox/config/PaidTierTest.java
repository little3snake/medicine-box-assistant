package kz.medbox.config;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.DisabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** The operator selects the paid tier and names the model: the nested placeholder must resolve to it. */
@SpringBootTest(properties = {"medbox.mode=paid", "gemini.model.paid=test-strong-model"})
@AutoConfigureMockMvc
@DisabledIfEnvironmentVariable(named = "GEMINI_MODEL", matches = ".+")
class PaidTierTest {

    @Autowired MockMvc mvc;

    @Test
    void healthReportsThePaidModel() throws Exception {
        mvc.perform(get("/api/health")).andExpect(status().isOk())
                .andExpect(jsonPath("$.mode").value("paid"))
                .andExpect(jsonPath("$.model").value("test-strong-model"));
    }
}
