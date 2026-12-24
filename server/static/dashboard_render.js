function setElementVisible(el, visible, displayValue = '') {
  if (!el) return;
  el.classList.toggle('is-hidden', !visible);
  if (visible && displayValue) {
    el.style.display = displayValue;
  } else if (!visible) {
    el.style.display = '';
  }
}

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

function toggleSecretVisibility(inputId, btnId, key) {
  const inp = document.getElementById(inputId);
  const btn = document.getElementById(btnId);
  secretRevealed[key] = !secretRevealed[key];
  if (inp) inp.type = secretRevealed[key] ? 'text' : 'password';
  if (btn) btn.textContent = secretRevealed[key] ? 'Hide' : 'Reveal';
  if (key === 'pin') {
    const manualPin = document.getElementById('manualPinVal');
    const manualBtn = document.getElementById('btnRevealManualPin');
    if (manualPin) {
      manualPin.textContent = secretRevealed.pin ? ((currentState && currentState.admin_pin) || (inp && inp.value) || '------') : '\u2022\u2022\u2022\u2022\u2022\u2022';
    }
    if (manualBtn) manualBtn.textContent = secretRevealed.pin ? 'Hide' : 'Show';
  }
}

function renderAutostartSection(autostart) {
  const btn = document.getElementById('btnToggleAutostart');
  const sub = document.getElementById('autostartSubtitle');
  if (!btn || !sub || !autostart) return;
  if (!autostart.supported) {
    btn.disabled = true;
    btn.textContent = 'Unsupported';
    btn.className = 'btn btn-secondary btn-sm';
    sub.textContent = 'Not supported on this platform.';
    return;
  }
  btn.disabled = false;
  const enabled = Boolean(autostart.enabled);
  const diag = autostart.diagnostic ? String(autostart.diagnostic) : '';
  btn.textContent = enabled ? 'Enabled (Turn Off)' : 'Enable Startup';
  btn.className = enabled ? 'btn btn-primary btn-sm' : 'btn btn-secondary btn-sm';
  sub.textContent = diag || (enabled
    ? 'Starts automatically in background (--no-browser) at login.'
    : 'Start Lazy Assistant automatically when you sign in.');
}

function renderGuestPolicySection(guestVlcOnly, guestAutoExpireDays = 0) {
  const btn = document.getElementById('btnToggleGuestPolicy');
  const sub = document.getElementById('guestPolicySubtitle');
  const expSel = document.getElementById('guestExpireSelect');
  const restricted = Boolean(guestVlcOnly);
  if (btn) {
    btn.textContent = restricted ? 'Restricted (VLC Only)' : 'Off (Full Media & Audio)';
    btn.className = restricted ? 'btn btn-primary btn-sm' : 'btn btn-secondary btn-sm';
  }
  if (sub) {
    sub.textContent = restricted
      ? 'Guest devices are strictly limited to VLC playback controls.'
      : 'Guests can adjust PC volume, brightness, media keys & VLC.';
  }
  if (expSel && document.activeElement !== expSel) {
    const normalizedDays = [0, 7, 30].includes(Number(guestAutoExpireDays)) ? String(Number(guestAutoExpireDays)) : '0';
    expSel.value = normalizedDays;
  }
}

function renderAdapterOptions(adapters, activeIp) {
  const select = document.getElementById('adapterSelect');
  if (!select) return;
  const adapterList = adapters || [];
  const adapterSig = adapterList.map(a => `${a.ip}/${a.subnet_prefix || 24}`).join(',') + '|' + (activeIp || '');
  if (select.dataset.adapterSig === adapterSig) return;
  select.innerHTML = '';
  if (adapterList.length === 0) {
    const opt = document.createElement('option');
    opt.value = '';
    opt.textContent = 'No physical network adapters detected';
    opt.disabled = true;
    opt.selected = true;
    select.appendChild(opt);
  } else {
    adapterList.forEach(ad => {
      const opt = document.createElement('option');
      opt.value = ad.ip;
      opt.textContent = `${ad.name} (${ad.ip}/${ad.subnet_prefix || 24})`;
      if (ad.ip === activeIp) opt.selected = true;
      select.appendChild(opt);
    });
  }
  select.dataset.adapterSig = adapterSig;
}

