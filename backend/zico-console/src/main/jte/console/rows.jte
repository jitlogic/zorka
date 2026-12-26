<%-- hx-sync: a newer request for #detail aborts the older one, so that no late answer replaces the newer Span. --%>
@import com.jitlogic.zico.console.ConsoleUrls
@import com.jitlogic.zico.console.ConsoleView.Rows
@param ConsoleUrls urls
@param Rows rows
@for(var r : rows.rows())<tr data-sel="${r.sel()}" class="${r.selected() ? "sel" : null}" hx-get="${r.detailUrl()}" hx-target="#detail" hx-sync="#detail:replace" hx-push-url="${r.selectUrl()}">
    <td class="c-time"><time datetime="${r.iso()}" data-fmt="time">${r.timeText()}</time></td>
    <td class="dur"><span class="num">${r.span().duration()}</span><span class="bar ${r.span().error() ? "err" : ""}"><i data-w="${r.span().barPercent()}"></i></span></td>
    <td class="ic">@template.icon(name = r.span().icon(), title = r.span().component())</td>
    <td class="svc mu">${r.span().service()}</td>
    <td class="desc ${r.span().error() ? "err" : ""}" title="${r.span().description()}">${r.span().description()}@if(r.span().traceSpans() > 0) <a class="trace-link mu" href="${r.traceSelectUrl()}" hx-get="${r.traceDetailUrl()}" hx-target="#detail" hx-sync="#detail:replace" hx-push-url="${r.traceSelectUrl()}" hx-trigger="click consume">⤷ ${r.span().traceSpans()} spans</a>@endif</td>
</tr>
@endfor
@if(rows.notice() != null)<tr class="notice"><td colspan="5" class="${rows.noticeError() ? "err" : "mu"}">${rows.notice()}@if(rows.noticeError()) @template.console.navLink(href = urls.root(), content = @`clear filters`)@endif</td></tr>@endif
@if(rows.moreUrl() != null)<tr class="more" hx-get="${rows.moreUrl()}" hx-trigger="intersect once" hx-swap="outerHTML"><td colspan="5" class="mu">Loading more…</td></tr>@endif
