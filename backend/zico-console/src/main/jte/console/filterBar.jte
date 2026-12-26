@import com.jitlogic.zico.console.ConsoleUrls
@import com.jitlogic.zico.console.FilterBar
@param ConsoleUrls urls
@param FilterBar filters
<div id="filter-bar" class="filter-bar">
    @template.console.navLink(href = filters.errors().href(), id = "errors-toggle", cls = "toggle", pressed = filters.errors().active() ? "true" : "false", content = @`<span class="dot"></span>Errors only`)
    <span class="sep"></span>
    <span class="presets">
        @for(var p : filters.presets())@template.console.navLink(href = p.href(), cls = p.active() ? "preset on" : "preset", content = @`${p.label()}`)@endfor
        <details class="menu custom${filters.customOpen() ? " on" : ""}">
            <summary>custom…</summary>
            <form class="menu-body" data-custom-range data-query action="${urls.root()}" method="get" hx-get="${urls.root()}" hx-target="#console" hx-select="#console" hx-swap="outerHTML" hx-push-url="true">
                @for(var f : filters.custom().before())<input type="hidden" name="${f.name()}" value="${f.value()}">@endfor
                <label>From <input type="datetime-local" data-range="from"></label>
                <label>To <input type="datetime-local" data-range="to"></label>
                <input type="hidden" name="from"><input type="hidden" name="to">
                @for(var f : filters.custom().after())<input type="hidden" name="${f.name()}" value="${f.value()}">@endfor
                <button type="submit">Apply</button>
            </form>
        </details>
    </span>
    <span class="sep"></span>
    <details class="menu" data-menu="min">
        <summary>${filters.min().label()}</summary>
        <div class="menu-body">
            @for(var l : filters.min().items())@template.console.navLink(href = l.href(), cls = l.active() ? "on" : null, content = @`${l.label()}`)@endfor
        </div>
    </details>
    @for(var m : filters.menus())
    <details class="menu" data-attr="${m.attr()}">
        <summary>${m.label()}</summary>
        <div class="menu-body">
            @for(var l : m.items())@template.console.navLink(href = l.href(), cls = l.active() ? "on" : null, content = @`${l.label()}`)@endfor
        </div>
    </details>
    @endfor
    <span class="spacer"></span>
    @for(var c : filters.chips())<span class="chip">${c.label()} @template.console.navLink(href = c.removeHref(), cls = "x", label = "Remove " + c.label(), content = @`×`)</span>@endfor
    @if(filters.clearAll() != null)@template.console.navLink(href = filters.clearAll(), cls = "clear-all", content = @`clear all`)@endif
</div>
