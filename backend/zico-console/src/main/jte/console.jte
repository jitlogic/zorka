@import com.jitlogic.zico.console.ConsoleUrls
@import com.jitlogic.zico.console.ConsoleView.Page
@param ConsoleUrls urls
@param Page page
@param String headHtml
@param String htmxUrl
@param String notice
@template.layout(title = "Traces", headHtml = headHtml, urls = urls, htmxUrl = htmxUrl, head = @`<script src="${urls.at("js/theme.js")}"></script>
    <script src="${urls.at("js/zico.js")}" defer></script>`, content = @`
<div id="console" hx-history-elt>
    @template.console.header(urls = urls, header = page.header(), filters = page.filters())
    @if(notice != null)<div class="mu">${notice}</div>@endif
    @template.console.filterBar(urls = urls, filters = page.filters())
    <main data-list-url="${page.listUrl()}">
        <div class="list">
            <table class="t">
                <thead>
                    <tr><th class="c-time">Time</th><th class="c-dur">Duration</th><th class="c-ic"></th><th class="c-svc">Service</th><th>Description</th></tr>
                </thead>
                <tbody>
                    @template.console.rows(urls = urls, rows = page.rows())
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
