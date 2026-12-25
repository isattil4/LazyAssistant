function setQrRole(role) {
  currentRole = role;
  const tabAdmin = document.getElementById('tabAdmin');
  const tabGuest = document.getElementById('tabGuest');
  const qrPanel = document.getElementById('qrPanel');
  const isAdmin = role === 'admin';
  if (tabAdmin) {
    tabAdmin.className = 'qr-tab' + (isAdmin ? ' active' : '');
    tabAdmin.setAttribute('aria-selected', isAdmin ? 'true' : 'false');
    tabAdmin.setAttribute('tabindex', isAdmin ? '0' : '-1');
  }
  if (tabGuest) {
    tabGuest.className = 'qr-tab' + (!isAdmin ? ' active' : '');
    tabGuest.setAttribute('aria-selected', !isAdmin ? 'true' : 'false');
    tabGuest.setAttribute('tabindex', !isAdmin ? '0' : '-1');
  }
  if (qrPanel) {
    qrPanel.setAttribute('aria-labelledby', isAdmin ? 'tabAdmin' : 'tabGuest');
  }
  renderQrCode();
}

function refreshQrCode() {
  fetchState(true);
  showToast('Pairing QR signature refreshed.');
}

function setActiveQuickNav(targetId) {
  document.querySelectorAll('.quick-nav-link').forEach(btn => {
    const active = btn.getAttribute('data-jump-target') === targetId;
    btn.classList.toggle('active', active);
    if (active) {
      btn.setAttribute('aria-current', 'location');
    } else {
      btn.removeAttribute('aria-current');
    }
  });
}

function jumpToSection(targetId) {
  const el = document.getElementById(targetId);
  if (!el) return;
  if (targetId === 'logsCard') {
    const details = document.getElementById('logsCardDetails');
    if (details && !details.open) {
      details.open = true;
    }
  }
  setActiveQuickNav(targetId);
  el.scrollIntoView({ behavior: 'smooth', block: 'start' });
  el.classList.add('card-highlight');
  setTimeout(() => el.classList.remove('card-highlight'), 2000);
}

function setThemePreference(pref, persist = true) {
  const normalized = (pref === 'light' || pref === 'system') ? pref : 'dark';
  document.documentElement.setAttribute('data-theme', normalized);
  const colorMeta = document.querySelector('meta[name="color-scheme"]');
  if (colorMeta) {
    colorMeta.setAttribute('content', normalized === 'light' ? 'light' : (normalized === 'dark' ? 'dark' : 'dark light'));
  }
  document.querySelectorAll('.theme-btn').forEach(btn => {
    const active = btn.getAttribute('data-theme-choice') === normalized;
    btn.classList.toggle('active', active);
    btn.setAttribute('aria-pressed', active ? 'true' : 'false');
  });
  if (persist) {
    try { localStorage.setItem('lazy_assistant_theme', normalized); } catch (_) {}
  }
}

function initThemePreference() {
  let saved = 'dark';
  try {
    saved = localStorage.getItem('lazy_assistant_theme') || 'dark';
  } catch (_) {}
  setThemePreference(saved, false);
}

async function rotateToken() {
  const ok = await showConfirmModal({
    title: 'Rotate Master Auth Token',
    message: 'Rotating the master token invalidates old QR codes. Paired devices keep working, while new setups must scan the updated QR code.',
    confirmText: 'Rotate Token',
    danger: true
  });
  if (!ok) return;
  const result = await postJsonAction('/api/web/token/rotate', null, 'Failed to rotate auth token.');
  if (result) {
    secretRevealed.token = false;
    const tokenInp = document.getElementById('tokenInput');
    if (tokenInp) {
      tokenInp.value = '';
      tokenInp.type = 'password';
      tokenInp.placeholder = '•••••••••••••••• (click Reveal)';
    }
    const revBtn = document.getElementById('btnRevealToken');
    if (revBtn) revBtn.textContent = 'Reveal';
    fetchState(true);
    showToast('Master Auth Token rotated.');
  }
}

async function randomizePin() {
  const result = await postJsonAction('/api/web/pin/randomize', null, 'Failed to randomize Admin pairing code.');
  if (result) {
    fetchState();
    showToast('Admin pairing code randomized.');
  }
}

