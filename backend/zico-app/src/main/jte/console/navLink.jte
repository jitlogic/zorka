@param String href
@param gg.jte.Content content
@param String cls = null
@param String label = null
@param String id = null
@param String pressed = null
<a id="${id}" class="${cls}" aria-pressed="${pressed}" href="${href}" hx-get="${href}" hx-target="#console" hx-select="#console" hx-swap="outerHTML" hx-push-url="true" aria-label="${label}">${content}</a>
