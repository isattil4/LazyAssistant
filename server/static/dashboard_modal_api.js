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
let syncDebounceTimer = null;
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

function scheduleStateSync() {
  if (document.hidden) return;
  if (syncDebounceTimer) clearTimeout(syncDebounceTimer);
  syncDebounceTimer = setTimeout(() => {
    syncDebounceTimer = null;
    if (!document.hidden) fetchState();
  }, 80);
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
