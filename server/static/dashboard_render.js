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
  if (!qrDiv) return;
  qrDiv.innerHTML = '';
  try {
    const qr = qrcode(0, 'M');
    qr.addData(payloadStr, 'Byte');
    qr.make();
    let svgTag = qr.createSvgTag({ cellSize: 8, margin: 4, scalable: true });
    svgTag = svgTag.replace('<svg ', '<svg shape-rendering="crispEdges" role="img" aria-label="Lazy Assistant pairing QR code" ');
    qrDiv.innerHTML = svgTag;
    qrInstance = qr;
  } catch (e) {
    console.error('QR render error:', e);
    qrDiv.textContent = 'Failed to generate QR code';
  }
}

function renderQrCountdownNow() {
  const badge = document.getElementById('qrExpiryBadge');
  const textEl = document.getElementById('qrExpiryText');
  if (!badge || !textEl) return;

  if (!qrExpiresAtLocalMs) {
    textEl.textContent = '--:--';
    badge.classList.remove('is-warning', 'is-expired');
    return;
  }

  const remainingSec = Math.max(0, Math.ceil((qrExpiresAtLocalMs - Date.now()) / 1000));
  if (remainingSec <= 0) {
    textEl.textContent = 'Refreshing…';
    badge.classList.remove('is-warning');
    badge.classList.add('is-expired');
    if (!qrAutoRefreshTriggered && !document.hidden) {
      qrAutoRefreshTriggered = true;
      fetchState(true);
    }
    return;
  }

  textEl.textContent = formatCountdownMmSs(remainingSec);
  badge.classList.remove('is-expired');
  badge.classList.toggle('is-warning', remainingSec <= 60);
}

function updateQrCountdown(expiresInSec) {
  if (qrCountdownInterval) {
    clearInterval(qrCountdownInterval);
    qrCountdownInterval = null;
  }
  if (expiresInSec === undefined || expiresInSec === null) {
    qrExpiresAtLocalMs = 0;
    renderQrCountdownNow();
    return;
  }
  const sec = Math.max(0, Number(expiresInSec) || 0);
  qrExpiresAtLocalMs = Date.now() + sec * 1000;
  qrAutoRefreshTriggered = false;
  renderQrCountdownNow();
  qrCountdownInterval = setInterval(renderQrCountdownNow, 1000);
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
    setElementVisible(vlcBanner, true);
    if (vlcSubtitle) {
      vlcSubtitle.textContent = 'VLC Not Detected (Remote features disabled)';
      vlcSubtitle.style.color = 'var(--rose-text)';
    }
    if (metricVlc) metricVlc.textContent = 'Not Installed';
    setElementVisible(warnBox, false);
    return;
  }
  setElementVisible(vlcBanner, false);
  if (vlc.instance_warning) {
    if (vlcSubtitle) {
      vlcSubtitle.textContent = vlc.instance_warning;
      vlcSubtitle.style.color = 'var(--amber-text)';
    }
    if (metricVlc) {
      metricVlc.textContent = vlc.running
        ? `${vlc.instance_count || 1} Windows :${vlc.port}`
        : `No HTTP (${vlc.instance_count || 1} open)`;
    }
    if (warnBox && warnText) {
      warnText.textContent = vlc.instance_warning;
      setElementVisible(warnBox, true);
      setElementVisible(focusBtn, Boolean(vlc.running));
      const canCloseExtra = Boolean(vlc.running && Number(vlc.instance_count || 0) > 1 && vlc.http_owner_pid);
      setElementVisible(closeBtn, canCloseExtra);
    }
  } else {
    setElementVisible(warnBox, false);
    if (vlc.running) {
      if (vlcSubtitle) {
        vlcSubtitle.textContent = `VLC HTTP Interface Active on port ${vlc.port}`;
        vlcSubtitle.style.color = 'var(--emerald-text)';
      }
      if (metricVlc) metricVlc.textContent = `Active :${vlc.port}`;
    } else if (vlc.installed) {
      if (vlcSubtitle) {
        vlcSubtitle.textContent = `VLC Installed • HTTP Interface Stopped on port ${vlc.port}`;
        vlcSubtitle.style.color = 'var(--amber-text)';
      }
      if (metricVlc) metricVlc.textContent = `Idle :${vlc.port}`;
    } else {
      if (vlcSubtitle) {
        vlcSubtitle.textContent = 'VLC Setup Skipped';
        vlcSubtitle.style.color = 'var(--text-muted)';
      }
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
    setElementVisible(banner, false);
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
  setElementVisible(banner, true);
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
      if (avail.artifact_url) {
        dlLink.href = avail.artifact_url;
        dlLink.textContent = avail.platform_key === 'win-x64' ? 'Download (.exe)' : 'Download Update';
        dlLink.className = canOneClick ? 'btn btn-secondary btn-sm' : 'btn btn-primary btn-sm';
        setElementVisible(dlLink, true);
      } else {
        setElementVisible(dlLink, false);
      }
    }
  } else if (availBox) {
    setElementVisible(availBox, false);
  }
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
    : clientList.map(c => `${c.device_id || ''}|${c.name || ''}|${c.role || ''}|${c.last_ip || ''}|${c.is_active ? 1 : 0}|${Math.floor((Number(c.last_seen) || 0) / 30)}|${c.last_action || ''}|${Math.floor((Number(c.last_action_at) || 0) / 15)}`).join(';');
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
    if (c.device_id && c.device_id !== displayName) {
      const idSub = document.createElement('div');
      idSub.className = 'device-submeta mono';
      idSub.textContent = c.device_id.length > 22 ? `${c.device_id.slice(0, 19)}…` : c.device_id;
      idSub.title = `Device ID: ${c.device_id}`;
      tdName.appendChild(idSub);
    }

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
    if (c.last_action) {
      const actionWhen = c.last_action_at ? ` (${new Date(c.last_action_at * 1000).toLocaleString()})` : '';
      tipParts.push(`Last action: ${c.last_action}${actionWhen}`);
    }
    if (tipParts.length) tdStatus.title = tipParts.join('\n');
    tdStatus.appendChild(stSpan);
    if (c.is_active && relSeen) {
      const subSeen = document.createElement('div');
      subSeen.className = 'device-submeta';
      subSeen.textContent = relSeen;
      tdStatus.appendChild(subSeen);
    }
    if (c.last_action) {
      const actionSub = document.createElement('div');
      actionSub.className = 'device-submeta';
      const relAct = formatRelativeSeen(c.last_action_at);
      actionSub.textContent = relAct ? `Last: ${c.last_action} • ${relAct}` : `Last: ${c.last_action}`;
      tdStatus.appendChild(actionSub);
    }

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

