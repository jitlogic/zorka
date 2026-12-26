/*
 * Client-side behaviour of the console: local times, bar widths and indents, keyboard, the row cursor, the theme
 * toggle, Esc to close the detail pane, the filter forms, and the Call tree (collapse, find, detail rows) and copy
 * buttons of the detail pane. All of that relies on DOM events and a MutationObserver only, so it keeps working
 * however htmx swaps the page. The one exception is what happens to a request that got no content of the console
 * (a login page, an error of the server, no answer): that part listens to htmx:before:request, htmx:before:response and
 * htmx:error.
 */
(function () {
    'use strict';

    /** The elements below root that match the selector, and root itself if it does. */
    function within(root, selector) {
        var list = Array.prototype.slice.call(root.querySelectorAll(selector));
        if (root.matches(selector)) {
            list.push(root);
        }
        return list;
    }

    // --- local times: <time datetime="<ISO UTC>" data-fmt="time|datetime">

    var PARTS = new Intl.DateTimeFormat('en-GB', {
        year: 'numeric', month: '2-digit', day: '2-digit', hour: '2-digit', minute: '2-digit', second: '2-digit',
        fractionalSecondDigits: 3, hourCycle: 'h23'
    });
    var ZONE = new Intl.DateTimeFormat('en-GB', {timeZoneName: 'short'});

    function parts(date) {
        var out = {};
        PARTS.formatToParts(date).forEach(function (p) {
            out[p.type] = p.value;
        });
        return out;
    }

    /** "HH:mm:ss.SSS" today, "MM-dd HH:mm:ss" on other days; mode "datetime": "yyyy-MM-dd HH:mm:ss.SSS". */
    function formatTime(date, mode) {
        var p = parts(date);
        var clock = p.hour + ':' + p.minute + ':' + p.second;
        if (mode === 'datetime') {
            return p.year + '-' + p.month + '-' + p.day + ' ' + clock + '.' + p.fractionalSecond;
        }
        var now = parts(new Date());
        if (p.year === now.year && p.month === now.month && p.day === now.day) {
            return clock + '.' + p.fractionalSecond;
        }
        return p.month + '-' + p.day + ' ' + clock;
    }

    /** The full local date-time with the zone, for the title. */
    function fullTime(date) {
        var zone = ZONE.formatToParts(date).filter(function (p) {
            return p.type === 'timeZoneName';
        })[0];
        return formatTime(date, 'datetime') + ' ' + Intl.DateTimeFormat().resolvedOptions().timeZone
            + (zone ? ' (' + zone.value + ')' : '');
    }

    function formatTimes(root) {
        within(root, 'time[data-fmt]').forEach(function (el) {
            var date = new Date(el.getAttribute('datetime'));
            if (isNaN(date.getTime())) {
                return;
            }
            var text = formatTime(date, el.getAttribute('data-fmt'));
            if (el.textContent !== text) {
                el.textContent = text;
            }
            el.title = fullTime(date);
        });
    }

    // --- sizes: a Content Security Policy may forbid style attributes, but not properties set by a script

    /** data-w is a width in percent, data-pad an indent in pixels. */
    function applySizes(root) {
        within(root, '[data-w], [data-pad]').forEach(function (el) {
            if (el.hasAttribute('data-w')) {
                el.style.width = el.getAttribute('data-w') + '%';
            }
            if (el.hasAttribute('data-pad')) {
                el.style.paddingLeft = el.getAttribute('data-pad') + 'px';
            }
        });
    }

    // --- forms: the search and custom range forms send only the parameters that have a value

    function localToUtc(value) {
        var d = new Date(value);
        return isNaN(d.getTime()) ? '' : d.toISOString().replace(/\.000Z$/, 'Z');
    }

    /**
     * Fills the custom range's hidden from/to and disables the empty hidden fields, so that only parameters with a
     * value are sent. The visible fields stay enabled (a disabled field cannot take focus); see {@link #onSubmit}.
     */
    function syncForm(form) {
        if (form.hasAttribute('data-custom-range')) {
            ['from', 'to'].forEach(function (name) {
                var local = form.querySelector('input[data-range=' + name + ']');
                form.querySelector('input[type=hidden][name=' + name + ']').value = local && local.value
                    ? localToUtc(local.value) : '';
            });
        }
        Array.prototype.forEach.call(form.querySelectorAll('input[type=hidden][name]'), function (input) {
            input.disabled = input.value === '';
        });
    }

    /** On submit also the visible fields are left out when empty, and enabled again right after. */
    function submitForm(form) {
        syncForm(form);
        var empty = Array.prototype.filter.call(form.querySelectorAll('input[name]:not([type=hidden])'),
            function (input) {
                return input.value === '';
            });
        empty.forEach(function (input) {
            input.disabled = true;
        });
        setTimeout(function () {
            empty.forEach(function (input) {
                input.disabled = false;
            });
        }, 0);
    }

    function syncForms(root) {
        within(root, 'form[data-query]').forEach(syncForm);
    }

    // --- row cursor and detail pane

    function rows() {
        return Array.prototype.slice.call(document.querySelectorAll('tr[data-sel]'));
    }

    function clearCursor() {
        Array.prototype.forEach.call(document.querySelectorAll('tr[data-sel].sel'), function (r) {
            r.classList.remove('sel');
        });
    }

    function setCursor(row) {
        clearCursor();
        row.classList.add('sel');
        row.scrollIntoView({block: 'nearest'});
    }

    /**
     * Marks the row of the page URL's sel when it arrives with a later page (the server marks it on the first page
     * only), unless the cursor is already on a row.
     */
    function markSelection() {
        var sel = new URLSearchParams(location.search).get('sel');
        if (!sel || document.querySelector('tr[data-sel].sel')) {
            return;
        }
        var row = rows().filter(function (r) {
            return r.getAttribute('data-sel') === sel;
        })[0];
        if (row) {
            row.classList.add('sel');
        }
    }

    function moveCursor(delta) {
        var list = rows();
        if (!list.length) {
            return;
        }
        var current = list.findIndex(function (r) {
            return r.classList.contains('sel');
        });
        var next = current < 0 ? (delta > 0 ? 0 : list.length - 1)
            : Math.min(list.length - 1, Math.max(0, current + delta));
        setCursor(list[next]);
        var more = document.querySelector('tr.more');
        if (more && next === list.length - 1) {
            more.scrollIntoView({block: 'nearest'});
        }
    }

    function openCursor() {
        var row = document.querySelector('tr[data-sel].sel');
        if (row) {
            row.click();
        }
    }

    /** Empties the detail pane and pushes the list URL (no selection). */
    function closeDetail() {
        paneRequest = null;
        var detail = document.getElementById('detail');
        var main = document.querySelector('main[data-list-url]');
        if (!detail || !detail.firstChild) {
            return;
        }
        detail.replaceChildren();
        clearCursor();
        if (main) {
            history.pushState({htmx: true}, '', main.getAttribute('data-list-url'));
        }
    }

    function closeMenus(except) {
        Array.prototype.forEach.call(document.querySelectorAll('details.menu[open]'), function (d) {
            if (d !== except) {
                d.open = false;
            }
        });
    }

    // --- Call tree: rows carry data-d (depth) and data-p (share); a collapsed node has data-c, an open detail row
    // data-o on its owner. Everything runs on the rendered rows, with no server round trip.

    function treeRows(table) {
        return Array.prototype.slice.call(table.tBodies[0].rows).filter(function (r) {
            return r.hasAttribute('data-d');
        });
    }

    function depthOf(row) {
        return parseInt(row.getAttribute('data-d'), 10);
    }

    function setHidden(row, hidden) {
        if (row.hidden !== hidden) {
            row.hidden = hidden;
        }
    }

    /** One forward pass: a row is hidden below a collapsed ancestor; a detail row shows with its open owner. */
    function layoutTree(table) {
        var body = table.tBodies[0];
        var limit = Infinity;
        var ownerShown = false;
        var ownerOpen = false;
        Array.prototype.forEach.call(body.rows, function (row) {
            if (row.classList.contains('cd')) {
                setHidden(row, !(ownerShown && ownerOpen));
                return;
            }
            if (!row.hasAttribute('data-d')) {
                return;
            }
            var d = depthOf(row);
            var collapsed = row.hasAttribute('data-c');
            ownerShown = d <= limit;
            ownerOpen = row.hasAttribute('data-o');
            setHidden(row, !ownerShown);
            if (ownerShown) {
                limit = collapsed ? d : Infinity;
            }
            var toggle = row.querySelector('button.tg');
            if (toggle) {
                var glyph = collapsed ? '\u25b8' : '\u25be';
                if (toggle.textContent !== glyph) {
                    toggle.textContent = glyph;
                }
            }
        });
    }

    /** Collapses every node with children whose share is below the threshold (percent), opens all others. */
    function initTree(table, threshold) {
        treeRows(table).forEach(function (row) {
            var toggle = row.querySelector('button.tg');
            if (toggle && parseFloat(row.getAttribute('data-p')) < threshold) {
                row.setAttribute('data-c', '');
            } else {
                row.removeAttribute('data-c');
            }
        });
        layoutTree(table);
    }

    function treeToolbar(el) {
        var root = el.closest('.detail-body');
        return {
            table: root && root.querySelector('table[data-tree]'),
            select: root && root.querySelector('.tree-collapse'),
            find: root && root.querySelector('.tree-find'),
            matches: root && root.querySelector('.tree-matches')
        };
    }

    function initTrees(root) {
        within(root, 'table[data-tree]').forEach(function (table) {
            found = {rows: [], at: -1};
            var bar = treeToolbar(table);
            initTree(table, bar.select ? parseFloat(bar.select.value) : 5);
        });
    }

    var found = {rows: [], at: -1};

    function showMatch(table, index) {
        found.rows.forEach(function (r) {
            r.classList.remove('cur');
        });
        found.at = index;
        var row = found.rows[index];
        if (row) {
            row.classList.add('cur');
            row.scrollIntoView({block: 'nearest'});
        }
    }

    /** Marks the rows whose method contains the text, opens their ancestors and shows the first. */
    function findInTree(input) {
        var bar = treeToolbar(input);
        var table = bar.table;
        if (!table) {
            return;
        }
        var q = input.value.trim().toLowerCase();
        var rows = treeRows(table);
        rows.forEach(function (r) {
            r.classList.remove('sel');
            r.classList.remove('cur');
        });
        found = {rows: [], at: -1};
        if (q) {
            // One forward pass: last[d] is the latest row seen at depth d, opened[r] marks ancestors
            // already expanded in this pass, so every row is visited O(1) times per match chain.
            var last = [];
            var opened = [];
            rows.forEach(function (row, i) {
                var d = depthOf(row);
                last[d] = i;
                opened[i] = false;
                if (row.querySelector('.m').textContent.toLowerCase().indexOf(q) >= 0) {
                    row.classList.add('sel');
                    found.rows.push(row);
                    for (var k = d - 1; k >= 0; k--) {
                        var a = last[k];
                        if (opened[a]) {
                            break;
                        }
                        opened[a] = true;
                        rows[a].removeAttribute('data-c');
                    }
                }
            });
            layoutTree(table);
            showMatch(table, found.rows.length ? 0 : -1);
        }
        if (bar.matches) {
            bar.matches.textContent = q ? (found.rows.length === 1 ? '1 match' : found.rows.length + ' matches') : '';
        }
    }

    function onTreeKey(e) {
        if (e.key === 'Enter' && e.target.matches && e.target.matches('.tree-find') && found.rows.length) {
            e.preventDefault();
            showMatch(treeToolbar(e.target).table, (found.at + 1) % found.rows.length);
        }
    }

    function onTreeInput(e) {
        if (e.target.matches && e.target.matches('.tree-find')) {
            findInTree(e.target);
        }
    }

    function onTreeChange(e) {
        if (e.target.matches && e.target.matches('.tree-collapse')) {
            var table = treeToolbar(e.target).table;
            if (table) {
                initTree(table, parseFloat(e.target.value));
                var find = treeToolbar(e.target).find;
                if (find && find.value) {
                    findInTree(find);
                }
            }
        }
    }

    /** Toggles, detail rows and Expand all; true when the click was one of them. */
    function onTreeClick(target) {
        var table = target.closest('table[data-tree]');
        var expand = target.closest('.tree-expand');
        if (expand) {
            var t = treeToolbar(expand).table;
            if (t) {
                treeRows(t).forEach(function (r) {
                    r.removeAttribute('data-c');
                });
                layoutTree(t);
            }
            return;
        }
        if (!table) {
            return;
        }
        var row = target.closest('tr[data-d]');
        if (!row) {
            return;
        }
        if (target.closest('button.tg')) {
            if (row.hasAttribute('data-c')) {
                row.removeAttribute('data-c');
            } else {
                row.setAttribute('data-c', '');
            }
            layoutTree(table);
        } else if (target.closest('.m[data-detail]')) {
            if (row.hasAttribute('data-o')) {
                row.removeAttribute('data-o');
            } else {
                row.setAttribute('data-o', '');
            }
            layoutTree(table);
        }
    }

    // --- copy buttons: <button data-copy="text">

    function copyText(text) {
        if (navigator.clipboard && window.isSecureContext) {
            return navigator.clipboard.writeText(text).catch(function () {
                copyFallback(text);
            });
        }
        copyFallback(text);
        return Promise.resolve();
    }

    /** Plain HTTP has no async clipboard: copy through a hidden textarea. */
    function copyFallback(text) {
        var area = document.createElement('textarea');
        area.value = text;
        area.setAttribute('readonly', '');
        area.style.position = 'fixed';
        area.style.opacity = '0';
        document.body.appendChild(area);
        area.select();
        try {
            document.execCommand('copy');
        } catch (e) {
            // nothing more to try
        }
        document.body.removeChild(area);
    }

    function onCopy(button) {
        copyText(button.getAttribute('data-copy'));
        if (button.getAttribute('data-label') === null) {
            button.setAttribute('data-label', button.textContent);
        }
        button.textContent = 'copied';
        clearTimeout(button.copiedTimer);
        button.copiedTimer = setTimeout(function () {
            button.textContent = button.getAttribute('data-label');
        }, 1500);
    }

    // --- theme

    function currentTheme() {
        var set = document.documentElement.getAttribute('data-theme');
        if (set === 'light' || set === 'dark') {
            return set;
        }
        return window.matchMedia && window.matchMedia('(prefers-color-scheme: light)').matches ? 'light' : 'dark';
    }

    function toggleTheme() {
        var next = currentTheme() === 'light' ? 'dark' : 'light';
        document.documentElement.setAttribute('data-theme', next);
        try {
            localStorage.setItem('zico.theme', next);
        } catch (e) {
            // storage blocked: the choice lasts until reload
        }
    }

    // --- footer count

    function updateCount() {
        var shown = document.getElementById('shown');
        if (shown) {
            var n = String(rows().length);
            if (shown.textContent !== n) {
                shown.textContent = n;
            }
        }
    }

    // --- requests of htmx that get no content of the console. A login page, met when the session has expired, reloads
    // the whole page, so that the browser shows it; everything else shows an error in the place of the content. A part
    // of the page may meet the login page each time (the detail pane loads by itself after a reload), so a reload is
    // marked with its time, and a login page met shortly after one shows an error too.

    var RELOAD_KEY = 'zico.reload';
    var RELOAD_PAUSE_MS = 10000;
    var ASK_TIMEOUT_MS = 10000;

    /** A reload was started: whatever the old page still gets does not count. */
    var leaving = false;

    /** The last request for the detail pane, htmx's ctx; null when the pane was closed since. */
    var paneRequest = null;

    function onRequest(e) {
        var ctx = e.detail.ctx;
        if (ctx.target && ctx.target.id === 'detail') {
            paneRequest = ctx;
        }
    }

    /** False when the last reload was less than 10 s ago, or when that cannot be known or marked. */
    function markReload() {
        try {
            var now = Date.now();
            var last = Number(sessionStorage.getItem(RELOAD_KEY));
            if (now >= last && now - last < RELOAD_PAUSE_MS) {
                return false;
            }
            sessionStorage.setItem(RELOAD_KEY, String(now));
            return true;
        } catch (e) {
            return false;
        }
    }

    function onLoginPage(ctx) {
        if (markReload()) {
            leaving = true;
            location.reload();
            return;
        }
        var button = document.createElement('button');
        button.type = 'button';
        button.setAttribute('data-reload', '');
        button.textContent = 'Reload the page';
        showError(ctx, 'Your session has ended. ', button);
    }

    function errorRow(nodes) {
        var row = document.createElement('tr');
        row.className = 'notice';
        var cell = document.createElement('td');
        cell.colSpan = 5;
        cell.className = 'err';
        cell.append.apply(cell, nodes);
        row.appendChild(cell);
        return row;
    }

    /**
     * Shows text, and a button if given, where the content would have gone: in the detail pane, in place of the row
     * "Loading more…", or, when the whole console was asked for, in place of the list's rows, so that the filters
     * stay usable. Requests for the pane may overtake each other: only the last one may write there.
     */
    function showError(ctx, text, button) {
        var target = ctx.target;
        if (!target || !target.isConnected || (target.id === 'detail' && ctx !== paneRequest)) {
            return;
        }
        var nodes = button ? [text, button] : [text];
        if (target.id === 'detail') {
            var pane = document.createElement('div');
            pane.className = 'detail';
            var line = document.createElement('div');
            line.className = 'err detail-err';
            line.append.apply(line, nodes);
            pane.appendChild(line);
            target.replaceChildren(pane);
        } else if (target.matches('tr.more')) {
            target.replaceWith(errorRow(nodes));
        } else {
            var list = document.querySelector('main .list tbody');
            if (list) {
                list.replaceChildren(errorRow(nodes));
            }
        }
    }

    /** Cancelling the event ends the request: nothing is swapped and no URL is pushed. */
    function onResponse(e) {
        if (leaving) {
            e.preventDefault();
            return;
        }
        var ctx = e.detail.ctx;
        var response = ctx.response.raw;
        if (response.headers.has('HX-Redirect') || response.headers.has('HX-Refresh')) {
            return; // htmx follows it
        }
        var ours = response.headers.has('X-Zico');
        if (response.redirected || (response.ok && !ours)) {
            e.preventDefault();
            onLoginPage(ctx);
        } else if (response.status >= 500 || (response.status >= 400 && !ours)) {
            e.preventDefault();
            showError(ctx, 'The server answered ' + response.status + '.');
        }
    }

    /**
     * No answer, or one that broke off. htmx does not follow a redirect to another origin, where a login page may be,
     * and reports it like a server that is gone; so the same URL is asked once more, only for whether it redirects.
     */
    function onRequestError(e) {
        var ctx = e.detail.ctx;
        if (leaving || !ctx || !ctx.request) {
            return; // without a ctx it is no error of a request
        }
        if (ctx.response) {
            if (ctx.text === undefined) {
                showError(ctx, 'No answer from the server.');
            }
            return;
        }
        fetch(ctx.request.action, {
            method: 'HEAD', headers: ctx.request.headers, redirect: 'manual', credentials: 'same-origin',
            signal: AbortSignal.timeout(ASK_TIMEOUT_MS)
        }).then(function (response) {
            return response.type === 'opaqueredirect';
        }, function () {
            return false;
        }).then(function (redirected) {
            if (leaving) {
                return;
            }
            if (redirected) {
                onLoginPage(ctx);
            } else {
                showError(ctx, 'No answer from the server.');
            }
        });
    }

    // --- events

    function isTyping(el) {
        return !!el && (el.tagName === 'INPUT' || el.tagName === 'SELECT' || el.tagName === 'TEXTAREA'
            || el.isContentEditable);
    }

    function onKey(e) {
        if (e.ctrlKey || e.altKey || e.metaKey) {
            return;
        }
        if (e.key === 'Escape') {
            if (isTyping(e.target)) {
                e.target.blur();
            } else if (document.querySelector('details.menu[open]')) {
                closeMenus(null);
            } else {
                closeDetail();
            }
            return;
        }
        if (isTyping(e.target)) {
            return;
        }
        if (e.key === 'j') {
            moveCursor(1);
        } else if (e.key === 'k') {
            moveCursor(-1);
        } else if (e.key === 'Enter' && !(e.target.closest && e.target.closest('a, button, summary'))) {
            openCursor();
        } else if (e.key === '/') {
            var search = document.getElementById('search');
            if (search) {
                e.preventDefault();
                search.focus();
                search.select();
            }
        } else if (e.key === 'e') {
            var errors = document.getElementById('errors-toggle');
            if (errors) {
                errors.click();
            }
        }
    }

    function onClick(e) {
        var target = e.target;
        if (!target.closest) {
            return;
        }
        var row = target.closest('tr[data-sel]');
        if (row) {
            clearCursor();
            row.classList.add('sel');
        }
        if (target.closest('[data-close-detail]')) {
            closeDetail();
        }
        if (target.closest('[data-reload]')) {
            location.reload();
        }
        if (target.closest('#theme-toggle')) {
            toggleTheme();
        }
        var copy = target.closest('[data-copy]');
        if (copy) {
            onCopy(copy);
        }
        onTreeClick(target);
        closeMenus(target.closest('details.menu'));
    }

    function onFormEvent(e) {
        if (e.target.form && e.target.form.matches && e.target.form.matches('form[data-query]')) {
            syncForm(e.target.form);
        }
    }

    function onSubmit(e) {
        if (e.target.matches && e.target.matches('form[data-query]')) {
            submitForm(e.target);
        }
    }

    function onMutation(records) {
        records.forEach(function (record) {
            Array.prototype.forEach.call(record.addedNodes, function (node) {
                if (node.nodeType === 1) {
                    formatTimes(node);
                    applySizes(node);
                    syncForms(node);
                    initTrees(node);
                }
            });
        });
        markSelection();
        updateCount();
    }

    function init() {
        // htmx restores history entries that carry its state; make the first entry one of them
        if (history.state === null) {
            history.replaceState({htmx: true}, '', location.href);
        }
        document.addEventListener('keydown', onKey);
        document.addEventListener('click', onClick);
        document.addEventListener('input', onFormEvent);
        document.addEventListener('input', onTreeInput);
        document.addEventListener('change', onFormEvent);
        document.addEventListener('change', onTreeChange);
        document.addEventListener('keydown', onTreeKey);
        document.addEventListener('submit', onSubmit, true);
        document.addEventListener('htmx:before:request', onRequest);
        document.addEventListener('htmx:before:response', onResponse);
        document.addEventListener('htmx:error', onRequestError);
        new MutationObserver(onMutation).observe(document.body, {childList: true, subtree: true});
        formatTimes(document.body);
        applySizes(document.body);
        syncForms(document.body);
        initTrees(document.body);
        updateCount();
    }

    if (document.readyState === 'loading') {
        document.addEventListener('DOMContentLoaded', init);
    } else {
        init();
    }
})();
