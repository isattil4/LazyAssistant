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
    fetchState(true);
    showToast('Master Auth Token rotated.');
  }
}

async function randomizePin() {
  const result = await postJsonAction('/api/web/pin/randomize', null, 'Failed to randomize pairing PIN.');
  if (result) {
    fetchState();
    showToast('Admin pairing PIN randomized.');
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
    message: `Revoke access for "${label}"? It will need to re-pair using PIN or QR code.`,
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
