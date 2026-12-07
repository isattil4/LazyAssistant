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

function togglePinVisibility() {
  toggleSecretVisibility('pinInput', 'btnRevealPin', 'pin');
}

function toggleTokenVisibility() {
  toggleSecretVisibility('tokenInput', 'btnRevealToken', 'token');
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

async function cancelWebPowerTimer() {
  const result = await postJsonAction('/api/web/power/cancel', null, 'Failed to cancel scheduled power timer.');
  if (result) {
    activePowerTimer = null;
    renderPowerTimerBannerNow();
    showToast('Scheduled power timer cancelled.');
    await fetchState();
  }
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
