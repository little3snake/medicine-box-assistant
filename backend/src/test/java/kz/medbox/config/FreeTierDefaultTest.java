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

/** Default tier: no MEDBOX_MODE and no model override in the environment. Real Spring property resolution. */
@SpringBootTest
@AutoConfigureMockMvc
@DisabledIfEnvironmentVariable(named = "GEMINI_MODEL", matches = ".+")
@DisabledIfEnvironmentVariable(named = "GEMINI_MODEL_FREE", matches = ".+")
@DisabledIfEnvironmentVariable(named = "MEDBOX_MODE", matches = ".+")
class FreeTierDefaultTest {

    @Autowired MockMvc mvc;

    @Test
    void healthReportsTheFreeModelFromTheProposal() throws Exception {
        mvc.perform(get("/api/health")).andExpect(status().isOk())
                .andExpect(jsonPath("$.mode").value("free"))
                .andExpect(jsonPath("$.model").value("gemini-3.6-flash"));
    }
}
