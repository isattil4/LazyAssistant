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
      manualPin.textContent = secretRevealed.pin ? ((currentState && currentState.admin_pin) || (inp && inp.value) || '----') : '\u2022\u2022\u2022\u2022';
    }
    if (manualBtn) manualBtn.textContent = secretRevealed.pin ? 'Hide' : 'Show';
  }
}

function renderManualPairingDetails(data) {
  const hostEl = document.getElementById('manualHostVal');
  const portEl = document.getElementById('manualPortVal');
  const pinEl = document.getElementById('manualPinVal');
  if (hostEl) hostEl.textContent = (data && data.active_ip) || '-';
  if (portEl) portEl.textContent = (data && data.port) ? String(data.port) : '-';
  if (pinEl) {
    pinEl.textContent = secretRevealed.pin ? ((data && data.admin_pin) || '----') : '\u2022\u2022\u2022\u2022';
  }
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
    console.error('QR render error:', e);
    qrDiv.textContent = 'Failed to generate QR code';
  }
}

function renderVlcSection(vlc) {
  const vlcBanner = document.getElementById('vlcAlertBanner');
  const vlcSubtitle = document.getElementById('vlcStatusSubtitle');
  const metricVlc = document.getElementById('metricVlc');
  const warnBox = document.getElementById('vlcInstanceWarningBox');
  const warnText = document.getElementById('vlcInstanceWarningText');
  const focusBtn = document.getElementById('btnFocusHttpVlc');
  const closeBtn = document.getElementById('btnCloseExtraVlc');

  if (!vlc.installed && !vlc.skipped) {
    vlcBanner.style.display = 'flex';
    vlcSubtitle.textContent = 'VLC Not Detected (Remote features disabled)';
    vlcSubtitle.style.color = 'var(--rose)';
    if (metricVlc) metricVlc.textContent = 'Not Installed';
    if (warnBox) warnBox.style.display = 'none';
    return;
  }
  vlcBanner.style.display = 'none';
  if (vlc.instance_warning) {
    vlcSubtitle.textContent = vlc.instance_warning;
    vlcSubtitle.style.color = 'var(--amber)';
    if (metricVlc) {
      metricVlc.textContent = vlc.running
        ? `${vlc.instance_count || 1} Windows :${vlc.port}`
        : `No HTTP (${vlc.instance_count || 1} open)`;
    }
    if (warnBox && warnText) {
      warnText.textContent = vlc.instance_warning;
      warnBox.style.display = 'flex';
      if (focusBtn) focusBtn.style.display = vlc.running ? 'inline-flex' : 'none';
      if (closeBtn) {
        const canCloseExtra = Boolean(vlc.running && Number(vlc.instance_count || 0) > 1 && vlc.http_owner_pid);
        closeBtn.style.display = canCloseExtra ? 'inline-flex' : 'none';
      }
    }
  } else {
    if (warnBox) warnBox.style.display = 'none';
    if (vlc.running) {
      vlcSubtitle.textContent = `VLC HTTP Interface Active on port ${vlc.port}`;
      vlcSubtitle.style.color = 'var(--emerald)';
      if (metricVlc) metricVlc.textContent = `Active :${vlc.port}`;
    } else if (vlc.installed) {
      vlcSubtitle.textContent = `VLC Installed • HTTP Interface Stopped on port ${vlc.port}`;
      vlcSubtitle.style.color = 'var(--amber)';
      if (metricVlc) metricVlc.textContent = `Idle :${vlc.port}`;
    } else {
      vlcSubtitle.textContent = 'VLC Setup Skipped';
      vlcSubtitle.style.color = 'var(--text-muted)';
      if (metricVlc) metricVlc.textContent = 'Skipped';
    }
  }
}

function renderVlcEndActionBanner(endAct) {
  const banner = document.getElementById('vlcEndActionBanner');
  const titleEl = document.getElementById('vlcEndActionTitle');
  const textEl = document.getElementById('vlcEndActionText');
  if (!banner) return;
  if (!endAct || !endAct.armed) {
    banner.style.display = 'none';
    return;
  }
  const actionMap = { sleep: 'Sleep', shutdown: 'Shutdown', hibernate: 'Hibernate', lock: 'Lock PC' };
  const modeMap = { after_track: 'After Current Track', after_playlist: 'After Playlist Ends' };
  const actionLabel = actionMap[endAct.action] || (endAct.action || 'Action');
  const modeLabel = modeMap[endAct.mode] || (endAct.mode || '');
  if (endAct.countdown_remaining !== null && endAct.countdown_remaining !== undefined) {
    titleEl.textContent = `${actionLabel} in ${endAct.countdown_remaining}s:`;
    textEl.textContent = `VLC finished (${modeLabel}). Click Cancel to abort.`;
  } else {
    titleEl.textContent = `On VLC Finish: ${actionLabel} Armed`;
    textEl.textContent = endAct.warning
      ? `${modeLabel} — ${endAct.warning}`
      : `Waiting for ${modeLabel.toLowerCase()} (${endAct.grace_seconds || 30}s grace timer).`;
  }
  banner.style.display = 'flex';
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

function renderGuestPolicySection(guestVlcOnly) {
  const btn = document.getElementById('btnToggleGuestPolicy');
  const sub = document.getElementById('guestPolicySubtitle');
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
}

function renderAdapterOptions(adapters, activeIp) {
  const select = document.getElementById('adapterSelect');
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
    availBox.style.display = 'block';
    if (availTitle) availTitle.textContent = `Update v${avail.version} available (${avail.channel || 'stable'})`;
    if (notesEl) notesEl.textContent = avail.release_notes || 'Signed release ready.';
    if (shaEl) shaEl.textContent = avail.artifact_sha256 ? `SHA-256: ${avail.artifact_sha256}` : 'Manifest signature verified';
    const canOneClick = Boolean(
      avail.platform_key === 'win-x64' && avail.artifact_url && avail.artifact_sha256
    );
    if (installBtn) {
      installBtn.style.display = canOneClick ? 'inline-flex' : 'none';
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
      if (avail.artifact_url) {
        dlLink.href = avail.artifact_url;
        dlLink.textContent = avail.platform_key === 'win-x64' ? 'Download (.exe)' : 'Download Update';
        dlLink.className = canOneClick ? 'btn btn-secondary btn-sm' : 'btn btn-primary btn-sm';
        dlLink.style.display = 'inline-flex';
      } else {
        dlLink.style.display = 'none';
      }
    }
  } else if (availBox) {
    availBox.style.display = 'none';
  }
}

