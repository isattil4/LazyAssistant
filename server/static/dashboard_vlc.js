function toggleVlcPasswordVisibility() {
  toggleSecretVisibility('vlcPasswordInput', 'btnRevealVlc', 'vlc');
}

function copyVlcPassword() {
  copyFieldValue('vlcPasswordInput', 'VLC password');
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
