function setQrRole(role) {
  currentRole = role;
  document.getElementById('tabAdmin').className = 'qr-tab' + (role === 'admin' ? ' active' : '');
  document.getElementById('tabGuest').className = 'qr-tab' + (role === 'guest' ? ' active' : '');
  renderQrCode();
}

function refreshQrCode() {
  fetchState(true);
  showToast('Pairing QR signature refreshed.');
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
  if (result) document.getElementById('ipAlertBanner').style.display = 'none';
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
  const card = document.getElementById('pairingCard');
  if (!card) return;
  card.scrollIntoView({ behavior: 'smooth', block: 'center' });
  card.classList.add('card-highlight');
  setTimeout(() => card.classList.remove('card-highlight'), 2400);
}
