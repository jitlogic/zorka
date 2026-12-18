package com.jitlogic.zico.app.security;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.hamcrest.Matchers;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.test.web.servlet.MockMvc;

/** {@code zico.security.enabled: false} permits everything. */
@SpringBootTest(properties = "zico.security.enabled=false")
@AutoConfigureMockMvc
@Import(SecurityProbeController.class)
class SecurityDisabledTest {

    @Autowired
    MockMvc mvc;

    @Test
    void uiPageIsOpen() throws Exception {
        mvc.perform(get("/")).andExpect(status().isOk());
    }

    @Test
    void adminApiIsOpen() throws Exception {
        mvc.perform(get("/api/admin/probe")).andExpect(status().isOk());
    }

    @Test
    void uiPostWithoutTokenSucceeds() throws Exception {
        mvc.perform(post("/probe/whoami")).andExpect(status().isOk());
    }

    @Test
    void noCsrfMetaIsRendered() throws Exception {
        mvc.perform(get("/")).andExpect(content().string(Matchers.not(Matchers.containsString("_csrf"))));
    }
}