async function applyAdapter() {
  const ip = document.getElementById('adapterSelect').value;
  if (!ip) {
    showToast('No physical network adapter selected.', true);
    return;
  }
  const result = await postJsonAction('/api/web/adapter', { ip }, 'Failed to apply network adapter.');
  if (result) {
    fetchState(true);
    showToast(`Active adapter set to ${ip}.`);
  }
}

async function dismissIpAlert() {
  const result = await postJsonAction('/api/web/dismiss-ip-alert', null, 'Failed to dismiss IP alert.');
  if (result) setElementVisible(document.getElementById('ipAlertBanner'), false);
}

async function revokeClient(devId, devName) {
  const label = devName || devId;
  const ok = await showConfirmModal({
    title: 'Revoke Device Access',
    message: `Revoke access for "${label}"? It will need to re-pair using the Admin code or QR code.`,
    confirmText: 'Revoke Access',
    danger: true
  });
  if (!ok) return;
  const result = await postJsonAction('/api/web/clients/revoke', { device_id: devId }, 'Failed to revoke device.', true);
  if (result) {
    await fetchState();
    showToast('Device access revoked.');
  }
}

async function changeClientRole(devId, newRole, prevRole, selectEl) {
  if (newRole === prevRole) return;
  if (newRole === 'admin') {
    const ok = await showConfirmModal({
      title: 'Grant Admin Privileges',
      message: 'Promote this device to Admin? Admin devices can control PC power timers, revoke clients, and check updates.',
      confirmText: 'Make Admin',
      danger: false
    });
    if (!ok) {
      if (selectEl) selectEl.value = prevRole;
      return;
    }
  }
  if (selectEl) selectEl.disabled = true;
  try {
    const result = await postJsonAction('/api/web/clients/role', { device_id: devId, role: newRole }, 'Failed to update device role.', true);
    if (result) {
      showToast(`Device role updated to ${newRole === 'admin' ? 'Admin' : 'Guest'}.`);
      await fetchState();
    } else if (selectEl) {
      selectEl.value = prevRole;
    }
  } finally {
    if (selectEl) selectEl.disabled = false;
  }
}

async function renameClientPrompt(devId, currentName) {
  const nextName = await showConfirmModal({
    title: 'Rename Paired Device',
    message: 'Set a custom display label for this device on the dashboard:',
    confirmText: 'Save Name',
    inputMode: true,
    inputValue: currentName || '',
    inputPlaceholder: 'e.g. Living Room Phone'
  });
  if (!nextName || nextName === currentName) return;
  const result = await postJsonAction('/api/web/clients/rename', { device_id: devId, name: nextName }, 'Failed to rename device.', true);
  if (result) {
    showToast('Device renamed.');
    await fetchState();
  }
}

async function toggleGuestVlcOnly() {
  const btn = document.getElementById('btnToggleGuestPolicy');
  const nextVal = !(currentState && currentState.guest_vlc_only);
  if (btn) btn.disabled = true;
  try {
    const result = await postJsonAction('/api/web/security/guest-policy', { guest_vlc_only: nextVal }, 'Failed to update guest permissions.', true);
    if (result) {
      showToast(nextVal ? 'Guests restricted to VLC playback only.' : 'Guests can now use audio, brightness & media keys.');
      await fetchState();
    }
  } finally {
    if (btn) btn.disabled = false;
  }
}

function highlightPairingCardFromHash() {
  if (window.location.hash !== '#pairing') return;
  jumpToSection('pairingCard');
}

function formatRelativeSeen(tsSeconds) {
  const ts = Number(tsSeconds || 0);
  if (!ts || ts <= 0) return '';
  const diffSec = Math.max(0, Math.floor(Date.now() / 1000 - ts));
  if (diffSec < 45) return 'Just now';
  if (diffSec < 3600) return `${Math.floor(diffSec / 60)}m ago`;
  if (diffSec < 86400) return `${Math.floor(diffSec / 3600)}h ago`;
  return `${Math.floor(diffSec / 86400)}d ago`;
}

