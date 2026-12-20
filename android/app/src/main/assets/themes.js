(function () {
  const themes = ['turquoise', 'ocean', 'orchid', 'ruby', 'mandarin', 'mint'];

  function applyTheme(theme) {
    const selected = themes.includes(theme) ? theme : 'turquoise';
    document.documentElement.dataset.theme = selected;
    localStorage.setItem('pulse_theme', selected);

    document.querySelectorAll('.theme-option').forEach(button => {
      const active = button.dataset.themeChoice === selected;
      button.classList.toggle('active', active);
      button.setAttribute('aria-pressed', String(active));
    });
  }

  window.PULSE_THEMES = {
    list: themes,
    current: () => localStorage.getItem('pulse_theme') || 'turquoise',
    set: applyTheme
  };

  applyTheme(window.PULSE_THEMES.current());
  document.addEventListener('DOMContentLoaded', () => {
    applyTheme(window.PULSE_THEMES.current());
  });
})();
