@import com.jitlogic.zico.app.security.CsrfMeta
@import org.springframework.security.web.csrf.CsrfToken
!{CsrfToken csrf = CsrfMeta.current();}
@if(csrf != null)
    <meta name="_csrf" content="${csrf.getToken()}">
    <meta name="_csrf_header" content="${csrf.getHeaderName()}">
    <script src="/js/csrf.js"></script>
@endif