function getFilteredLogLines(lines) {
  const allLines = Array.isArray(lines) ? lines : [];
  const searchInp = document.getElementById('logsSearchInput');
  const query = searchInp ? searchInp.value.trim().toLowerCase() : '';
  const level = (typeof logsSeverityFilter === 'string' && logsSeverityFilter) ? logsSeverityFilter : 'all';

  return allLines.filter(line => {
    const text = String(line || '');
    const upper = text.toUpperCase();
    if (level === 'error') {
      if (!upper.includes('[ERROR]') && !upper.includes('ERROR') && !upper.includes('TRACEBACK') && !upper.includes('EXCEPTION')) {
        return false;
      }
    } else if (level === 'warn') {
      if (
        !upper.includes('[WARNING]') &&
        !upper.includes('WARNING') &&
        !upper.includes('[ERROR]') &&
        !upper.includes('ERROR') &&
        !upper.includes('TRACEBACK') &&
        !upper.includes('EXCEPTION')
      ) {
        return false;
      }
    }
    if (query && !text.toLowerCase().includes(query)) {
      return false;
    }
    return true;
  });
}

function renderLogsOutput(lines) {
  const pre = document.getElementById('serverLogsPre');
  const countEl = document.getElementById('logsMatchCount');
  if (!pre) return;
  const allLines = Array.isArray(lines) ? lines : [];
  if (allLines.length === 0) {
    pre.textContent = 'No log entries recorded yet.';
    if (countEl) countEl.textContent = '0 log lines loaded.';
    return;
  }
  const filtered = getFilteredLogLines(allLines);
  if (countEl) {
    countEl.textContent = filtered.length === allLines.length
      ? `Showing all ${allLines.length} lines`
      : `Showing ${filtered.length} of ${allLines.length} lines`;
  }
  if (filtered.length === 0) {
    pre.textContent = 'No log entries match the current filter.';
    return;
  }
  const wasNearBottom = (pre.scrollHeight - pre.scrollTop - pre.clientHeight) < 36;
  pre.textContent = filtered.join('\n');
  if (wasNearBottom || !pre.dataset.hasRendered) {
    pre.scrollTop = pre.scrollHeight;
    pre.dataset.hasRendered = '1';
  }
}

