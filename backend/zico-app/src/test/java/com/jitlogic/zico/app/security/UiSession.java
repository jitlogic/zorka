package com.jitlogic.zico.app.security;

import java.net.CookieManager;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * A browser-like session against a running zico over real HTTP: keeps cookies, never follows redirects. Used by tests
 * that fetch pages behind the Local Mode login.
 */
public final class UiSession {

    private static final Pattern CSRF_FIELD = Pattern.compile("name=\"_csrf\"\\s+value=\"([^\"]+)\"");

    private final String origin;
    private final HttpClient http;

    /** An unauthenticated session against {@code origin} (e.g. {@code http://localhost:8640}). */
    public UiSession(String origin) {
        this.origin = origin;
        this.http = HttpClient.newBuilder()
                .cookieHandler(new CookieManager())
                .followRedirects(HttpClient.Redirect.NEVER)
                .build();
    }

    /** A new session signed in through the login form. */
    public static UiSession login(String origin, String username, String password) throws Exception {
        UiSession session = new UiSession(origin);
        session.signIn(username, password);
        return session;
    }

    /**
     * Signs in through the login form ({@code _csrf} taken from {@code GET /login}).
     *
     * @throws IllegalStateException if the login does not redirect away from the login page
     */
    public void signIn(String username, String password) throws Exception {
        String csrf = csrfField(get("/login").body());
        HttpResponse<String> response = postForm("/login",
                Map.of("username", username, "password", password, "_csrf", csrf));
        String location = response.headers().firstValue("Location").orElse("");
        if (response.statusCode() != 302 || location.contains("/login")) {
            throw new IllegalStateException("login of " + username + " failed: " + response.statusCode() + " "
                    + location);
        }
    }

    public HttpResponse<String> get(String path) throws Exception {
        return http.send(HttpRequest.newBuilder(uri(path)).build(), HttpResponse.BodyHandlers.ofString());
    }

    /** GET of an absolute URI with this session's cookies. */
    public HttpResponse<String> get(URI uri) throws Exception {
        return http.send(HttpRequest.newBuilder(uri).build(), HttpResponse.BodyHandlers.ofString());
    }

    public HttpResponse<String> postForm(String path, Map<String, String> form) throws Exception {
        String body = form.entrySet().stream()
                .map(e -> enc(e.getKey()) + "=" + enc(e.getValue()))
                .collect(Collectors.joining("&"));
        return http.send(HttpRequest.newBuilder(uri(path))
                        .header("Content-Type", "application/x-www-form-urlencoded")
                        .POST(HttpRequest.BodyPublishers.ofString(body))
                        .build(),
                HttpResponse.BodyHandlers.ofString());
    }

    /** Value of the hidden {@code _csrf} input of a form page. */
    public static String csrfField(String html) {
        Matcher m = CSRF_FIELD.matcher(html);
        if (!m.find()) {
            throw new IllegalStateException("no _csrf field in page");
        }
        return m.group(1);
    }

    private URI uri(String path) {
        return URI.create(origin + path);
    }

    private static String enc(String s) {
        return URLEncoder.encode(s, StandardCharsets.UTF_8);
    }
}