function renderClients(clients) {
  const tbody = document.getElementById('devicesTableBody');
  const revokeGuestsBtn = document.getElementById('btnRevokeAllGuests');
  const clientList = clients || [];
  const guestCount = clientList.filter(c => c && c.role !== 'admin').length;
  if (revokeGuestsBtn) {
    revokeGuestsBtn.textContent = guestCount > 0 ? `Revoke All Guests (${guestCount})` : 'Revoke All Guests';
    setElementVisible(revokeGuestsBtn, guestCount > 0);
  }
  if (!tbody) return;
  const clientsSig = clientList.length === 0
    ? 'empty'
    : clientList.map(c => `${c.device_id || ''}|${c.name || ''}|${c.role || ''}|${c.last_ip || ''}|${c.is_active ? 1 : 0}|${Math.floor((Number(c.last_seen) || 0) / 30)}`).join(';');
  if (tbody.dataset.clientsSig === clientsSig) return;
  tbody.dataset.clientsSig = clientsSig;
  tbody.innerHTML = '';
  if (clientList.length === 0) {
    const tr = document.createElement('tr');
    const td = document.createElement('td');
    td.colSpan = 5;
    td.className = 'table-empty-cell';
    td.textContent = 'No devices paired yet.';
    tr.appendChild(td);
    tbody.appendChild(tr);
    return;
  }

  clientList.forEach(c => {
    const tr = document.createElement('tr');
    const displayName = c.name || c.device_id || 'Device';

    const tdName = document.createElement('td');
    tdName.setAttribute('data-label', 'Device');
    const nameWrap = document.createElement('div');
    nameWrap.className = 'device-name-wrap';
    const strong = document.createElement('strong');
    strong.textContent = displayName;
    const renameBtn = document.createElement('button');
    renameBtn.type = 'button';
    renameBtn.className = 'btn-ghost-xs';
    renameBtn.textContent = 'Rename';
    renameBtn.title = `Rename ${displayName}`;
    renameBtn.setAttribute('aria-label', `Rename ${displayName}`);
    renameBtn.addEventListener('click', () => renameClientPrompt(c.device_id, displayName));
    nameWrap.append(strong, renameBtn);
    tdName.appendChild(nameWrap);

    const tdRole = document.createElement('td');
    tdRole.setAttribute('data-label', 'Role');
    const roleSelect = document.createElement('select');
    const normalizedRole = c.role === 'admin' ? 'admin' : 'guest';
    roleSelect.className = 'role-select ' + (normalizedRole === 'admin' ? 'role-admin' : 'role-guest');
    roleSelect.setAttribute('aria-label', `Role for ${displayName}`);
    const optAdmin = document.createElement('option');
    optAdmin.value = 'admin';
    optAdmin.textContent = 'Admin';
    const optGuest = document.createElement('option');
    optGuest.value = 'guest';
    optGuest.textContent = 'Guest';
    roleSelect.append(optAdmin, optGuest);
    roleSelect.value = normalizedRole;
    roleSelect.addEventListener('change', () => changeClientRole(c.device_id, roleSelect.value, normalizedRole, roleSelect));
    tdRole.appendChild(roleSelect);

    const tdIp = document.createElement('td');
    tdIp.setAttribute('data-label', 'IP Address');
    const ipSpan = document.createElement('span');
    ipSpan.className = 'mono';
    ipSpan.textContent = c.last_ip || '-';
    tdIp.appendChild(ipSpan);

    const tdStatus = document.createElement('td');
    tdStatus.setAttribute('data-label', 'Status');
    const stSpan = document.createElement('span');
    const relSeen = formatRelativeSeen(c.last_seen);
    stSpan.className = c.is_active ? 'text-success' : 'text-muted';
    stSpan.textContent = c.is_active ? '\u25CF Active' : (relSeen ? `Idle • ${relSeen}` : 'Idle');
    const tipParts = [];
    if (c.last_seen) tipParts.push(`Last seen: ${new Date(c.last_seen * 1000).toLocaleString()}`);
    if (c.paired_at) tipParts.push(`Paired: ${new Date(c.paired_at * 1000).toLocaleString()}`);
    if (tipParts.length) tdStatus.title = tipParts.join('\n');
    tdStatus.appendChild(stSpan);

    const tdAction = document.createElement('td');
    tdAction.setAttribute('data-label', 'Action');
    const btn = document.createElement('button');
    btn.type = 'button';
    btn.className = 'btn btn-danger btn-sm';
    btn.textContent = 'Revoke';
    btn.setAttribute('aria-label', `Revoke access for ${displayName}`);
    btn.addEventListener('click', () => revokeClient(c.device_id, c.name));
    tdAction.appendChild(btn);

    tr.append(tdName, tdRole, tdIp, tdStatus, tdAction);
    tbody.appendChild(tr);
  });
}

