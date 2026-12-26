@param String name
@param String title = null
<svg class="icon" width="14" height="14" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round" aria-hidden="${title == null ? "true" : null}" role="${title != null ? "img" : null}">@if(title != null)<title>${title}</title>@endif
@if("http".equals(name))<circle cx="12" cy="12" r="9"/><path d="M3 12h18M12 3c3 3 3 15 0 18M12 3c-3 3-3 15 0 18"/>
@elseif("db".equals(name))<ellipse cx="12" cy="5" rx="8" ry="3"/><path d="M4 5v14c0 1.7 3.6 3 8 3s8-1.3 8-3V5M4 12c0 1.7 3.6 3 8 3s8-1.3 8-3"/>
@elseif("spring".equals(name))<path d="M5 19c0-9 5-14 15-14 0 10-5 15-14 15"/><path d="M5 19l8-8"/>
@elseif("messaging".equals(name))<path d="M4 8h14M14 4l4 4-4 4M20 16H6M10 12l-4 4 4 4"/>
@elseif("rpc".equals(name))<path d="M12 2l9 5v10l-9 5-9-5V7z"/><path d="M3 7l9 5 9-5M12 12v10"/>
@elseif("graphql".equals(name))<path d="M12 2l8.5 5v10L12 22l-8.5-5V7z"/><path d="M12 7l4.3 7.5H7.7z"/>
@elseif("websocket".equals(name))<path d="M8 3v5M16 3v5M6 8h12v4a6 6 0 0 1-12 0zM12 18v3"/>
@elseif("async".equals(name))<path d="M4 12h6l4-6h6M10 12l4 6h6M17 3l3 3-3 3M17 15l3 3-3 3"/>
@elseif("integration".equals(name))<circle cx="5" cy="12" r="2"/><circle cx="19" cy="5" r="2"/><circle cx="19" cy="19" r="2"/><path d="M7 12l10-6M7 12l10 6"/>
@elseif("mail".equals(name))<rect x="3" y="5" width="18" height="14" rx="2"/><path d="M3 7l9 6 9-6"/>
@elseif("startup".equals(name))<path d="M12 3v9"/><path d="M6.3 6.3a8 8 0 1 0 11.4 0"/>
@elseif("breaker".equals(name))<path d="M13 2L5 14h6l-1 8 8-12h-6z"/>
@elseif("app".equals(name))<path d="M8 6l-6 6 6 6M16 6l6 6-6 6"/>
@elseif("job".equals(name))<rect x="3" y="4" width="18" height="17" rx="2"/><path d="M3 9h18M8 2v4M16 2v4"/>
@elseif("search".equals(name))<circle cx="11" cy="11" r="7"/><path d="M21 21l-5-5"/>
@elseif("sun".equals(name))<circle cx="12" cy="12" r="4"/><path d="M12 2v2M12 20v2M4.9 4.9l1.4 1.4M17.7 17.7l1.4 1.4M2 12h2M20 12h2M4.9 19.1l1.4-1.4M17.7 6.3l1.4-1.4"/>
@elseif("moon".equals(name))<path d="M21 13A9 9 0 1 1 11 3a7 7 0 0 0 10 10z"/>
@elseif("user".equals(name))<circle cx="12" cy="8" r="4"/><path d="M4 21c0-4 4-6 8-6s8 2 8 6"/>
@elseif("close".equals(name))<path d="M6 6l12 12M18 6L6 18"/>
@elseif("error".equals(name))<circle cx="12" cy="12" r="9"/><path d="M12 7v6M12 17h.01"/>
@elseif("clock".equals(name))<circle cx="12" cy="12" r="9"/><path d="M12 7v5l3 2"/>
@elseif("filter".equals(name))<path d="M3 4h18l-7 9v6l-4 2v-8z"/>
@elseif("copy".equals(name))<rect x="9" y="9" width="12" height="12" rx="2"/><path d="M5 15V5a2 2 0 0 1 2-2h8"/>
@elseif("chevron-right".equals(name))<path d="M9 6l6 6-6 6"/>
@elseif("chevron-down".equals(name))<path d="M6 9l6 6 6-6"/>
@elseif("expand".equals(name))<path d="M4 9V4h5M20 9V4h-5M4 15v5h5M20 15v5h-5"/>
@else<circle cx="12" cy="12" r="4"/>
@endif</svg>
