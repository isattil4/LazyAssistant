const csrfMeta = document.querySelector('meta[name="csrf-token"]');
let csrfToken = csrfMeta ? csrfMeta.getAttribute('content') || '' : '';
let currentRole = 'admin';
let currentState = null;
let qrInstance = null;
const secretRevealed = { pin: false, token: false, vlc: false };
let pollTimer = null;
let pollIntervalMs = 10000;
let webEventSource = null;
let sseConnectionState = 'connecting';
let syncScheduled = false;
let activePowerTimer = null;
let powerCountdownInterval = null;
let lastLogsLines = [];

function showConfirmModal({
  title = 'Confirm Action',
  message = '',
  confirmText = 'Confirm',
  danger = false,
  inputMode = false,
  inputValue = '',
  inputPlaceholder = ''
} = {}) {
  return new Promise(resolve => {
    const backdrop = document.getElementById('confirmModal');
    const titleEl = document.getElementById('modalTitle');
    const msgEl = document.getElementById('modalMessage');
    const inputWrap = document.getElementById('modalInputWrap');
    const inputEl = document.getElementById('modalInput');
    const cancelBtn = document.getElementById('modalCancelBtn');
    const confirmBtn = document.getElementById('modalConfirmBtn');
    if (!backdrop || !cancelBtn || !confirmBtn) {
      resolve(inputMode ? null : false);
      return;
    }

    if (titleEl) titleEl.textContent = title;
    if (msgEl) {
      msgEl.textContent = message;
      msgEl.style.display = message ? 'block' : 'none';
    }
    if (inputWrap && inputEl) {
      inputWrap.style.display = inputMode ? 'block' : 'none';
      inputEl.value = inputValue || '';
      inputEl.placeholder = inputPlaceholder || '';
    }
    confirmBtn.textContent = confirmText;
    confirmBtn.className = 'btn btn-sm ' + (danger ? 'btn-danger' : 'btn-primary');

    const cleanup = result => {
      backdrop.classList.remove('open');
      cancelBtn.removeEventListener('click', onCancel);
      confirmBtn.removeEventListener('click', onConfirm);
      backdrop.removeEventListener('click', onBackdrop);
      document.removeEventListener('keydown', onKeyDown);
      if (inputEl) inputEl.removeEventListener('keydown', onInputKey);
      resolve(result);
    };

    const onCancel = () => cleanup(inputMode ? null : false);
    const onConfirm = () => {
      if (inputMode && inputEl) {
        cleanup(inputEl.value.trim());
      } else {
        cleanup(true);
      }
    };
    const onBackdrop = ev => {
      if (ev.target === backdrop) onCancel();
    };
    const onKeyDown = ev => {
      if (ev.key === 'Escape') onCancel();
    };
    const onInputKey = ev => {
      if (ev.key === 'Enter') {
        ev.preventDefault();
        onConfirm();
      }
    };

    cancelBtn.addEventListener('click', onCancel);
    confirmBtn.addEventListener('click', onConfirm);
    backdrop.addEventListener('click', onBackdrop);
    document.addEventListener('keydown', onKeyDown);
    if (inputEl) inputEl.addEventListener('keydown', onInputKey);

    backdrop.classList.add('open');
    setTimeout(() => {
      if (inputMode && inputEl) {
        inputEl.focus();
        inputEl.select();
      } else {
        confirmBtn.focus();
      }
    }, 20);
  });
}

function setSseStatus(state) {
  sseConnectionState = state;
  const pill = document.getElementById('sseStatusPill');
  const text = document.getElementById('sseStatusText');
  if (pill) {
    pill.className = 'pill status-pill' + (
      state === 'reconnecting' ? ' is-reconnecting' : (state === 'offline' ? ' is-offline' : '')
    );
  }
  if (text) {
    text.textContent = state === 'live'
      ? 'Live • Listening'
      : (state === 'reconnecting' ? 'Reconnecting…' : (state === 'offline' ? 'Offline' : 'Connecting…'));
  }
  const desiredPollMs = state === 'live' ? 60000 : 10000;
  if (pollIntervalMs !== desiredPollMs) {
    pollIntervalMs = desiredPollMs;
    startPolling();
  }
}

