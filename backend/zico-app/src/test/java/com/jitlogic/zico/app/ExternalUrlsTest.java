package com.jitlogic.zico.app;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** The scanner behind {@link NoExternalUrlsTest} must itself be able to fail. */
class ExternalUrlsTest {

    private static final String OWN = "http://localhost:8640";

    @Test
    void reportsAScriptLoadedFromACdn() {
        String html = "<html><script src=\"https://cdn.example.com/x.js\"></script></html>";

        assertThat(ExternalUrls.external(html, OWN, Set.of())).containsExactly("https://cdn.example.com/x.js");
    }

    @Test
    void reportsACssUrlPointingToAnotherHost() {
        String css = "@font-face { src: url(https://fonts.example.com/f.woff); }";

        assertThat(ExternalUrls.external(css, OWN, Set.of())).containsExactly("https://fonts.example.com/f.woff");
    }

    @Test
    void reportsEveryOffenceOnceInOrderOfAppearance() {
        String body = "a http://a.example/1 b https://b.example/2 c http://a.example/1";

        assertThat(ExternalUrls.external(body, OWN, Set.of()))
                .containsExactly("http://a.example/1", "https://b.example/2");
    }

    @Test
    void ignoresTheOwnOriginAndAllowlistedStrings() {
        String body = "<svg xmlns=\"http://www.w3.org/2000/svg\"></svg> <a href=\"http://localhost:8640/x\">";

        assertThat(ExternalUrls.external(body, OWN, Set.of("http://www.w3.org/2000/svg"))).isEmpty();
    }

    @Test
    void anAllowlistedPrefixDoesNotExcuseALongerUrl() {
        String body = "http://www.w3.org/2000/svg/evil.js";

        assertThat(ExternalUrls.external(body, OWN, Set.of("http://www.w3.org/2000/svg")))
                .containsExactly("http://www.w3.org/2000/svg/evil.js");
    }

    @Test
    void ownOriginDoesNotExcuseALookAlikeHost() {
        assertThat(ExternalUrls.external("http://localhost:86400/x", OWN, Set.of()))
                .containsExactly("http://localhost:86400/x");
    }

    @Test
    void assetLinksCollectsSameOriginTargetsOfScriptLinkAndImg() {
        String html = """
                <link rel="stylesheet" href="/css/zico.css">
                <script src='/webjars/htmx.org/dist/htmx.min.js' defer></script>
                <img alt="x" src="img/logo.svg">
                <a href="/not-an-asset">x</a>
                <script src="https://cdn.example.com/x.js"></script>
                <img src="data:image/png;base64,AAAA">
                """;

        assertThat(ExternalUrls.assetLinks(html))
                .containsExactly("/css/zico.css", "/webjars/htmx.org/dist/htmx.min.js", "img/logo.svg");
    }

    @Test
    void cssLinksCollectsUrlAndImportTargetsExceptDataAndAbsoluteOnes() {
        String css = """
                @import "base.css";
                @import url('theme.css');
                a { background: url( "../img/a.svg" ); }
                b { background: url(data:image/svg+xml;base64,AAAA); }
                c { background: url(https://fonts.example.com/f.woff); }
                """;

        assertThat(ExternalUrls.cssLinks(css)).containsExactly("base.css", "theme.css", "../img/a.svg");
    }

    @Test
    void protocolRelativeTargetsAreKeptAndRecognisedSoTheyCanBeReported() {
        String html = "<script src=\"//cdn.example.com/x.js\"></script><link href=\"/css/zico.css\">";
        String css = "a { background: url(//fonts.example.com/f.woff); } @import '//cdn.example.com/b.css';";

        assertThat(ExternalUrls.assetLinks(html)).containsExactly("//cdn.example.com/x.js", "/css/zico.css");
        assertThat(ExternalUrls.cssLinks(css)).containsExactly("//cdn.example.com/b.css", "//fonts.example.com/f.woff");
        assertThat(ExternalUrls.isProtocolRelative("//cdn.example.com/x.js")).isTrue();
        assertThat(ExternalUrls.isProtocolRelative("/css/zico.css")).isFalse();
        assertThat(ExternalUrls.isProtocolRelative("img/logo.svg")).isFalse();
    }

    @Test
    void emptyInputGivesNothing() {
        assertThat(ExternalUrls.external("", OWN, Set.of())).isEqualTo(List.of());
        assertThat(ExternalUrls.assetLinks("")).isEmpty();
        assertThat(ExternalUrls.cssLinks("")).isEmpty();
    }
}
