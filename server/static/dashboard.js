const csrfMeta = document.querySelector('meta[name="csrf-token"]');
let csrfToken = csrfMeta ? csrfMeta.getAttribute('content') || '' : '';
let currentRole = 'admin';
let currentState = null;
let qrInstance = null;
const secretRevealed = { pin: false, token: false, vlc: false };
let pollTimer = null;
let webEventSource = null;
let syncScheduled = false;
let activePowerTimer = null;
let powerCountdownInterval = null;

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
    if (!secretRevealed.vlc && data.vlc && data.vlc.password !== undefined) {
      document.getElementById('vlcPasswordInput').value = data.vlc.password;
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
    document.getElementById('vlcPortInput').value = data.vlc.port;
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
  if (!confirm('Rotate Master Auth Token? Mobile clients will need to scan the new QR code.')) return;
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

async function shutdownServer() {
  if (!confirm('Are you sure you want to shut down the Lazy Assistant PC server?')) return;
  await fetchWithCsrfRetry('/api/web/shutdown', { method: 'POST' });
  if (webEventSource) {
    try { webEventSource.close(); } catch (_) {}
    webEventSource = null;
  }
  document.body.innerHTML = '<div style="display:flex;align-items:center;justify-content:center;height:100vh;background:#060b14;color:#f8fafc;font-family:sans-serif;text-align:center;padding:24px;"><div><h2 style="margin-bottom:8px;">Server shut down safely</h2><p style="color:#94a3b8;font-size:14px;">You may close this browser tab.</p></div></div>';
}

async function revokeClient(devId) {
  if (!confirm('Revoke access for this device?')) return;
  const result = await postJsonAction('/api/web/clients/revoke', { device_id: devId }, 'Failed to revoke device.', true);
  if (result) {
    await fetchState();
    showToast('Device access revoked.');
  }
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
  if (typeof EventSource === 'undefined') return;
  if (webEventSource) {
    try { webEventSource.close(); } catch (_) {}
  }
  webEventSource = new EventSource('/api/web/events');
  webEventSource.onmessage = () => scheduleStateSync();
}

function startPolling() {
  if (pollTimer) clearInterval(pollTimer);
  pollTimer = setInterval(() => {
    if (!document.hidden) fetchState();
  }, 10000);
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