function copyTextWithFallback(text, label) {
  if (!text) {
    showToast(`No ${label} available to copy.`, true);
    return;
  }
  if (navigator.clipboard && navigator.clipboard.writeText) {
    navigator.clipboard.writeText(text)
      .then(() => showToast(`${label} copied to clipboard.`))
      .catch(() => legacyCopyText(text, label));
  } else {
    legacyCopyText(text, label);
  }
}

function legacyCopyText(text, label) {
  const ta = document.createElement('textarea');
  ta.value = text;
  ta.style.position = 'fixed';
  ta.style.opacity = '0';
  document.body.appendChild(ta);
  ta.select();
  try {
    document.execCommand('copy');
    showToast(`${label} copied to clipboard.`);
  } catch (_) {
    showToast(`Failed to copy ${label}.`, true);
  } finally {
    ta.remove();
  }
}

function copyFieldValue(inputId, label) {
  const inp = document.getElementById(inputId);
  copyTextWithFallback(inp ? inp.value : '', label);
}

function copyManualPairingField(kind) {
  if (!currentState) {
    showToast('Connection details not loaded yet.', true);
    return;
  }
  if (kind === 'host') copyTextWithFallback(currentState.active_ip || '', 'Host IP');
  if (kind === 'port') copyTextWithFallback(String(currentState.port || ''), 'Server Port');
}

function csrfHeaders(extra = {}) {
  return Object.assign({ 'X-CSRF-Token': csrfToken }, extra);
}

async function fetchWithCsrfRetry(url, options = {}) {
  const { headers: extraHeaders = {}, ...rest } = options;
  let res = await fetch(url, { ...rest, headers: csrfHeaders(extraHeaders) });
  if (res.status === 403) {
    try {
      const stateRes = await fetch('/api/web/state', { cache: 'no-store' });
      if (stateRes.ok) {
        const stateData = await stateRes.json().catch(() => null);
        if (stateData && stateData.csrf_token && stateData.csrf_token !== csrfToken) {
          csrfToken = stateData.csrf_token;
          res = await fetch(url, { ...rest, headers: csrfHeaders(extraHeaders) });
        }
      }
    } catch (_) {}
  }
  return res;
}

async function postJsonAction(url, bodyObj, fallbackError, reloadOnCsrf = false) {
  try {
    const opts = { method: 'POST' };
    if (bodyObj !== undefined && bodyObj !== null) {
      opts.headers = { 'Content-Type': 'application/json' };
      opts.body = JSON.stringify(bodyObj);
    }
    const res = await fetchWithCsrfRetry(url, opts);
    const result = await res.json().catch(() => ({}));
    if (!res.ok) {
      const errMsg = (result && result.error) || fallbackError;
      if (reloadOnCsrf && res.status === 403 && String(errMsg).toLowerCase().includes('csrf')) {
        showToast('Dashboard session expired — reloading...', true);
        setTimeout(() => window.location.reload(), 800);
        return null;
      }
      showToast(errMsg, true);
      return null;
    }
    return result;
  } catch (e) {
    showToast('Request failed: ' + e, true);
    return null;
  }
}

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

