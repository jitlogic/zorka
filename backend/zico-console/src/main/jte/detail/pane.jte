@import com.jitlogic.zico.console.DetailView.Pane
@param Pane pane
@if(pane.error() != null)<div class="detail"><div class="err detail-err">${pane.error()}</div></div>
@elseif(pane.missing() != null)<div class="detail">
    <div class="detail-head">
        <div class="head-line"><div class="desc mu">${pane.missing()}</div>
            <button type="button" class="icon-btn" data-close-detail aria-label="Close">@template.icon(name = "close")</button></div>
    </div>
</div>
@else<div class="detail">
    <div class="detail-head">
        <div class="head-line"><div class="desc ${pane.head().error() ? "err" : ""}">${pane.head().description()}</div>
            <button type="button" class="icon-btn" data-close-detail aria-label="Close">@template.icon(name = "close")</button></div>
        <div class="mu meta"><time datetime="${pane.head().iso()}" data-fmt="datetime">${pane.head().timeText()}</time> · duration <b>${pane.head().duration()}</b> · calls ${pane.head().calls()} · recorded ${pane.head().recs()} · errors ${pane.head().errors()}</div>
    </div>
    <div class="tabs" role="tablist">
        @for(var t : pane.tabs())<a class="tab" role="tab" aria-selected="${t.selected() ? "true" : "false"}" href="${t.href()}" hx-get="${t.detail()}" hx-target="#detail" hx-sync="#detail:replace" hx-push-url="${t.href()}">${t.label()}</a>@endfor
    </div>
    <div class="detail-body" role="tabpanel">
        @if(pane.bodyError() != null)<div class="err">${pane.bodyError()}</div>
        @elseif(pane.span() != null)@template.detail.span(body = pane.span())
        @elseif(pane.tree() != null)@template.detail.tree(body = pane.tree())
        @elseif(pane.stats() != null)@template.detail.stats(body = pane.stats())
        @elseif(pane.trace() != null)@template.detail.trace(body = pane.trace())
        @endif
    </div>
</div>
@endif
