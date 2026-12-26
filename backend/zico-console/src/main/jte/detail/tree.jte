@import com.jitlogic.zico.console.DetailView.TreeBody
@param TreeBody body
<div class="tree-bar">
    <label class="sr" for="tree-find">Find method</label>
    <input id="tree-find" type="search" class="tree-find" placeholder="Find method" autocomplete="off">
    <span class="tree-matches mu" aria-live="polite"></span>
    <span class="spacer"></span>
    <label for="tree-collapse" class="mu">collapse below</label>
    <select id="tree-collapse" class="tree-collapse"><option value="1">1%</option><option value="5" selected>5%</option><option value="10">10%</option></select>
    <button type="button" class="tree-expand">Expand all</button>
</div>
<table class="t tree mono" data-tree>
    <colgroup><col style="width:72px"><col style="width:48px"><col></colgroup>
    <thead><tr><th class="r">Time</th><th class="r">%</th><th>Method</th></tr></thead>
    <tbody>
    @for(var t : body.rows())<tr data-d="${t.row().depth()}" data-p="${t.pct()}"><td class="r">${t.row().duration()}</td><td class="r ${t.row().heat().cssClass()}">${t.row().pctText()}</td><td class="mcell ${t.row().error() ? "err" : ""}" style="padding-left:${t.indent()}px">@if(t.row().hasChildren())<button type="button" class="tg" aria-label="Toggle">▾</button>@else<span class="tg"></span>@endif<span class="m" data-detail="${t.hasDetail() ? "" : null}">${t.row().method()}</span>@if(t.hasDetail()) <span class="dot" title="has attributes or an exception"></span>@endif</td></tr>
    @if(t.hasDetail())<tr class="cd" hidden><td colspan="3">@template.detail.attrs(attrs = t.attrs(), filters = false)@if(t.exception() != null)@template.detail.exception(exception = t.exception())@endif</td></tr>@endif
    @endfor
    @if(body.more() > 0)<tr class="notice"><td colspan="3" class="mu">${body.more()} more Method Calls not shown — see <code>${body.apiPath()}</code></td></tr>@endif
    </tbody>
</table>