function renderUpdateSection(updates) {
  if (!updates) return;
  const verEl = document.getElementById('updateCurrentVersion');
  const badgeEl = document.getElementById('updateStatusBadge');
  const lastEl = document.getElementById('updateLastChecked');
  const availBox = document.getElementById('updateAvailableBox');
  const availTitle = document.getElementById('updateAvailableTitle');
  const dlLink = document.getElementById('updateDownloadLink');
  const installBtn = document.getElementById('btnInstallUpdate');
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
    setElementVisible(availBox, true);
    if (availTitle) availTitle.textContent = `Update v${avail.version} available (${avail.channel || 'stable'})`;
    if (notesEl) notesEl.textContent = avail.release_notes || 'Signed release ready.';
    if (shaEl) shaEl.textContent = avail.artifact_sha256 ? `SHA-256: ${avail.artifact_sha256}` : 'Manifest signature verified';
    const canOneClick = Boolean(
      avail.platform_key === 'win-x64' && avail.artifact_url && avail.artifact_sha256
    );
    if (installBtn) {
      setElementVisible(installBtn, canOneClick);
      const instSt = updates.install_status || 'idle';
      if (instSt === 'downloading') {
        installBtn.disabled = true;
        installBtn.textContent = 'Downloading...';
      } else if (instSt === 'verifying') {
        installBtn.disabled = true;
        installBtn.textContent = 'Verifying SHA-256...';
      } else if (instSt === 'launching') {
        installBtn.disabled = true;
        installBtn.textContent = 'Launching Installer...';
      } else {
        installBtn.disabled = false;
        installBtn.textContent = '1-Click Install';
      }
    }
    if (dlLink) {
      let safeHttpsUrl = '';
      if (avail.artifact_url) {
        try {
          const parsedUrl = new URL(String(avail.artifact_url));
          if (parsedUrl.protocol === 'https:') {
            safeHttpsUrl = parsedUrl.href;
          }
        } catch (_err) {
          safeHttpsUrl = '';
        }
      }
      if (safeHttpsUrl) {
        dlLink.href = safeHttpsUrl;
        dlLink.textContent = avail.platform_key === 'win-x64' ? 'Download (.exe)' : 'Download Update';
        dlLink.className = canOneClick ? 'btn btn-secondary btn-sm' : 'btn btn-primary btn-sm';
        setElementVisible(dlLink, true);
      } else {
        dlLink.removeAttribute('href');
        setElementVisible(dlLink, false);
      }
    }
  } else if (availBox) {
    setElementVisible(availBox, false);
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
    setElementVisible(banner, false);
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
  setElementVisible(banner, true);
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

function setReadinessPillState(pillId, textId, stateClass, label) {
  const pill = document.getElementById(pillId);
  const textEl = document.getElementById(textId);
  if (pill) {
    pill.className = 'readiness-pill' + (stateClass ? ` ${stateClass}` : '');
  }
  if (textEl) textEl.textContent = label;
}

function renderPairingReadiness(data) {
  if (!data) return;
  const hasIpAndPort = Boolean(data.active_ip && data.port);
  setReadinessPillState(
    'pairingReadyServer',
    'pairingReadyServerText',
    hasIpAndPort ? 'is-ok' : 'is-warn',
    hasIpAndPort ? `Listening :${data.port}` : 'Waiting for LAN IP'
  );

  const check = data.network_check || null;
  if (!check) {
    setReadinessPillState('pairingReadyFirewall', 'pairingReadyFirewallText', '', 'Firewall: Not checked');
  } else {
    const fw = String(check.firewall_status || 'unknown').toLowerCase();
    const overall = String(check.overall || 'ok').toLowerCase();
    if (fw === 'allowed' && overall !== 'error') {
      setReadinessPillState('pairingReadyFirewall', 'pairingReadyFirewallText', 'is-ok', 'Firewall: Ready');
    } else if (fw === 'blocked' || overall === 'error') {
      setReadinessPillState('pairingReadyFirewall', 'pairingReadyFirewallText', 'is-error', 'Firewall: Action needed');
    } else if (fw === 'unsupported') {
      setReadinessPillState('pairingReadyFirewall', 'pairingReadyFirewallText', 'is-ok', 'Firewall: N/A');
    } else {
      setReadinessPillState('pairingReadyFirewall', 'pairingReadyFirewallText', 'is-warn', 'Firewall: Verify port');
    }
  }

  const activeCount = (typeof data.active_clients_count === 'number')
    ? data.active_clients_count
    : (Array.isArray(data.clients) ? data.clients.filter(c => c && !c.revoked).length : 0);
  const pairedLabel = activeCount === 1
    ? 'Paired: 1 device'
    : `Paired: ${activeCount} devices`;
  setReadinessPillState(
    'pairingReadyPaired',
    'pairingReadyPairedText',
    activeCount > 0 ? 'is-ok' : '',
    pairedLabel
  );
}