async function fetchState(forceQr = false) {
  if (document.hidden && !forceQr) return;
  try {
    const url = forceQr ? '/api/web/state?refresh_qr=1' : '/api/web/state';
    const res = await fetch(url, { cache: 'no-store' });
    if (!res.ok) return;
    const data = await res.json();
    if (data && data.csrf_token) csrfToken = data.csrf_token;

    const prevIp = currentState ? currentState.active_ip : null;
    const prevPrefix = currentState ? currentState.subnet_prefix : null;
    const prevToken = currentState ? currentState.auth_token : null;
    const prevAdminQr = currentState ? currentState.admin_qr : null;
    const prevVlcPort = (currentState && currentState.vlc) ? currentState.vlc.port : null;
    const currentVlcPort = data.vlc ? data.vlc.port : null;
    currentState = data;

    document.getElementById('headerSubtitle').textContent = `${data.hostname} (${data.os.toUpperCase()}) • v${data.server_version} • Port ${data.port}`;
    document.getElementById('chipHost').textContent = `${data.active_ip || '0.0.0.0'}/${data.subnet_prefix || 24}`;
    document.getElementById('chipPort').textContent = data.port;
    const metricEndpoint = document.getElementById('metricEndpoint');
    if (metricEndpoint) metricEndpoint.textContent = `${data.active_ip || '0.0.0.0'}:${data.port}`;
    document.getElementById('activeDeviceCount').textContent = data.active_clients_count || 0;

    document.getElementById('pinInput').value = data.admin_pin || '';
    document.getElementById('tokenInput').value = data.auth_token || '';
    renderManualPairingDetails(data);

    const vlcPwdEl = document.getElementById('vlcPasswordInput');
    if (!secretRevealed.vlc && vlcPwdEl && document.activeElement !== vlcPwdEl && data.vlc && data.vlc.password !== undefined) {
      vlcPwdEl.value = data.vlc.password;
    }

    const ipBanner = document.getElementById('ipAlertBanner');
    if (data.ip_changed) {
      document.getElementById('ipAlertText').textContent = `Host IP shifted to ${data.new_ip}. Dynamic configuration updated.`;
      ipBanner.style.display = 'flex';
    } else {
      ipBanner.style.display = 'none';
    }

    renderVlcSection(data.vlc);
    renderVlcEndActionBanner(data.vlc_end_action);
    updatePowerTimerBanner(data.scheduled_power);
    renderUpdateSection(data.updates);
    renderAutostartSection(data.autostart);
    renderGuestPolicySection(data.guest_vlc_only);
    const vlcPortEl = document.getElementById('vlcPortInput');
    if (vlcPortEl && document.activeElement !== vlcPortEl) {
      vlcPortEl.value = data.vlc.port;
    }
    renderAdapterOptions(data.adapters, data.active_ip);

    if (forceQr || !qrInstance || prevIp !== data.active_ip || prevPrefix !== data.subnet_prefix || prevToken !== data.auth_token || prevAdminQr !== data.admin_qr || prevVlcPort !== currentVlcPort) {
      renderQrCode();
    }

    renderClients(data.clients);
    renderAllowedMediaFolders(data.vlc_media_folders || []);
  } catch (err) {
    console.error('State polling error:', err);
  }
}

async function checkForUpdatesNow() {
  const btn = document.getElementById('btnCheckUpdates');
  const orig = btn ? btn.textContent : 'Check for Updates';
  if (btn) {
    btn.disabled = true;
    btn.textContent = 'Checking...';
  }
  try {
    const result = await postJsonAction('/api/web/updates/check', {}, 'Failed to check for updates.');
    if (result && result.updates) {
      renderUpdateSection(result.updates);
      const st = result.updates.status;
      if (st === 'update_available') {
        showToast(`New version v${result.updates.available_update.version} available!`);
      } else if (st === 'up_to_date') {
        showToast('Companion server is up to date.');
      } else if (st === 'unconfigured') {
        showToast('Set a release manifest URL and Ed25519 key first.', true);
      } else if (result.updates.error) {
        showToast(result.updates.error, true);
      }
    }
  } finally {
    if (btn) {
      btn.disabled = false;
      btn.textContent = orig;
    }
  }
}

async function saveUpdateConfig() {
  const channel = document.getElementById('updateChannelSelect')?.value || 'stable';
  const policy = document.getElementById('updatePolicySelect')?.value || 'notify';
  const manifestUrl = document.getElementById('updateManifestUrlInput')?.value?.trim();
  const publicKey = document.getElementById('updatePublicKeyInput')?.value?.trim();
  const payload = { channel, policy };
  if (manifestUrl !== undefined) payload.manifest_url = manifestUrl;
  if (publicKey !== undefined) payload.public_key = publicKey;
  const result = await postJsonAction('/api/web/updates/config', payload, 'Failed to save update settings.');
  if (result && result.updates) {
    renderUpdateSection(result.updates);
    showToast('Update preferences saved.');
  }
}

