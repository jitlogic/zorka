@import com.jitlogic.zico.console.ConsoleUrls
@import com.jitlogic.zico.console.ConsoleView.Header
@import com.jitlogic.zico.console.FilterBar
@param ConsoleUrls urls
@param Header header
@param FilterBar filters
<header>
    <span class="brand">ZICO</span>
    <form role="search" class="search" data-query action="${urls.root()}" method="get" hx-get="${urls.root()}" hx-target="#console" hx-select="#console" hx-swap="outerHTML" hx-push-url="true">
        @for(var f : filters.search().before())<input type="hidden" name="${f.name()}" value="${f.value()}">@endfor
        <label for="search" class="sr">Search</label>
        <input id="search" type="search" name="q" value="${filters.text()}" placeholder="Search" autocomplete="off">
        @for(var f : filters.search().after())<input type="hidden" name="${f.name()}" value="${f.value()}">@endfor
        <button type="submit" aria-label="Search">@template.icon(name = "search")</button>
    </form>
    <span id="store-status" class="mu">${header.store()}</span>
    @if(header.storeError() != null)<span class="err">${header.storeError()}</span>@endif
    <button type="button" id="theme-toggle" class="icon-btn" aria-label="Toggle light and dark theme"><span class="to-light">@template.icon(name = "sun")</span><span class="to-dark">@template.icon(name = "moon")</span></button>
    @if(header.user() != null)
    <details class="menu user">
        <summary>@template.icon(name = "user") ${header.user().name()}</summary>
        <div class="menu-body">
            <div class="mu">${header.user().role()}</div>
            <form action="${urls.at("logout")}" method="post">
                @if(header.user().csrfToken() != null)<input type="hidden" name="${header.user().csrfName()}" value="${header.user().csrfToken()}">@endif
                <button type="submit">Sign out</button>
            </form>
        </div>
    </details>
    @endif
</header>