function formatFolderHealthSummary(item) {
  const parts = [];
  const videos = Number(item.video_count || 0);
  const audio = Number(item.audio_count || 0);
  const subs = Number(item.subtitle_count || 0);
  const playlists = Number(item.playlist_count || 0);
  if (videos > 0) parts.push(`${videos} video${videos === 1 ? '' : 's'}`);
  if (audio > 0) parts.push(`${audio} audio`);
  if (playlists > 0) parts.push(`${playlists} playlist${playlists === 1 ? '' : 's'}`);
  if (subs > 0) parts.push(`${subs} sub${subs === 1 ? '' : 's'}`);
  if (item.truncated) {
    return (parts.length > 0 ? parts.join(' • ') : '1,000+ items') + '+';
  }
  if (parts.length === 0) {
    return item.dir_count > 0 ? `${item.dir_count} subfolder${item.dir_count === 1 ? '' : 's'} • Empty` : 'Empty';
  }
  return parts.join(' • ');
}

function renderAllowedMediaFolders(folders, foldersStatus = null) {
  const container = document.getElementById('vlcMediaFoldersList');
  if (!container) return;
  const items = (Array.isArray(foldersStatus) && foldersStatus.length > 0)
    ? foldersStatus.map(entry => ({
        path: String((entry && entry.path) || ''),
        exists: entry && entry.exists !== false,
        video_count: Number((entry && entry.video_count) || 0),
        audio_count: Number((entry && entry.audio_count) || 0),
        subtitle_count: Number((entry && entry.subtitle_count) || 0),
        playlist_count: Number((entry && entry.playlist_count) || 0),
        dir_count: Number((entry && entry.dir_count) || 0),
        total_media_count: Number((entry && entry.total_media_count) || 0),
        truncated: Boolean(entry && entry.truncated)
      })).filter(entry => entry.path)
    : (folders || []).map(path => ({
        path: String(path || ''),
        exists: true,
        video_count: 0,
        audio_count: 0,
        subtitle_count: 0,
        playlist_count: 0,
        dir_count: 0,
        total_media_count: 0,
        truncated: false
      })).filter(entry => entry.path);

  const foldersSig = items.length === 0
    ? 'empty'
    : items.map(it => `${it.path}|${it.exists ? 1 : 0}|${it.video_count}|${it.audio_count}|${it.subtitle_count}|${it.playlist_count}|${it.dir_count}|${it.truncated ? 1 : 0}`).join('\n');
  if (container.dataset.foldersSig === foldersSig) return;
  container.dataset.foldersSig = foldersSig;
  container.innerHTML = '';
  if (items.length === 0) {
    const empty = document.createElement('div');
    empty.className = 'media-folder-empty';
    empty.textContent = 'No media folders pinned yet.';
    container.appendChild(empty);
    return;
  }
  items.forEach(item => {
    const row = document.createElement('div');
    row.className = 'media-folder-row' + (item.exists ? '' : ' is-missing');

    const meta = document.createElement('div');
    meta.className = 'media-folder-meta';

    const label = document.createElement('span');
    label.className = 'media-folder-path';
    label.textContent = item.path;
    meta.appendChild(label);

    if (!item.exists) {
      const warnBadge = document.createElement('span');
      warnBadge.className = 'badge badge-amber';
      warnBadge.textContent = 'Missing on disk';
      warnBadge.title = 'This folder was not found on disk. Reconnect the drive or remove it.';
      meta.appendChild(warnBadge);
    } else if (Array.isArray(foldersStatus)) {
      const healthChip = document.createElement('span');
      const isEmptyFolder = item.total_media_count === 0 && item.subtitle_count === 0;
      healthChip.className = 'media-folder-health' + (isEmptyFolder ? ' is-empty' : '');
      healthChip.textContent = formatFolderHealthSummary(item);
      meta.appendChild(healthChip);
    }

    const btn = document.createElement('button');
    btn.type = 'button';
    btn.className = 'btn btn-danger btn-sm';
    btn.textContent = 'Remove';
    btn.setAttribute('aria-label', `Remove folder ${item.path}`);
    btn.addEventListener('click', () => removeMediaFolder(item.path));

    row.append(meta, btn);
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
