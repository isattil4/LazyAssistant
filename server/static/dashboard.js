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
    closeWebEventSource();
  } else if (btn) {
    btn.disabled = false;
    btn.textContent = '1-Click Install';
  }
}

function togglePinVisibility() {
  toggleSecretVisibility('pinInput', 'btnRevealPin', 'pin');
}

async function toggleTokenVisibility() {
  const inp = document.getElementById('tokenInput');
  const btn = document.getElementById('btnRevealToken');
  if (!secretRevealed.token) {
    if (inp && !inp.value && currentState && currentState.has_auth_token) {
      if (btn) btn.disabled = true;
      try {
        const val = await revealSecretValue('token');
        if (val === null) return;
        inp.value = val;
      } finally {
        if (btn) btn.disabled = false;
      }
    }
    toggleSecretVisibility('tokenInput', 'btnRevealToken', 'token');
  } else {
    toggleSecretVisibility('tokenInput', 'btnRevealToken', 'token');
    if (inp) {
      inp.value = '';
      inp.placeholder = (currentState && currentState.has_auth_token)
        ? '•••••••••••••••• (click Reveal)'
        : 'Not generated';
    }
  }
}

async function copyMasterToken() {
  const inp = document.getElementById('tokenInput');
  if (inp && inp.value) {
    copyTextWithFallback(inp.value, 'Master Token');
    return;
  }
  const val = await revealSecretValue('token');
  if (val !== null) {
    copyTextWithFallback(val, 'Master Token');
  }
}

function showShutdownCompletedScreen() {
  document.body.textContent = '';
  const wrap = document.createElement('div');
  wrap.className = 'shutdown-screen';
  const box = document.createElement('div');
  const h2 = document.createElement('h2');
  h2.className = 'shutdown-title';
  h2.textContent = 'Server shut down safely';
  const p = document.createElement('p');
  p.className = 'shutdown-subtitle';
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
  closeWebEventSource();
  showShutdownCompletedScreen();
}

function stopLogsAutoRefreshTimer() {
  if (logsAutoRefreshTimer) {
    clearInterval(logsAutoRefreshTimer);
    logsAutoRefreshTimer = null;
  }
}

function toggleLogsAutoRefresh(enabled) {
  stopLogsAutoRefreshTimer();
  if (!enabled) return;
  const details = document.getElementById('logsCardDetails');
  if (details && details.open) {
    loadServerLogs();
  }
  logsAutoRefreshTimer = setInterval(() => {
    const det = document.getElementById('logsCardDetails');
    if (!document.hidden && det && det.open) {
      loadServerLogs();
    }
  }, 3000);
}

function onLogsToggle(isOpen) {
  if (isOpen) {
    loadServerLogs();
    const toggle = document.getElementById('logsAutoRefreshToggle');
    if (toggle && toggle.checked) {
      toggleLogsAutoRefresh(true);
    }
  } else {
    stopLogsAutoRefreshTimer();
  }
}

function applyLogsFilter() {
  renderLogsOutput(lastLogsLines);
}

function setLogsSeverityFilter(level) {
  logsSeverityFilter = (level === 'warn' || level === 'error') ? level : 'all';
  document.querySelectorAll('.level-pill').forEach(btn => {
    const active = btn.getAttribute('data-log-level') === logsSeverityFilter;
    btn.classList.toggle('active', active);
    btn.setAttribute('aria-pressed', active ? 'true' : 'false');
  });
  applyLogsFilter();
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
    const dirEl = document.getElementById('logsDirPath');
    if (dirEl && data.log_dir) {
      dirEl.textContent = data.log_dir;
    }
    lastLogsLines = Array.isArray(data.lines) ? data.lines : [];
    renderLogsOutput(lastLogsLines);
  } catch (e) {
    showToast('Error loading logs: ' + e, true);
  }
}

async function openLogsFolder() {
  const result = await postJsonAction('/api/web/logs/open-folder', {}, 'Failed to open logs folder.');
  if (result) {
    showToast('Opened logs folder on PC.');
  }
}

