async function toggleVlcPasswordVisibility() {
  const inp = document.getElementById('vlcPasswordInput');
  const btn = document.getElementById('btnRevealVlc');
  if (!secretRevealed.vlc) {
    if (inp && !inp.value && currentState && currentState.vlc && currentState.vlc.has_password) {
      if (btn) btn.disabled = true;
      try {
        const val = await revealSecretValue('vlc_password');
        if (val === null) return;
        inp.value = val;
        inp.dataset.loadedSecret = '1';
      } finally {
        if (btn) btn.disabled = false;
      }
    }
    toggleSecretVisibility('vlcPasswordInput', 'btnRevealVlc', 'vlc');
  } else {
    toggleSecretVisibility('vlcPasswordInput', 'btnRevealVlc', 'vlc');
    if (inp && inp.dataset.loadedSecret === '1' && currentState && currentState.vlc && currentState.vlc.has_password) {
      inp.value = '';
      delete inp.dataset.loadedSecret;
      inp.placeholder = 'Saved (click Reveal or enter new)';
    }
  }
}

async function copyVlcPassword() {
  const inp = document.getElementById('vlcPasswordInput');
  if (inp && inp.value) {
    copyTextWithFallback(inp.value, 'VLC password');
    return;
  }
  if (currentState && currentState.vlc && currentState.vlc.has_password) {
    const val = await revealSecretValue('vlc_password');
    if (val !== null) {
      copyTextWithFallback(val, 'VLC password');
    }
    return;
  }
  copyTextWithFallback('', 'VLC password');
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
      if (alertDiv) {
        alertDiv.textContent = result.message || 'VLC successfully configured!';
        setElementVisible(alertDiv, true);
      }
      const pwdInp = document.getElementById('vlcPasswordInput');
      if (pwdInp) {
        pwdInp.value = result.password;
        pwdInp.type = 'text';
      }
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
  const pwd = document.getElementById('vlcPasswordInput').value.trim();
  const payload = { port };
  if (pwd) payload.password = pwd;
  const result = await postJsonAction('/api/web/vlc/config', payload, 'Failed to save VLC settings.');
  if (result) {
    showToast('VLC settings saved.');
    fetchState(true);
  }
}

async function skipVlcSetup() {
  const result = await postJsonAction('/api/web/vlc/skip', null, 'Failed to skip VLC setup.');
  if (result) {
    setElementVisible(document.getElementById('vlcAlertBanner'), false);
    fetchState();
    showToast('VLC setup skipped.');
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

async function cancelWebVlcEndAction() {
  const result = await postJsonAction('/api/web/vlc/end-action/cancel', null, 'Failed to cancel VLC finish timer.');
  if (result) {
    showToast('VLC finish timer cancelled.');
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
      const inp = document.getElementById('vlcMediaFolderInput');
      if (inp) inp.focus();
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

function renderVlcSection(vlc) {
  const vlcBanner = document.getElementById('vlcAlertBanner');
  const vlcSubtitle = document.getElementById('vlcStatusSubtitle');
  const metricVlc = document.getElementById('metricVlc');
  const vlcTile = document.getElementById('statTileVlc');
  const warnBox = document.getElementById('vlcInstanceWarningBox');
  const warnText = document.getElementById('vlcInstanceWarningText');
  const focusBtn = document.getElementById('btnFocusHttpVlc');
  const closeBtn = document.getElementById('btnCloseExtraVlc');

  if (!vlc.installed && !vlc.skipped) {
    setElementVisible(vlcBanner, true);
    if (vlcTile) {
      vlcTile.classList.remove('is-warn');
      vlcTile.classList.add('is-error');
    }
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
    if (vlcTile) {
      vlcTile.classList.remove('is-error');
      vlcTile.classList.add('is-warn');
    }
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
      if (vlcTile) vlcTile.classList.remove('is-warn', 'is-error');
      if (vlcSubtitle) {
        vlcSubtitle.textContent = `VLC HTTP Interface Active on port ${vlc.port}`;
        vlcSubtitle.style.color = 'var(--emerald-text)';
      }
      if (metricVlc) metricVlc.textContent = `Active :${vlc.port}`;
    } else if (vlc.installed) {
      if (vlcTile) {
        vlcTile.classList.remove('is-error');
        vlcTile.classList.add('is-warn');
      }
      if (vlcSubtitle) {
        vlcSubtitle.textContent = `VLC Installed • HTTP Interface Stopped on port ${vlc.port}`;
        vlcSubtitle.style.color = 'var(--amber-text)';
      }
      if (metricVlc) metricVlc.textContent = `Idle :${vlc.port}`;
    } else {
      if (vlcTile) vlcTile.classList.remove('is-warn', 'is-error');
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

