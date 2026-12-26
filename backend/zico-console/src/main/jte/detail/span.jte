@import com.jitlogic.zico.console.DetailView.SpanBody
@param SpanBody body
@template.detail.attrs(attrs = body.attrs(), filters = true)
<div class="attrs ids">
    @for(var i : body.ids())<span class="k">${i.label()}</span><span class="v"><span class="vt mono">${i.value()}</span> <span class="act"><button type="button" class="copy" data-copy="${i.value()}" aria-label="Copy ${i.label()}">copy</button></span></span>@endfor
</div>
@if(body.exception() != null)@template.detail.exception(exception = body.exception())@endif