function copyServerLogs() {
  if (!lastLogsLines.length) {
    showToast('Load logs first before copying.', true);
    return;
  }
  const filtered = typeof getFilteredLogLines === 'function' ? getFilteredLogLines(lastLogsLines) : lastLogsLines;
  const targetLines = filtered.length ? filtered : lastLogsLines;
  copyTextWithFallback(targetLines.join('\n'), 'Server logs');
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

function wireTablistKeyboard(containerSelector, onSelectTab) {
  const tabs = Array.from(document.querySelectorAll(`${containerSelector} .qr-tab[role="tab"]`));
  tabs.forEach((tab, idx) => {
    tab.addEventListener('keydown', ev => {
      if (ev.key !== 'ArrowLeft' && ev.key !== 'ArrowRight' && ev.key !== 'Home' && ev.key !== 'End') return;
      ev.preventDefault();
      let nextIdx = idx;
      if (ev.key === 'ArrowRight') nextIdx = (idx + 1) % tabs.length;
      if (ev.key === 'ArrowLeft') nextIdx = (idx - 1 + tabs.length) % tabs.length;
      if (ev.key === 'Home') nextIdx = 0;
      if (ev.key === 'End') nextIdx = tabs.length - 1;
      const targetTab = tabs[nextIdx];
      if (!targetTab) return;
      onSelectTab(targetTab);
      targetTab.focus();
    });
  });
}

function initDashboardAccessibilityAndNav() {
  wireTablistKeyboard('#pairingCard', targetTab => setQrRole(targetTab.id === 'tabGuest' ? 'guest' : 'admin'));
  wireTablistKeyboard('#helpModal', targetTab => setHelpModalTab(targetTab.id === 'tabHelpFaq' ? 'faq' : 'guide'));

  if (typeof IntersectionObserver !== 'undefined') {
    const sections = ['pairingCard', 'adapterCard', 'securityCard', 'vlcCard', 'devicesCard', 'updatesCard', 'logsCard']
      .map(id => document.getElementById(id))
      .filter(Boolean);
    if (sections.length > 0) {
      window.addEventListener('scroll', () => {
        const observer = new IntersectionObserver(entries => {
          if (window.scrollY <= 10) return;
          const top = entries
            .filter(e => e.isIntersecting)
            .sort((a, b) => b.intersectionRatio - a.intersectionRatio)[0];
          if (top && top.target && top.target.id) {
            setActiveQuickNav(top.target.id);
          }
        }, { rootMargin: '-18% 0px -65% 0px', threshold: [0.1, 0.35] });
        sections.forEach(sec => observer.observe(sec));
      }, { passive: true, once: true });
    }
  }
}

document.addEventListener('visibilitychange', () => {
  if (document.hidden) {
    stopPolling();
    closeWebEventSource();
  } else {
    fetchState();
    startWebEventStream();
    startPolling();
  }
});

window.addEventListener('hashchange', highlightPairingCardFromHash);

window.addEventListener('beforeunload', () => {
  stopLogsAutoRefreshTimer();
  stopPolling();
  closeWebEventSource();
});

function initDashboardEventDelegation() {
  const clickHandlers = {
    openHelpModal: el => openHelpModal(el.dataset.tab || 'guide', el.dataset.faqQuery || ''),
    closeHelpModal: () => closeHelpModal(),
    setHelpModalTab: el => setHelpModalTab(el.dataset.tab || 'guide'),
    runReachabilityFromHelpModal: () => runReachabilityFromHelpModal(),
    jumpFromHelpModal: el => jumpFromHelpModal(el.dataset.target || ''),
    shutdownServer: () => shutdownServer(),
    dismissIpAlert: () => dismissIpAlert(),
    runNetworkReachabilityCheck: () => runNetworkReachabilityCheck(true),
    dismissNetworkAlert: () => dismissNetworkAlert(),
    cancelWebPowerTimer: () => cancelWebPowerTimer(),
    cancelWebVlcEndAction: () => cancelWebVlcEndAction(),
    skipVlcSetup: () => skipVlcSetup(),
    refreshQrCode: () => refreshQrCode(),
    setQrRole: el => setQrRole(el.dataset.role || 'admin'),
    copyManualPairingField: el => copyManualPairingField(el.dataset.field || ''),
    togglePinVisibility: () => togglePinVisibility(),
    toggleTokenVisibility: () => toggleTokenVisibility(),
    copyMasterToken: () => copyMasterToken(),
    copyFieldValue: el => copyFieldValue(el.dataset.inputId || '', el.dataset.label || ''),
    applyAdapter: () => applyAdapter(),
    checkForUpdatesNow: () => checkForUpdatesNow(),
    installUpdateNow: () => installUpdateNow(),
    saveUpdateConfig: () => saveUpdateConfig(),
    openLogsFolder: () => openLogsFolder(),
    loadServerLogs: () => loadServerLogs(),
    copyServerLogs: () => copyServerLogs(),
    downloadServerLogs: () => downloadServerLogs(),
    randomizePin: () => randomizePin(),
    rotateToken: () => rotateToken(),
    toggleWebAutostart: () => toggleWebAutostart(),
    toggleGuestVlcOnly: () => toggleGuestVlcOnly(),
    exportServerConfig: () => exportServerConfig(),
    triggerImportServerConfig: () => triggerImportServerConfig(),
    autoconfigVlc: () => autoconfigVlc(),
    focusHttpVlc: () => focusHttpVlc(),
    closeExtraVlcWindows: () => closeExtraVlcWindows(),
    toggleVlcPasswordVisibility: () => toggleVlcPasswordVisibility(),
    copyVlcPassword: () => copyVlcPassword(),
    saveVlcConfig: () => saveVlcConfig(),
    pickAndAddMediaFolder: () => pickAndAddMediaFolder(),
    addMediaFolder: () => addMediaFolder(),
    revokeAllGuests: () => revokeAllGuests(),
    copyFirewallRuleCommand: () => copyFirewallRuleCommand()
  };

  document.addEventListener('click', ev => {
    const themeBtn = ev.target.closest('[data-theme-choice]');
    if (themeBtn) {
      setThemePreference(themeBtn.dataset.themeChoice);
      return;
    }
    const jumpBtn = ev.target.closest('[data-jump-target]');
    if (jumpBtn) {
      jumpToSection(jumpBtn.dataset.jumpTarget);
      return;
    }
    const levelBtn = ev.target.closest('[data-log-level]');
    if (levelBtn) {
      setLogsSeverityFilter(levelBtn.dataset.logLevel);
      return;
    }
    const actionBtn = ev.target.closest('[data-action]');
    if (actionBtn) {
      const handler = clickHandlers[actionBtn.dataset.action];
      if (handler) handler(actionBtn);
    }
  });

  document.addEventListener('change', ev => {
    const target = ev.target.closest('[data-change]');
    if (!target) return;
    const action = target.dataset.change;
    if (action === 'saveUpdateConfig') saveUpdateConfig();
    else if (action === 'loadServerLogs') loadServerLogs();
    else if (action === 'toggleLogsAutoRefresh') toggleLogsAutoRefresh(target.checked);
    else if (action === 'updateGuestAutoExpirePolicy') updateGuestAutoExpirePolicy(target.value);
    else if (action === 'handleConfigImportFileChange') handleConfigImportFileChange(ev);
  });

  document.addEventListener('input', ev => {
    const target = ev.target.closest('[data-input]');
    if (!target) return;
    const action = target.dataset.input;
    if (action === 'applyLogsFilter') applyLogsFilter();
    else if (action === 'filterFaqItems') filterFaqItems(target.value);
  });

  const logsDetails = document.getElementById('logsCardDetails');
  if (logsDetails) {
    logsDetails.addEventListener('toggle', () => onLogsToggle(logsDetails.open));
  }
}

initThemePreference();
initDashboardEventDelegation();
initDashboardAccessibilityAndNav();
fetchState();
startWebEventStream();
startPolling();
setTimeout(highlightPairingCardFromHash, 150);
