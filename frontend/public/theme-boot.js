// Sets the saved theme before anything paints, so the splash and the app start in the same colours.
// A separate file because the server's content security policy allows no inline scripts.
(function () {
  try {
    var saved = localStorage.getItem('jobradar.theme');
    var theme =
      saved === 'light' || saved === 'dark'
        ? saved
        : window.matchMedia('(prefers-color-scheme: light)').matches
          ? 'light'
          : 'dark';
    document.documentElement.dataset.theme = theme;
  } catch (e) {
    // Storage can be blocked; the media query in the splash styles still covers that case.
  }
})();
