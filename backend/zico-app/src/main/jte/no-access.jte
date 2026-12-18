@import org.springframework.security.web.csrf.CsrfToken
@param String name
@param CsrfToken csrf
@template.layout(title = "No access", content = @`
<main class="login">
    <h1>No access</h1>
    @if(name != null)
        <p>You are signed in as <strong>${name}</strong>, but you have no access to zico.
            Ask an administrator for access, or sign out and sign in as another user.</p>
        <form method="post" action="/logout">
            @if(csrf != null)<input type="hidden" name="${csrf.getParameterName()}" value="${csrf.getToken()}">@endif
            <button type="submit">Sign out</button>
        </form>
    @else
        <p>You have no access to zico.</p>
        <p><a href="/">Sign in</a></p>
    @endif
</main>
`)
