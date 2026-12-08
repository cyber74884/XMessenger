function openAccountsMenu() {
  if (document.getElementById('accounts-overlay')) return;

  let accounts = [];

  try {
    accounts = JSON.parse(Android.getAccounts() || '[]');
  } catch (e) {}

  const current = Android.getCurrentUsername();

  const overlay = document.createElement('div');
  overlay.id = 'accounts-overlay';

  overlay.innerHTML = `
    <div class="accounts-panel">
      <div class="accounts-title">Аккаунты</div>
      <div id="accounts-list"></div>
      <button id="add-account">＋ Добавить аккаунт</button>
      <button id="close-accounts">Закрыть</button>
    </div>
  `;

  document.body.appendChild(overlay);

  const list = overlay.querySelector('#accounts-list');

  accounts.forEach(account => {
    const username = account.username || '';
    const item = document.createElement('button');
    item.className = 'account-item';

    const avatar = document.createElement('span');
    avatar.className = 'account-avatar';
    avatar.textContent = username.charAt(0).toUpperCase() || '?';

    const name = document.createElement('span');
    name.textContent = username;

    const status = document.createElement('span');
    status.textContent = username === current ? '✓' : '';

    item.append(avatar, name, status);

    item.addEventListener('click', () => {
      if (username !== current) {
        Android.switchAccount(username);
      }
      overlay.remove();
    });

    list.appendChild(item);
  });

  overlay.querySelector('#add-account').onclick = () => {
    overlay.remove();
    Android.addAccount();
  };

  overlay.querySelector('#close-accounts').onclick = () => overlay.remove();

  overlay.addEventListener('click', e => {
    if (e.target === overlay) overlay.remove();
  });
}
