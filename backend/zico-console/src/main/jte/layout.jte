@import com.jitlogic.zico.console.ConsoleUrls
@param ConsoleUrls urls
@param String title
@param gg.jte.Content content
@param gg.jte.Content head = null
@param String headHtml = null
@param String htmxUrl
<!DOCTYPE html>
<html lang="en">
<head>
    <meta charset="utf-8">
    <meta name="viewport" content="width=device-width, initial-scale=1">
    <meta name="htmx-config" content='{"includeIndicatorCSS":false}'>
    @if(headHtml != null)$unsafe{headHtml}@endif
    <title>${title} · zico</title>
    <link rel="stylesheet" href="${urls.at("css/zico.css")}">
    @if(head != null)${head}@endif
    <script src="${htmxUrl}" defer></script>
</head>
<body>
${content}
</body>
</html>
