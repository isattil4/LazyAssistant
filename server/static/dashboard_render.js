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

function _appendLogSpan(parent, className, text) {
  if (!text) return;
  const span = document.createElement('span');
  span.className = className;
  span.textContent = text;
  parent.appendChild(span);
}

function _classifyLogLevel(rawLevel) {
  const upper = String(rawLevel || '').toUpperCase();
  if (upper === 'ERROR' || upper === 'CRITICAL' || upper === 'FATAL') return 'error';
  if (upper === 'WARNING' || upper === 'WARN') return 'warn';
  if (upper === 'DEBUG') return 'debug';
  if (upper === 'INFO') return 'info';
  return '';
}

function _buildColoredLogLine(rawLine) {
  const text = String(rawLine || '');
  const lineEl = document.createElement('span');
  lineEl.className = 'log-line';

  // Common companion formats:
  // "22:02:05 [INFO] [Tag] message" or "2026-01-01 12:00:00,123 [INFO] [Tag] message"
  const structuredMatch = text.match(/^((?:\d{4}-\d{2}-\d{2}[ T])?\d{2}:\d{2}:\d{2}(?:[.,]\d+)?)\s+(\[?(?:INFO|WARNING|WARN|ERROR|CRITICAL|FATAL|DEBUG)\]?)(.*)$/i);
  if (structuredMatch) {
    const ts = structuredMatch[1];
    const lvlToken = structuredMatch[2];
    const cleanLvl = lvlToken.replace(/[\[\]]/g, '');
    const levelKind = _classifyLogLevel(cleanLvl);
    if (levelKind === 'warn') lineEl.classList.add('is-warn');
    if (levelKind === 'error') lineEl.classList.add('is-error');

    _appendLogSpan(lineEl, 'log-ts', ts + ' ');
    _appendLogSpan(lineEl, 'log-lvl ' + (levelKind ? `log-lvl-${levelKind}` : 'log-msg'), lvlToken);

    const rest = structuredMatch[3] || '';
    const tagMatch = rest.match(/^(\s+\[[^\]]+\])(.*)$/);
    if (tagMatch) {
      _appendLogSpan(lineEl, 'log-tag', tagMatch[1]);
      _appendLogSpan(lineEl, 'log-msg', tagMatch[2]);
    } else {
      _appendLogSpan(lineEl, 'log-msg', rest);
    }
    return lineEl;
  }

  const bracketLevelMatch = text.match(/^(\[(?:INFO|WARNING|WARN|ERROR|CRITICAL|FATAL|DEBUG)\])(.*)$/i);
  if (bracketLevelMatch) {
    const lvlToken = bracketLevelMatch[1];
    const levelKind = _classifyLogLevel(lvlToken.replace(/[\[\]]/g, ''));
    if (levelKind === 'warn') lineEl.classList.add('is-warn');
    if (levelKind === 'error') lineEl.classList.add('is-error');
    _appendLogSpan(lineEl, 'log-lvl ' + (levelKind ? `log-lvl-${levelKind}` : 'log-msg'), lvlToken);
    _appendLogSpan(lineEl, 'log-msg', bracketLevelMatch[2] || '');
    return lineEl;
  }

  const upper = text.toUpperCase();
  if (upper.includes('[ERROR]') || upper.includes('TRACEBACK') || upper.includes('EXCEPTION') || /\bERROR\b/.test(upper)) {
    lineEl.classList.add('is-error');
    _appendLogSpan(lineEl, 'log-lvl-error', text);
  } else if (upper.includes('[WARNING]') || /\bWARNING\b|\bWARN\b/.test(upper)) {
    lineEl.classList.add('is-warn');
    _appendLogSpan(lineEl, 'log-lvl-warn', text);
  } else {
    _appendLogSpan(lineEl, 'log-msg', text);
  }
  return lineEl;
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
  const frag = document.createDocumentFragment();
  filtered.forEach(line => {
    frag.appendChild(_buildColoredLogLine(line));
  });
  pre.replaceChildren(frag);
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

