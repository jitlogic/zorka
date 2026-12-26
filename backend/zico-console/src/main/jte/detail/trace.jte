@import com.jitlogic.zico.console.DetailView.TraceBody
@param TraceBody body
<div class="mu trace-head">trace ${body.traceId()} · ${body.services()} services · ${body.spans()} spans@if(body.truncated()) · first ${body.spans()}@endif</div>
<div class="trace-rows">
    @for(var r : body.rows())@if(r.current())<div class="trow cur" style="padding-left:${r.indent()}px" aria-current="true"><span class="tdur num">${r.duration()}</span><span class="ts mu">${r.service()}</span><span class="tdesc ${r.error() ? "err" : ""}">${r.description()}</span></div>@else<a class="trow" style="padding-left:${r.indent()}px" href="${r.selectUrl()}" hx-get="${r.detailUrl()}" hx-target="#detail" hx-push-url="${r.selectUrl()}"><span class="tdur num">${r.duration()}</span><span class="ts mu">${r.service()}</span><span class="tdesc ${r.error() ? "err" : ""}">${r.description()}</span></a>@endif
    @endfor
</div>
