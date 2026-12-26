@import com.jitlogic.zico.console.ExceptionView
@param ExceptionView exception
<div class="exc mono">
    <button type="button" class="copy exc-copy" data-copy="${exception.copyText()}" aria-label="Copy stack trace">copy</button>
    @for(var b : exception.blocks())<div class="exc-head err">@if(b.cause())Caused by: @endif${b.head()}</div>
    @for(var f : b.frames())<div class="exc-frame mu">at ${f}</div>@endfor
    @if(b.omitted() > 0)<div class="exc-frame mu">… ${b.omitted()} more</div>@endif
    @endfor
</div>
