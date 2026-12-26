@import com.jitlogic.zico.console.DetailView.Attr
@param java.util.List<Attr> attrs
@param boolean filters
@if(!attrs.isEmpty())<div class="attrs">
    @for(var a : attrs)<span class="k">${a.key()}</span><span class="v"><span class="vt mono">${a.value()}</span> <span class="act">@if(filters && a.filterUrl() != null)@template.console.navLink(href = a.filterUrl(), cls = "filter", content = @`filter`)@elseif(filters && a.unfilterUrl() != null)@template.console.navLink(href = a.unfilterUrl(), cls = "unfilter", content = @`unfilter`)@endif<button type="button" class="copy" data-copy="${a.value()}" aria-label="Copy ${a.key()}">copy</button></span></span>@endfor
</div>@endif
