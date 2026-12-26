package com.jitlogic.zico.app.security;

import static com.jitlogic.zico.app.security.TestUsers.ALICE;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

import java.io.InputStream;
import java.util.List;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;

/** htmx is the one file below {@code /zico/}: open without a login in both modes, and nothing else there is. */
class HtmxUrlTest {

    private static final String HTMX = "/zico/js/htmx.min.js";

    /** Neither served nor open: another file beside htmx, and htmx's URL of before. */
    private static final List<String> CLOSED = List.of("/zico/js/other.js", "/zico/js/zico.js", "/zico/css/zico.css",
            "/webjars/htmx.org/dist/htmx.min.js");

    private static void servesHtmxWithoutALogin(MockMvc mvc) throws Exception {
        MockHttpServletResponse r = mvc.perform(get(HTMX)).andReturn().getResponse();

        assertThat(r.getStatus()).isEqualTo(200);
        assertThat(r.getContentType()).isEqualTo("text/javascript");
        try (InputStream in = HtmxUrlTest.class.getResourceAsStream("/com/jitlogic/zico/console/static/js/htmx.min.js")) {
            assertThat(r.getContentAsByteArray()).hasSize(37_477).isEqualTo(in.readAllBytes());
        }
    }

    private static void servesNothingElse(MockMvc mvc, String loginUrl) throws Exception {
        for (String path : CLOSED) {
            MockHttpServletResponse anonymous = mvc.perform(get(path)).andReturn().getResponse();
            MockHttpServletResponse signedIn =
                    mvc.perform(get(path).with(user(ALICE).roles("USER"))).andReturn().getResponse();

            assertThat(anonymous.getStatus()).as(path).isEqualTo(302);
            assertThat(anonymous.getRedirectedUrl()).as(path).endsWith(loginUrl);
            assertThat(signedIn.getStatus()).as("signed in: %s", path).isEqualTo(404);
        }
    }

    @Nested
    @SpringBootTest
    @AutoConfigureMockMvc
    class LocalMode {

        @DynamicPropertySource
        static void users(DynamicPropertyRegistry registry) {
            TestUsers.register(registry);
        }

        @Autowired
        MockMvc mvc;

        @Test
        void htmxIsOpen() throws Exception {
            servesHtmxWithoutALogin(mvc);
        }

        @Test
        void nothingElseBelowZicoIsOpenOrServed() throws Exception {
            servesNothingElse(mvc, "/login");
        }
    }

    @Nested
    @SpringBootTest(properties = {"spring.security.oauth2.client.registration.github.client-id=zico",
            "spring.security.oauth2.client.registration.github.client-secret=secret"})
    @AutoConfigureMockMvc
    class SsoMode {

        @Autowired
        MockMvc mvc;

        @Test
        void htmxIsOpen() throws Exception {
            servesHtmxWithoutALogin(mvc);
        }

        @Test
        void nothingElseBelowZicoIsOpenOrServed() throws Exception {
            servesNothingElse(mvc, "/oauth2/authorization/github");
        }
    }
}
