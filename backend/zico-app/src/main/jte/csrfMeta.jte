@import com.jitlogic.zico.app.security.CsrfMeta
@import org.springframework.security.web.csrf.CsrfToken
!{CsrfToken csrf = CsrfMeta.current();}
@if(csrf != null)
    <meta name="_csrf" content="${csrf.getToken()}">
    <meta name="_csrf_header" content="${csrf.getHeaderName()}">
    <script>
        document.addEventListener('htmx:config:request', function (e) {
            var request = e.detail.ctx.request;
            if (request.method !== 'GET') {
                var header = document.querySelector('meta[name="_csrf_header"]').content;
                request.headers[header] = document.querySelector('meta[name="_csrf"]').content;
            }
        });
    </script>
@endif
