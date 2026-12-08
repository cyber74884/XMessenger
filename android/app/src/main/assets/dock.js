const PAGES = [
  { href: 'home.html', label: 'Чаты', icon: '<path d="M21 11.5a8.5 8.5 0 0 1-8.5 8.5 8.4 8.4 0 0 1-4-.9L3 21l1.9-5.5A8.5 8.5 0 1 1 21 11.5Z"/>' },
  { href: 'contacts.html', label: 'Контакты', icon: '<circle cx="9" cy="8" r="4"/><path d="M2 21v-2a7 7 0 0 1 14 0v2M19 8v6m-3-3h6"/>' },
  { href: 'settings.html', label: 'Настройки', icon: '<path d="M12 8a4 4 0 1 0 0 8 4 4 0 0 0 0-8Z"/><path d="m19.4 15 .1.1 1.4 1.1-1.4 2.4-1.7-.7a8 8 0 0 1-1.5.9l-.3 1.8h-2.8l-.3-1.8a8 8 0 0 1-1.5-.9l-1.7.7-1.4-2.4 1.4-1.1a8 8 0 0 1 0-1.8l-1.4-1.1 1.4-2.4 1.7.7a8 8 0 0 1 1.5-.9l.3-1.8h2.8l.3 1.8a8 8 0 0 1 1.5.9l1.7-.7 1.4 2.4-1.4 1.1a8 8 0 0 1 0 1.8Z"/>' },
  { href: 'profile.html', label: 'Профиль', avatar: true }
];

const current = PAGES.findIndex(p =>
  location.pathname.endsWith(p.href)
);

function avatarHTML() {
  const name = window.Android
    ? Android.getCurrentUsername()
    : '';

  const letter = name ? name.charAt(0).toUpperCase() : '?';

  return '<i class="nav-ava">' + letter + '</i>';
}

document.querySelectorAll('.dock').forEach(d => d.remove());

const dock = document.createElement('nav');
dock.className = 'dock';

PAGES.forEach((p, index) => {
  const a = document.createElement('a');
  a.className = 'tab' + (index === current ? ' active' : '');
  a.href = p.href;

  if (p.avatar) {
    a.innerHTML = avatarHTML() + '<span>' + p.label + '</span>';
  } else {
    a.innerHTML =
      '<svg viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round">' +
      p.icon +
      '</svg><span>' + p.label + '</span>';
  }

  dock.appendChild(a);
});

document.body.appendChild(dock);

// Меню аккаунтов по нажатию на профиль
const profileTab = dock.querySelector('.tab:last-child');
let accountPressTimer = null;
let accountLongPressed = false;

profileTab.addEventListener('pointerdown', () => {
  accountLongPressed = false;
  accountPressTimer = setTimeout(() => {
    accountLongPressed = true;
    if (typeof openAccountsMenu === 'function') {
      openAccountsMenu();
    }
  }, 500);
});

['pointerup', 'pointerleave', 'pointercancel'].forEach(eventName => {
  profileTab.addEventListener(eventName, () => {
    clearTimeout(accountPressTimer);
  });
});

profileTab.addEventListener('click', event => {
  if (accountLongPressed || current === 3) {
    event.preventDefault();
    accountLongPressed = false;
    if (typeof openAccountsMenu === 'function') {
      openAccountsMenu();
    }
  }
});


// Свайпы между разделами
let touchStartX = 0;
let touchStartY = 0;

document.addEventListener('touchstart', e => {
  if (e.target.closest('input, textarea, button, a, [contenteditable="true"]')) {
    touchStartX = 0;
    return;
  }

  touchStartX = e.changedTouches[0].screenX;
  touchStartY = e.changedTouches[0].screenY;
}, { passive: true });

document.addEventListener('touchend', e => {
  if (!touchStartX) return;

  const diffX = e.changedTouches[0].screenX - touchStartX;
  const diffY = e.changedTouches[0].screenY - touchStartY;

  if (Math.abs(diffX) < 80 ||
      Math.abs(diffX) < Math.abs(diffY) * 1.3) {
    return;
  }

  let next = current;

  if (diffX < 0) next++;
  else next--;

  if (next >= 0 && next < PAGES.length) {
    location.href = PAGES[next].href;
  }
}, { passive: true });