function renderClients(clients) {
  const tbody = document.getElementById('devicesTableBody');
  const clientList = clients || [];
  const clientsSig = clientList.length === 0
    ? 'empty'
    : clientList.map(c => `${c.device_id || ''}|${c.name || ''}|${c.role || ''}|${c.last_ip || ''}|${c.is_active ? 1 : 0}`).join(';');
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

    const tdName = document.createElement('td');
    const nameWrap = document.createElement('div');
    nameWrap.className = 'device-name-wrap';
    const strong = document.createElement('strong');
    strong.textContent = c.name || c.device_id || 'Device';
    const renameBtn = document.createElement('button');
    renameBtn.type = 'button';
    renameBtn.className = 'btn-ghost-xs';
    renameBtn.textContent = 'Rename';
    renameBtn.title = 'Rename device';
    renameBtn.addEventListener('click', () => renameClientPrompt(c.device_id, c.name || c.device_id));
    nameWrap.append(strong, renameBtn);
    tdName.appendChild(nameWrap);

    const tdRole = document.createElement('td');
    const roleSelect = document.createElement('select');
    const normalizedRole = c.role === 'admin' ? 'admin' : 'guest';
    roleSelect.className = 'role-select ' + (normalizedRole === 'admin' ? 'role-admin' : 'role-guest');
    roleSelect.setAttribute('aria-label', `Role for ${c.name || c.device_id}`);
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
    const ipSpan = document.createElement('span');
    ipSpan.className = 'mono';
    ipSpan.textContent = c.last_ip || '-';
    tdIp.appendChild(ipSpan);

    const tdStatus = document.createElement('td');
    const stSpan = document.createElement('span');
    stSpan.className = c.is_active ? 'text-success' : 'text-muted';
    stSpan.textContent = c.is_active ? '\u25CF Active' : 'Idle';
    tdStatus.appendChild(stSpan);

    const tdAction = document.createElement('td');
    const btn = document.createElement('button');
    btn.type = 'button';
    btn.className = 'btn btn-danger btn-sm';
    btn.textContent = 'Revoke';
    btn.addEventListener('click', () => revokeClient(c.device_id, c.name));
    tdAction.appendChild(btn);

    tr.append(tdName, tdRole, tdIp, tdStatus, tdAction);
    tbody.appendChild(tr);
  });
}

function renderLogsOutput(lines) {
  const pre = document.getElementById('serverLogsPre');
  if (!pre) return;
  if (!lines || lines.length === 0) {
    pre.textContent = 'No log entries recorded yet.';
    return;
  }
  pre.textContent = lines.join('\n');
  pre.scrollTop = pre.scrollHeight;
}

function renderAllowedMediaFolders(folders) {
  const container = document.getElementById('vlcMediaFoldersList');
  if (!container) return;
  const folderList = folders || [];
  const foldersSig = folderList.length === 0 ? 'empty' : folderList.join('\n');
  if (container.dataset.foldersSig === foldersSig) return;
  container.dataset.foldersSig = foldersSig;
  container.innerHTML = '';
  if (folderList.length === 0) {
    const empty = document.createElement('div');
    empty.className = 'media-folder-empty';
    empty.textContent = 'No media folders pinned yet.';
    container.appendChild(empty);
    return;
  }
  folderList.forEach(folderPath => {
    const row = document.createElement('div');
    row.className = 'media-folder-row';

    const label = document.createElement('span');
    label.className = 'media-folder-path';
    label.textContent = folderPath;

    const btn = document.createElement('button');
    btn.type = 'button';
    btn.className = 'btn btn-danger btn-sm';
    btn.textContent = 'Remove';
    btn.addEventListener('click', () => removeMediaFolder(folderPath));

    row.append(label, btn);
    container.appendChild(row);
  });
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
