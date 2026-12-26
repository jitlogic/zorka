/* Applies the stored theme before the first paint; without one the CSS follows prefers-color-scheme. */
(function () {
    try {
        var theme = localStorage.getItem('zico.theme');
        if (theme === 'light' || theme === 'dark') {
            document.documentElement.setAttribute('data-theme', theme);
        }
    } catch (e) {
        // storage blocked: keep the browser's preference
    }
})();
