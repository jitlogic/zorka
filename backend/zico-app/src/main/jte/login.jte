@import org.springframework.security.web.csrf.CsrfToken
@param CsrfToken csrf
@param boolean error = false
@param boolean logout = false
@template.layout(title = "Sign in", content = @`
<main class="login">
    <h1>Sign in to zico</h1>
    @if(error)<p class="login-message login-error" role="alert">Invalid username or password</p>@endif
    @if(logout)<p class="login-message" role="status">Signed out</p>@endif
    <form method="post" action="/login">
        <label for="username">Username</label>
        <input id="username" name="username" autocomplete="username" required autofocus>
        <label for="password">Password</label>
        <input id="password" type="password" name="password" autocomplete="current-password" required>
        <input type="hidden" name="${csrf.getParameterName()}" value="${csrf.getToken()}">
        <button type="submit">Sign in</button>
    </form>
</main>
`)
