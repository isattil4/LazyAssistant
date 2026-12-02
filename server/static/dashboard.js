const csrfMeta = document.querySelector('meta[name="csrf-token"]');
let csrfToken = csrfMeta ? csrfMeta.getAttribute('content') || '' : '';
let currentRole = 'admin';
let currentState = null;
let qrInstance = null;
let pinRevealed = false;
let tokenRevealed = false;
let vlcPasswordRevealed = false;
let pollTimer = null;
let webEventSource = null;
let syncScheduled = false;
let activePowerTimer = null;
let powerCountdownInterval = null;

function showToast(message, isError = false) {
  const container = document.getElementById('toastContainer');
  if (!container) return;
  const toast = document.createElement('div');
  toast.className = 'toast' + (isError ? ' toast-error' : '');
  toast.textContent = message;
  container.appendChild(toast);
  setTimeout(() => {
    toast.style.opacity = '0';
    toast.style.transform = 'translateY(6px)';
    toast.style.transition = 'all 0.2s ease';
    setTimeout(() => toast.remove(), 220);
  }, 2600);
}

function copyTextWithFallback(text, label) {
  if (!text) {
    showToast(`No ${label} available to copy.`, true);
    return;
  }
  if (navigator.clipboard && navigator.clipboard.writeText) {
    navigator.clipboard.writeText(text).then(() => {
      showToast(`${label} copied to clipboard.`);
    }).catch(() => {
      legacyCopyText(text, label);
    });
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
  } catch (e) {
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
  let res = await fetch(url, {
    ...rest,
    headers: csrfHeaders(extraHeaders)
  });
  if (res.status === 403) {
    try {
      const stateRes = await fetch('/api/web/state', { cache: 'no-store' });
      if (stateRes.ok) {
        const stateData = await stateRes.json().catch(() => null);
        if (stateData && stateData.csrf_token && stateData.csrf_token !== csrfToken) {
          csrfToken = stateData.csrf_token;
          res = await fetch(url, {
            ...rest,
            headers: csrfHeaders(extraHeaders)
          });
        }
      }
    } catch (_) {}
  }
  return res;
}

async function postJsonAction(url, bodyObj, fallbackError) {
  try {
    const opts = { method: 'POST' };
    if (bodyObj !== undefined && bodyObj !== null) {
      opts.headers = { 'Content-Type': 'application/json' };
      opts.body = JSON.stringify(bodyObj);
    }
    const res = await fetchWithCsrfRetry(url, opts);
    const result = await res.json().catch(() => ({}));
    if (!res.ok) {
      showToast((result && result.error) || fallbackError, true);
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

function renderQrCode() {
  if (!currentState) return;
  const payloadStr = currentRole === 'admin' ? currentState.admin_qr : currentState.guest_qr;
  const qrDiv = document.getElementById('qrcode');
  qrDiv.innerHTML = '';
  try {
    const qr = qrcode(0, 'M');
    qr.addData(payloadStr, 'Byte');
    qr.make();
    let svgTag = qr.createSvgTag({ cellSize: 8, margin: 4, scalable: true });
    svgTag = svgTag.replace('<svg ', '<svg shape-rendering="crispEdges" ');
    qrDiv.innerHTML = svgTag;
    qrInstance = qr;
  } catch (e) {
    console.error("QR render error:", e);
    qrDiv.textContent = 'Failed to generate QR code';
  }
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
    if (data && data.csrf_token) {
      csrfToken = data.csrf_token;
    }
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
    if (!vlcPasswordRevealed && data.vlc && data.vlc.password !== undefined) {
      document.getElementById('vlcPasswordInput').value = data.vlc.password;
    }

    const ipBanner = document.getElementById('ipAlertBanner');
    if (data.ip_changed) {
      document.getElementById('ipAlertText').textContent = `Host IP shifted to ${data.new_ip}. Dynamic configuration updated.`;
      ipBanner.style.display = 'flex';
    } else {
      ipBanner.style.display = 'none';
    }

    const vlcBanner = document.getElementById('vlcAlertBanner');
    const vlcSubtitle = document.getElementById('vlcStatusSubtitle');
    const metricVlc = document.getElementById('metricVlc');
    if (!data.vlc.installed && !data.vlc.skipped) {
      vlcBanner.style.display = 'flex';
      vlcSubtitle.textContent = 'VLC Not Detected (Remote features disabled)';
      vlcSubtitle.style.color = 'var(--rose)';
      if (metricVlc) metricVlc.textContent = 'Not Installed';
    } else {
      vlcBanner.style.display = 'none';
      if (data.vlc.instance_warning) {
        vlcSubtitle.textContent = data.vlc.instance_warning;
        vlcSubtitle.style.color = 'var(--amber)';
        if (metricVlc) metricVlc.textContent = data.vlc.running
          ? `${data.vlc.instance_count || 1} Windows :${data.vlc.port}`
          : `No HTTP (${data.vlc.instance_count || 1} open)`;
      } else if (data.vlc.running) {
        vlcSubtitle.textContent = `VLC HTTP Interface Active on port ${data.vlc.port}`;
        vlcSubtitle.style.color = 'var(--emerald)';
        if (metricVlc) metricVlc.textContent = `Active :${data.vlc.port}`;
      } else if (data.vlc.installed) {
        vlcSubtitle.textContent = `VLC Installed • HTTP Interface Stopped on port ${data.vlc.port}`;
        vlcSubtitle.style.color = 'var(--amber)';
        if (metricVlc) metricVlc.textContent = `Idle :${data.vlc.port}`;
      } else {
        vlcSubtitle.textContent = 'VLC Setup Skipped';
        vlcSubtitle.style.color = 'var(--text-muted)';
        if (metricVlc) metricVlc.textContent = 'Skipped';
      }
    }

    const vlcEndBanner = document.getElementById('vlcEndActionBanner');
    const vlcEndTitle = document.getElementById('vlcEndActionTitle');
    const vlcEndText = document.getElementById('vlcEndActionText');
    const endAct = data.vlc_end_action;
    if (vlcEndBanner && endAct && endAct.armed) {
      const actionMap = { sleep: 'Sleep', shutdown: 'Shutdown', hibernate: 'Hibernate', lock: 'Lock PC' };
      const modeMap = { after_track: 'After Current Track', after_playlist: 'After Playlist Ends' };
      const actionLabel = actionMap[endAct.action] || (endAct.action || 'Action');
      const modeLabel = modeMap[endAct.mode] || (endAct.mode || '');
      if (endAct.countdown_remaining !== null && endAct.countdown_remaining !== undefined) {
        vlcEndTitle.textContent = `${actionLabel} in ${endAct.countdown_remaining}s:`;
        vlcEndText.textContent = `VLC finished (${modeLabel}). Click Cancel to abort.`;
      } else {
        vlcEndTitle.textContent = `On VLC Finish: ${actionLabel} Armed`;
        vlcEndText.textContent = endAct.warning
          ? `${modeLabel} — ${endAct.warning}`
          : `Waiting for ${modeLabel.toLowerCase()} (${endAct.grace_seconds || 30}s grace timer).`;
      }
      vlcEndBanner.style.display = 'flex';
    } else if (vlcEndBanner) {
      vlcEndBanner.style.display = 'none';
    }

    updatePowerTimerBanner(data.scheduled_power);
    renderUpdateSection(data.updates);

    const autostartBtn = document.getElementById('btnToggleAutostart');
    const autostartSub = document.getElementById('autostartSubtitle');
    if (autostartBtn && autostartSub && data.autostart) {
      if (!data.autostart.supported) {
        autostartBtn.disabled = true;
        autostartBtn.textContent = 'Unsupported';
        autostartBtn.className = 'btn btn-secondary btn-sm';
        autostartSub.textContent = 'Not supported on this platform.';
      } else {
        autostartBtn.disabled = false;
        const enabled = Boolean(data.autostart.enabled);
        const diag = data.autostart.diagnostic ? String(data.autostart.diagnostic) : '';
        autostartBtn.textContent = enabled ? 'Enabled (Turn Off)' : 'Enable Startup';
        autostartBtn.className = enabled ? 'btn btn-primary btn-sm' : 'btn btn-secondary btn-sm';
        autostartSub.textContent = diag
          ? diag
          : (enabled
              ? 'Starts automatically in background (--no-browser) at login.'
              : 'Start Lazy Assistant automatically when you sign in.');
      }
    }

    document.getElementById('vlcPortInput').value = data.vlc.port;

    const select = document.getElementById('adapterSelect');
    const adapterSig = (data.adapters || []).map(a => `${a.ip}/${a.subnet_prefix || 24}`).join(',') + '|' + (data.active_ip || '');
    if (select.dataset.adapterSig !== adapterSig) {
      select.innerHTML = '';
      const adaptersList = data.adapters || [];
      if (adaptersList.length === 0) {
        const opt = document.createElement('option');
        opt.value = '';
        opt.textContent = 'No physical network adapters detected';
        opt.disabled = true;
        opt.selected = true;
        select.appendChild(opt);
      } else {
        adaptersList.forEach(ad => {
          const opt = document.createElement('option');
          opt.value = ad.ip;
          opt.textContent = `${ad.name} (${ad.ip}/${ad.subnet_prefix || 24})`;
          if (ad.ip === data.active_ip) opt.selected = true;
          select.appendChild(opt);
        });
      }
      select.dataset.adapterSig = adapterSig;
    }

    if (forceQr || !qrInstance || prevIp !== data.active_ip || prevPrefix !== data.subnet_prefix || prevToken !== data.auth_token || prevAdminQr !== data.admin_qr || prevVlcPort !== currentVlcPort) {
      renderQrCode();
    }

    renderClients(data.clients);
    renderAllowedMediaFolders(data.vlc_media_folders || []);
  } catch (err) {
    console.error("State polling error:", err);
  }
}

function renderUpdateSection(updates) {
  if (!updates) return;
  const verEl = document.getElementById('updateCurrentVersion');
  const badgeEl = document.getElementById('updateStatusBadge');
  const lastEl = document.getElementById('updateLastChecked');
  const availBox = document.getElementById('updateAvailableBox');
  const availTitle = document.getElementById('updateAvailableTitle');
  const dlLink = document.getElementById('updateDownloadLink');
  const notesEl = document.getElementById('updateReleaseNotes');
  const shaEl = document.getElementById('updateArtifactSha');
  const chSel = document.getElementById('updateChannelSelect');
  const polSel = document.getElementById('updatePolicySelect');
  const urlInp = document.getElementById('updateManifestUrlInput');
  const keyInp = document.getElementById('updatePublicKeyInput');

  if (verEl) verEl.textContent = `v${updates.current_version || '-'}`;
  if (chSel && document.activeElement !== chSel) chSel.value = updates.channel || 'stable';
  if (polSel && document.activeElement !== polSel) polSel.value = updates.policy || 'notify';
  if (urlInp && document.activeElement !== urlInp) urlInp.value = updates.manifest_url || '';
  if (keyInp && document.activeElement !== keyInp && !keyInp.value && updates.public_key) {
    keyInp.value = updates.public_key;
  }

  if (badgeEl) {
    const statusMap = {
      up_to_date: { label: 'Up to Date', cls: 'badge badge-emerald' },
      update_available: { label: 'Update Ready', cls: 'badge badge-emerald' },
      checking: { label: 'Checking...', cls: 'badge badge-admin' },
      offline: { label: 'Offline', cls: 'badge badge-amber' },
      unconfigured: { label: 'No Feed Set', cls: 'badge badge-guest' },
      error: { label: 'Verify Failed', cls: 'badge badge-rose' },
      idle: { label: 'Idle', cls: 'badge badge-guest' }
    };
    const meta = statusMap[updates.status] || statusMap.idle;
    badgeEl.className = meta.cls;
    badgeEl.textContent = meta.label;
  }

  if (lastEl) {
    if (updates.error && (updates.status === 'error' || updates.status === 'offline')) {
      lastEl.textContent = updates.error;
    } else if (updates.last_checked_at) {
      const dt = new Date(updates.last_checked_at * 1000);
      lastEl.textContent = `Last check: ${dt.toLocaleTimeString()}`;
    } else {
      lastEl.textContent = 'Offline-safe best-effort';
    }
  }

  const avail = updates.available_update;
  if (availBox && updates.update_available && avail) {
    availBox.style.display = 'block';
    if (availTitle) availTitle.textContent = `Update v${avail.version} available (${avail.channel || 'stable'})`;
    if (notesEl) notesEl.textContent = avail.release_notes || 'Signed release ready.';
    if (shaEl) shaEl.textContent = avail.artifact_sha256 ? `SHA-256: ${avail.artifact_sha256}` : 'Manifest signature verified';
    if (dlLink) {
      if (avail.artifact_url) {
        dlLink.href = avail.artifact_url;
        dlLink.textContent = avail.platform_key === 'win-x64' ? 'Download Installer (.exe)' : 'Download Update';
        dlLink.style.display = 'inline-flex';
      } else {
        dlLink.style.display = 'none';
      }
    }
  } else if (availBox) {
    availBox.style.display = 'none';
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

function renderClients(clients) {
  const tbody = document.getElementById('devicesTableBody');
  tbody.innerHTML = '';
  if (!clients || clients.length === 0) {
    const tr = document.createElement('tr');
    const td = document.createElement('td');
    td.colSpan = 5;
    td.style.textAlign = 'center';
    td.style.color = 'var(--text-muted)';
    td.textContent = 'No devices paired yet.';
    tr.appendChild(td);
    tbody.appendChild(tr);
    return;
  }

  clients.forEach(c => {
    const tr = document.createElement('tr');

    const tdName = document.createElement('td');
    const strong = document.createElement('strong');
    strong.textContent = c.name || c.device_id || 'Device';
    tdName.appendChild(strong);

    const tdRole = document.createElement('td');
    const roleBadge = document.createElement('span');
    roleBadge.className = c.role === 'admin' ? 'badge badge-admin' : 'badge badge-guest';
    roleBadge.textContent = c.role === 'admin' ? 'Admin' : 'Guest';
    tdRole.appendChild(roleBadge);

    const tdIp = document.createElement('td');
    const ipSpan = document.createElement('span');
    ipSpan.style.fontFamily = 'ui-monospace, SFMono-Regular, Menlo, Consolas, monospace';
    ipSpan.textContent = c.last_ip || '-';
    tdIp.appendChild(ipSpan);

    const tdStatus = document.createElement('td');
    const stSpan = document.createElement('span');
    if (c.is_active) {
      stSpan.className = 'text-success';
      stSpan.textContent = '\u25CF Active';
    } else {
      stSpan.className = 'text-muted';
      stSpan.textContent = 'Idle';
    }
    tdStatus.appendChild(stSpan);

    const tdAction = document.createElement('td');
    const btn = document.createElement('button');
    btn.type = 'button';
    btn.className = 'btn btn-danger btn-sm';
    btn.textContent = 'Revoke';
    btn.addEventListener('click', () => revokeClient(c.device_id));
    tdAction.appendChild(btn);

    tr.appendChild(tdName);
    tr.appendChild(tdRole);
    tr.appendChild(tdIp);
    tr.appendChild(tdStatus);
    tr.appendChild(tdAction);
    tbody.appendChild(tr);
  });
}

function togglePinVisibility() {
  const inp = document.getElementById('pinInput');
  const btn = document.getElementById('btnRevealPin');
  pinRevealed = !pinRevealed;
  inp.type = pinRevealed ? 'text' : 'password';
  if (btn) btn.textContent = pinRevealed ? 'Hide' : 'Reveal';
}

function toggleTokenVisibility() {
  const inp = document.getElementById('tokenInput');
  const btn = document.getElementById('btnRevealToken');
  tokenRevealed = !tokenRevealed;
  inp.type = tokenRevealed ? 'text' : 'password';
  if (btn) btn.textContent = tokenRevealed ? 'Hide' : 'Reveal';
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

function toggleVlcPasswordVisibility() {
  const inp = document.getElementById('vlcPasswordInput');
  const btn = document.getElementById('btnRevealVlc');
  vlcPasswordRevealed = !vlcPasswordRevealed;
  inp.type = vlcPasswordRevealed ? 'text' : 'password';
  if (btn) btn.textContent = vlcPasswordRevealed ? 'Hide' : 'Reveal';
}

function copyVlcPassword() {
  const inp = document.getElementById('vlcPasswordInput');
  copyTextWithFallback(inp ? inp.value : '', 'VLC password');
}

async function autoconfigVlc() {
  const btn = document.getElementById('btnAutoconfigVlc');
  const originalText = btn.textContent;
  btn.disabled = true;
  btn.textContent = 'Configuring...';
  try {
    const port = parseInt(document.getElementById('vlcPortInput').value, 10) || 8080;
    const res = await fetchWithCsrfRetry('/api/web/vlc/autoconfig', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ port })
    });
    const result = await res.json();
    if (res.ok) {
      const alertDiv = document.getElementById('vlcAutoconfigAlert');
      alertDiv.style.display = 'block';
      alertDiv.textContent = result.message || 'VLC successfully configured!';
      document.getElementById('vlcPasswordInput').value = result.password;
      document.getElementById('vlcPasswordInput').type = 'text';
      vlcPasswordRevealed = true;
      const revBtn = document.getElementById('btnRevealVlc');
      if (revBtn) revBtn.textContent = 'Hide';
      fetchState();
      showToast('VLC HTTP configured automatically.');
    } else {
      showToast(result.error || 'Failed to auto-configure VLC.', true);
    }
  } catch (e) {
    showToast('Request failed: ' + e, true);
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
  if (result) {
    document.getElementById('ipAlertBanner').style.display = 'none';
  }
}

async function shutdownServer() {
  if (!confirm('Are you sure you want to shut down the Lazy Assistant PC server?')) return;
  await fetchWithCsrfRetry('/api/web/shutdown', {
    method: 'POST'
  });
  if (webEventSource) {
    try { webEventSource.close(); } catch (_) {}
    webEventSource = null;
  }
  document.body.innerHTML = '<div style="display:flex;align-items:center;justify-content:center;height:100vh;background:#060b14;color:#f8fafc;font-family:sans-serif;text-align:center;padding:24px;"><div><h2 style="margin-bottom:8px;">Server shut down safely</h2><p style="color:#94a3b8;font-size:14px;">You may close this browser tab.</p></div></div>';
}

async function revokeClient(devId) {
  if (!confirm('Revoke access for this device?')) return;
  try {
    const res = await fetchWithCsrfRetry('/api/web/clients/revoke', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ device_id: devId })
    });
    if (res.ok) {
      await fetchState();
      showToast('Device access revoked.');
    } else {
      let errMsg = 'Failed to revoke device.';
      try {
        const data = await res.json();
        if (data && data.error) errMsg = data.error;
      } catch (_) {}
      if (res.status === 403 && errMsg.toLowerCase().includes('csrf')) {
        showToast('Dashboard session expired — reloading...', true);
        setTimeout(() => window.location.reload(), 800);
        return;
      }
      showToast(errMsg, true);
    }
  } catch (e) {
    showToast('Request failed: ' + e, true);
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

function formatCountdownMmSs(totalSeconds) {
  const s = Math.max(0, Math.floor(totalSeconds));
  const hrs = Math.floor(s / 3600);
  const mins = Math.floor((s % 3600) / 60);
  const secs = s % 60;
  const pad = n => String(n).padStart(2, '0');
  return hrs > 0 ? `${hrs}:${pad(mins)}:${pad(secs)}` : `${pad(mins)}:${pad(secs)}`;
}

function renderPowerTimerBannerNow() {
  const banner = document.getElementById('powerTimerBanner');
  const titleEl = document.getElementById('powerTimerTitle');
  const textEl = document.getElementById('powerTimerText');
  const btnEl = document.getElementById('btnCancelPowerTimer');
  if (!banner || !titleEl || !textEl) return;

  if (!activePowerTimer || activePowerTimer.secondsRemaining <= 0) {
    banner.style.display = 'none';
    if (powerCountdownInterval) {
      clearInterval(powerCountdownInterval);
      powerCountdownInterval = null;
    }
    return;
  }

  const isRestart = String(activePowerTimer.action).toLowerCase() === 'restart';
  const actionLabel = isRestart ? 'Restart' : 'Shutdown';
  banner.className = 'banner ' + (isRestart ? 'banner-cyan' : 'banner-rose');
  titleEl.textContent = `${actionLabel} Scheduled:`;
  textEl.textContent = `Executing in ${formatCountdownMmSs(activePowerTimer.secondsRemaining)} — click Cancel to abort.`;
  if (btnEl) btnEl.textContent = `Cancel ${actionLabel}`;
  banner.style.display = 'flex';
}

function updatePowerTimerBanner(sched) {
  if (powerCountdownInterval) {
    clearInterval(powerCountdownInterval);
    powerCountdownInterval = null;
  }
  if (sched && sched.action && Number(sched.seconds_remaining) > 0) {
    activePowerTimer = {
      action: sched.action,
      secondsRemaining: Math.floor(Number(sched.seconds_remaining))
    };
    renderPowerTimerBannerNow();
    powerCountdownInterval = setInterval(() => {
      if (!activePowerTimer) return;
      activePowerTimer.secondsRemaining -= 1;
      if (activePowerTimer.secondsRemaining <= 0) {
        activePowerTimer = null;
        renderPowerTimerBannerNow();
        fetchState();
      } else {
        renderPowerTimerBannerNow();
      }
    }, 1000);
  } else {
    activePowerTimer = null;
    renderPowerTimerBannerNow();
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

function renderAllowedMediaFolders(folders) {
  const container = document.getElementById('vlcMediaFoldersList');
  if (!container) return;
  container.innerHTML = '';
  if (!folders || folders.length === 0) {
    const empty = document.createElement('div');
    empty.style.fontSize = '12px';
    empty.style.color = 'var(--text-muted)';
    empty.textContent = 'No media folders pinned yet.';
    container.appendChild(empty);
    return;
  }
  folders.forEach(folderPath => {
    const row = document.createElement('div');
    row.style.display = 'flex';
    row.style.alignItems = 'center';
    row.style.justifyContent = 'space-between';
    row.style.gap = '8px';
    row.style.padding = '6px 10px';
    row.style.borderRadius = '8px';
    row.style.border = '1px solid var(--border)';
    row.style.background = 'var(--bg-input, rgba(255,255,255,0.03))';

    const label = document.createElement('span');
    label.style.fontSize = '12.5px';
    label.style.fontFamily = 'ui-monospace, SFMono-Regular, Menlo, Consolas, monospace';
    label.style.wordBreak = 'break-all';
    label.textContent = folderPath;

    const btn = document.createElement('button');
    btn.type = 'button';
    btn.className = 'btn btn-danger btn-sm';
    btn.textContent = 'Remove';
    btn.addEventListener('click', () => removeMediaFolder(folderPath));

    row.appendChild(label);
    row.appendChild(btn);
    container.appendChild(row);
  });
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
      if (result.cancelled) {
        return;
      }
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
  webEventSource.onmessage = () => {
    scheduleStateSync();
  };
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
