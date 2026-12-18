@param String title
@param gg.jte.Content content
@param gg.jte.Content head = null
<!DOCTYPE html>
<html lang="en">
<head>
    <meta charset="utf-8">
    <meta name="viewport" content="width=device-width, initial-scale=1">
    @template.csrfMeta()
    <title>${title} · zico</title>
    <link rel="stylesheet" href="/css/zico.css">
    <script src="/webjars/htmx.org/dist/htmx.min.js" defer></script>
    @if(head != null)${head}@endif
</head>
<body>
${content}
</body>
</html>
