@param boolean error = false
@template.layout(title = error ? "Sign-in failed" : "Signed out", content = @`
<main class="login">
    @if(error)
        <h1>Sign-in failed</h1>
        <p class="login-message login-error" role="alert">Signing in with the identity provider did not succeed.</p>
    @else
        <h1>Signed out</h1>
        <p>You have signed out of zico.</p>
    @endif
    <p><a href="/">Sign in again</a></p>
</main>
`)
