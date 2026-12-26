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
    @if(headHtml != null)$unsafe{headHtml}@endif
    <title>${title} · zico</title>
    <link rel="stylesheet" href="/css/zico.css">
    <script src="${htmxUrl}" defer></script>
    @if(head != null)${head}@endif
</head>
<body>
${content}
</body>
</html>
