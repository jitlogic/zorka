/* Sends the page's CSRF token as a header with every htmx request that is no GET. Loaded after the two meta elements. */
document.addEventListener('htmx:config:request', function (e) {
    var request = e.detail.ctx.request;
    if (request.method !== 'GET') {
        var header = document.querySelector('meta[name="_csrf_header"]').content;
        request.headers[header] = document.querySelector('meta[name="_csrf"]').content;
    }
});
