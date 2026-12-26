@import com.jitlogic.zico.console.DetailView.StatsBody
@param StatsBody body
<table class="t stats">
    <colgroup><col style="width:60px"><col style="width:64px"><col style="width:64px"><col style="width:64px"><col></colgroup>
    <thead><tr>@for(var c : body.columns())<th class="r" aria-sort="${c.active() ? "descending" : null}"><a href="${c.url()}" hx-get="${c.url()}" hx-target="#detail" hx-push-url="false">${c.label()}</a></th>@endfor<th>Method</th></tr></thead>
    <tbody>
    @for(var r : body.rows())<tr><td class="r num">${r.calls()}</td><td class="r num">${r.total()}</td><td class="r num">${r.avg()}</td><td class="r num">${r.max()}</td><td class="mono ${r.errors() > 0 ? "err" : ""}" title="${r.errors() > 0 ? r.errors() + " errors" : null}">${r.method()}</td></tr>
    @endfor
    </tbody>
</table>
