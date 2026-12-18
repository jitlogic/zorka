@import com.jitlogic.zico.app.ui.ConsoleView.Page
@param Page page
@template.layout(title = "Traces", head = @`<script src="/js/theme.js"></script>
    <script src="/js/zico.js" defer></script>`, content = @`
<div id="console" hx-history-elt>
    @template.console.header(header = page.header(), filters = page.filters())
    @template.console.filterBar(filters = page.filters())
    <main data-list-url="${page.listUrl()}">
        <div class="list">
            <table class="t">
                <thead>
                    <tr><th class="c-time">Time</th><th class="c-dur">Duration</th><th class="c-ic"></th><th class="c-svc">Service</th><th>Description</th></tr>
                </thead>
                <tbody>
                    @template.console.rows(rows = page.rows())
                </tbody>
            </table>
        </div>
        @if(page.detailUrl() != null)<section id="detail" aria-label="Span details" hx-get="${page.detailUrl()}" hx-trigger="load"></section>@else<section id="detail" aria-label="Span details"></section>@endif
    </main>
    <footer>
        <span><span id="shown">${page.rows().count()}</span> spans shown · newest first</span>
        <span class="keys">j / k move · Enter open · Esc close · / search · e errors</span>
    </footer>
</div>
`)
