package com.proofr.founderreach;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.forwardedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

class SpaControllerTest {
    private final MockMvc mockMvc = MockMvcBuilders.standaloneSetup(new SpaController()).build();

    @Test
    void resetPasswordRouteForwardsToTheSpa() throws Exception {
        mockMvc.perform(get("/reset-password?token=example"))
                .andExpect(status().isOk())
                .andExpect(forwardedUrl("/index.html"));
    }
}