function scheduleStateSync() {
  if (syncScheduled || document.hidden) return;
  syncScheduled = true;
  requestAnimationFrame(() => {
    syncScheduled = false;
    fetchState();
  });
}

function togglePinVisibility() {
  toggleSecretVisibility('pinInput', 'btnRevealPin', 'pin');
}

function toggleTokenVisibility() {
  toggleSecretVisibility('tokenInput', 'btnRevealToken', 'token');
}

function toggleVlcPasswordVisibility() {
  toggleSecretVisibility('vlcPasswordInput', 'btnRevealVlc', 'vlc');
}

function copyVlcPassword() {
  copyFieldValue('vlcPasswordInput', 'VLC password');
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

async function autoconfigVlc() {
  const btn = document.getElementById('btnAutoconfigVlc');
  const originalText = btn.textContent;
  btn.disabled = true;
  btn.textContent = 'Configuring...';
  try {
    const port = parseInt(document.getElementById('vlcPortInput').value, 10) || 8080;
    const result = await postJsonAction('/api/web/vlc/autoconfig', { port }, 'Failed to auto-configure VLC.');
    if (result) {
      const alertDiv = document.getElementById('vlcAutoconfigAlert');
      alertDiv.style.display = 'block';
      alertDiv.textContent = result.message || 'VLC successfully configured!';
      const pwdInp = document.getElementById('vlcPasswordInput');
      pwdInp.value = result.password;
      pwdInp.type = 'text';
      secretRevealed.vlc = true;
      const revBtn = document.getElementById('btnRevealVlc');
      if (revBtn) revBtn.textContent = 'Hide';
      fetchState();
      showToast('VLC HTTP configured automatically.');
    }
  } finally {
    btn.disabled = false;
    btn.textContent = originalText;
  }
}

async function saveVlcConfig() {
  const port = parseInt(document.getElementById('vlcPortInput').value, 10) || 8080;
  const pwd = document.getElementById('vlcPasswordInput').value;
  const result = await postJsonAction('/api/web/vlc/config', { port, password: pwd }, 'Failed to save VLC settings.');
  if (result) {
    showToast('VLC settings saved.');
    fetchState(true);
  }
}

async function skipVlcSetup() {
  const result = await postJsonAction('/api/web/vlc/skip', null, 'Failed to skip VLC setup.');
  if (result) {
    document.getElementById('vlcAlertBanner').style.display = 'none';
    fetchState();
    showToast('VLC setup skipped.');
  }
}

async function dismissIpAlert() {
  const result = await postJsonAction('/api/web/dismiss-ip-alert', null, 'Failed to dismiss IP alert.');
  if (result) document.getElementById('ipAlertBanner').style.display = 'none';
}

function showShutdownCompletedScreen() {
  document.body.textContent = '';
  const wrap = document.createElement('div');
  wrap.style.cssText = 'display:flex;align-items:center;justify-content:center;height:100vh;background:#060b14;color:#f8fafc;font-family:sans-serif;text-align:center;padding:24px;';
  const box = document.createElement('div');
  const h2 = document.createElement('h2');
  h2.style.marginBottom = '8px';
  h2.textContent = 'Server shut down safely';
  const p = document.createElement('p');
  p.style.cssText = 'color:#94a3b8;font-size:14px;';
  p.textContent = 'You may close this browser tab.';
  box.append(h2, p);
  wrap.appendChild(box);
  document.body.appendChild(wrap);
}

async function shutdownServer() {
  const ok = await showConfirmModal({
    title: 'Shut Down PC Companion Server',
    message: 'Mobile devices will disconnect until the Lazy Assistant PC server is started again.',
    confirmText: 'Shut Down',
    danger: true
  });
  if (!ok) return;
  await fetchWithCsrfRetry('/api/web/shutdown', { method: 'POST' });
  setSseStatus('offline');
  if (webEventSource) {
    try { webEventSource.close(); } catch (_) {}
    webEventSource = null;
  }
  showShutdownCompletedScreen();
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

async function installUpdateNow() {
  const avail = currentState && currentState.updates && currentState.updates.available_update;
  const ver = (avail && avail.version) ? `v${avail.version}` : 'this update';
  const ok = await showConfirmModal({
    title: `Install Companion ${ver}`,
    message: `Download, verify SHA-256 signature, and launch the Windows installer for ${ver}? The companion server will close briefly during installation.`,
    confirmText: 'Download & Install',
    danger: false
  });
  if (!ok) return;
  const btn = document.getElementById('btnInstallUpdate');
  if (btn) {
    btn.disabled = true;
    btn.textContent = 'Installing...';
  }
  const result = await postJsonAction('/api/web/updates/install', {}, 'Failed to install update.');
  if (result && result.status === 'installing') {
    showToast(`Verified installer launched for v${result.version}.`);
    setSseStatus('offline');
    if (webEventSource) {
      try { webEventSource.close(); } catch (_) {}
      webEventSource = null;
    }
  } else if (btn) {
    btn.disabled = false;
    btn.textContent = '1-Click Install';
  }
}

async function focusHttpVlc() {
  const result = await postJsonAction('/api/web/vlc/focus-http', {}, 'Could not focus HTTP VLC window.');
  if (result) {
    showToast(result.focused ? 'Brought HTTP VLC window to front.' : 'VLC window focus requested.');
  }
}

async function closeExtraVlcWindows() {
  const ok = await showConfirmModal({
    title: 'Close Extra VLC Windows',
    message: 'Close duplicate VLC windows while keeping the active HTTP-controlled VLC window open?',
    confirmText: 'Close Extra Windows',
    danger: true
  });
  if (!ok) return;
  const result = await postJsonAction('/api/web/vlc/close-extra', {}, 'Could not close extra VLC windows.');
  if (result) {
    const count = (result.closed_pids || []).length;
    showToast(count > 0 ? `Closed ${count} extra VLC window(s).` : 'No extra VLC windows found.');
    await fetchState();
  }
}

function onLogsToggle(isOpen) {
  if (isOpen) loadServerLogs();
}

async function loadServerLogs() {
  const tailSel = document.getElementById('logsTailSelect');
  const tail = tailSel ? tailSel.value : '150';
  try {
    const res = await fetch(`/api/web/logs?tail=${encodeURIComponent(tail)}`, { cache: 'no-store' });
    if (!res.ok) {
      showToast('Failed to load server logs.', true);
      return;
    }
    const data = await res.json();
    lastLogsLines = Array.isArray(data.lines) ? data.lines : [];
    renderLogsOutput(lastLogsLines);
  } catch (e) {
    showToast('Error loading logs: ' + e, true);
  }
}

function copyServerLogs() {
  if (!lastLogsLines.length) {
    showToast('Load logs first before copying.', true);
    return;
  }
  copyTextWithFallback(lastLogsLines.join('\n'), 'Server logs');
}

function downloadServerLogs() {
  const tailSel = document.getElementById('logsTailSelect');
  const tail = tailSel ? tailSel.value : '300';
  window.location.href = `/api/web/logs?tail=${encodeURIComponent(tail)}&download=1`;
}

async function toggleWebAutostart() {
  const btn = document.getElementById('btnToggleAutostart');
  const nextEnabled = !(currentState && currentState.autostart && currentState.autostart.enabled);
  if (btn) btn.disabled = true;
  try {
    const result = await postJsonAction('/api/web/autostart', { enabled: nextEnabled }, 'Failed to update launch at login.');
    if (result) {
      showToast(nextEnabled ? 'Launch at login enabled.' : 'Launch at login disabled.');
      await fetchState();
    }
  } finally {
    if (btn) btn.disabled = false;
  }
}

async function cancelWebVlcEndAction() {
  const result = await postJsonAction('/api/web/vlc/end-action/cancel', null, 'Failed to cancel VLC finish timer.');
  if (result) {
    showToast('VLC finish timer cancelled.');
    await fetchState();
  }
}

async function cancelWebPowerTimer() {
  const result = await postJsonAction('/api/web/power/cancel', null, 'Failed to cancel scheduled power timer.');
  if (result) {
    activePowerTimer = null;
    renderPowerTimerBannerNow();
    showToast('Scheduled power timer cancelled.');
    await fetchState();
  }
}

async function pickAndAddMediaFolder() {
  const btn = document.getElementById('btnPickMediaFolder');
  const origLabel = btn ? btn.textContent : 'Select Folder...';
  if (btn) {
    btn.disabled = true;
    btn.textContent = 'Opening dialog...';
  }
  const controller = typeof AbortController !== 'undefined' ? new AbortController() : null;
  const timerId = controller ? setTimeout(() => controller.abort(), 95000) : null;
  try {
    const res = await fetchWithCsrfRetry('/api/web/vlc/folders/pick', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: '{}',
      signal: controller ? controller.signal : undefined
    });
    const result = await res.json().catch(() => ({}));
    if (res.ok) {
      if (result.cancelled) return;
      showToast('Media folder added to allowlist.');
      await fetchState();
    } else if (result.picker_unavailable) {
      const fb = document.getElementById('vlcMediaFolderFallback');
      if (fb) fb.style.display = 'flex';
      showToast('Folder dialog unavailable; enter path below.', true);
    } else {
      showToast(result.error || 'Failed to select folder.', true);
    }
  } catch (e) {
    const fb = document.getElementById('vlcMediaFolderFallback');
    if (fb) fb.style.display = 'flex';
    const msg = (e && e.name === 'AbortError')
      ? 'Folder dialog timed out — check taskbar or enter folder path below.'
      : ('Request failed: ' + e);
    showToast(msg, true);
  } finally {
    if (timerId) clearTimeout(timerId);
    if (btn) {
      btn.disabled = false;
      btn.textContent = origLabel;
    }
  }
}

async function addMediaFolder() {
  const inp = document.getElementById('vlcMediaFolderInput');
  const raw = inp ? inp.value.trim() : '';
  if (!raw) {
    showToast('Enter a folder path on this PC.', true);
    return;
  }
  const result = await postJsonAction('/api/web/vlc/folders/add', { path: raw }, 'Failed to add folder.');
  if (result) {
    if (inp) inp.value = '';
    showToast('Media folder added to allowlist.');
    await fetchState();
  }
}

async function removeMediaFolder(folderPath) {
  const result = await postJsonAction('/api/web/vlc/folders/remove', { path: folderPath }, 'Failed to remove media folder.');
  if (result) {
    showToast('Media folder removed.');
    await fetchState();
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

function startWebEventStream() {
  if (typeof EventSource === 'undefined') {
    setSseStatus('reconnecting');
    return;
  }
  if (webEventSource) {
    try { webEventSource.close(); } catch (_) {}
  }
  setSseStatus('connecting');
  webEventSource = new EventSource('/api/web/events');
  webEventSource.onopen = () => {
    setSseStatus('live');
  };
  webEventSource.onmessage = () => {
    if (sseConnectionState !== 'live') setSseStatus('live');
    scheduleStateSync();
  };
  webEventSource.onerror = () => {
    if (webEventSource && webEventSource.readyState === EventSource.CLOSED) {
      setSseStatus('offline');
    } else {
      setSseStatus('reconnecting');
    }
  };
}

function startPolling() {
  if (pollTimer) clearInterval(pollTimer);
  pollTimer = setInterval(() => {
    if (!document.hidden) fetchState();
  }, pollIntervalMs);
}

document.addEventListener('visibilitychange', () => {
  if (!document.hidden) fetchState();
});

window.addEventListener('hashchange', highlightPairingCardFromHash);

window.addEventListener('beforeunload', () => {
  if (webEventSource) {
    try { webEventSource.close(); } catch (_) {}
    webEventSource = null;
  }
});

fetchState();
startWebEventStream();
startPolling();
setTimeout(highlightPairingCardFromHash, 150);
