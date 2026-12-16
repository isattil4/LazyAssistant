let dismissedNetworkAlertKey = null;
let helpModalPreviouslyFocused = null;

function getFirewallPowerShellCommand(portVal, udpVal) {
  const tcp = Number(portVal) || (currentState && currentState.port) || 5000;
  const udp = Number(udpVal) || 5001;
  return `New-NetFirewallRule -DisplayName "Lazy Assistant Companion" -Direction Inbound -Protocol TCP -LocalPort ${tcp} -Action Allow; New-NetFirewallRule -DisplayName "Lazy Assistant Discovery" -Direction Inbound -Protocol UDP -LocalPort ${udp} -Action Allow`;
}

function copyFirewallRuleCommand() {
  const check = currentState && currentState.network_check ? currentState.network_check : null;
  const tcp = (check && check.port) || (currentState && currentState.port) || 5000;
  const udp = (check && check.udp_discovery_port) || 5001;
  copyTextWithFallback(getFirewallPowerShellCommand(tcp, udp), 'Firewall PowerShell command');
}

function setGuideStepBadge(badgeId, cls, label) {
  const el = document.getElementById(badgeId);
  if (!el) return;
  el.className = `badge ${cls} guide-step-badge`;
  el.textContent = label;
}

function updateHelpGuideChecklist(data) {
  const state = data || currentState;
  if (!state) return;
  const check = state.network_check || null;
  if (check) {
    const ov = String(check.overall || 'ok').toLowerCase();
    setGuideStepBadge(
      'guideStep1Badge',
      ov === 'error' ? 'badge-rose' : (ov === 'warn' ? 'badge-amber' : 'badge-emerald'),
      ov === 'error' ? 'Action Needed' : (ov === 'warn' ? 'Warning' : 'Ready')
    );
  } else {
    setGuideStepBadge('guideStep1Badge', 'badge-guest', 'Pending');
  }

  const vlc = state.vlc || {};
  const folders = Array.isArray(state.vlc_media_folders) ? state.vlc_media_folders : [];
  if (vlc.skipped) {
    setGuideStepBadge('guideStep2Badge', 'badge-guest', 'Skipped');
  } else if (vlc.running && folders.length > 0) {
    setGuideStepBadge('guideStep2Badge', 'badge-emerald', 'Ready');
  } else if (vlc.has_password || vlc.running) {
    setGuideStepBadge('guideStep2Badge', 'badge-amber', folders.length === 0 ? 'Add Folders' : 'Start VLC');
  } else {
    setGuideStepBadge('guideStep2Badge', 'badge-amber', 'Setup Needed');
  }

  const clients = Array.isArray(state.clients) ? state.clients : [];
  if (clients.length > 0) {
    setGuideStepBadge(
      'guideStep3Badge',
      'badge-emerald',
      `${clients.length} Paired`
    );
  } else {
    setGuideStepBadge('guideStep3Badge', 'badge-guest', 'Not Paired');
  }

  const autostart = state.autostart || {};
  if (!autostart.supported) {
    setGuideStepBadge('guideStep4Badge', 'badge-guest', 'Optional');
  } else if (autostart.enabled) {
    setGuideStepBadge('guideStep4Badge', 'badge-emerald', 'Autostart On');
  } else {
    setGuideStepBadge('guideStep4Badge', 'badge-guest', 'Manual Start');
  }
}

function updateHelpModalLiveStatus(check) {
  const badge = document.getElementById('helpLiveBadge');
  const summaryEl = document.getElementById('helpLiveSummary');
  const portVal = (check && check.port) || (currentState && currentState.port) || 5000;
  const udpVal = (check && check.udp_discovery_port) || 5001;
  ['helpGuidePort', 'faqTcpPort'].forEach(id => {
    const el = document.getElementById(id);
    if (el) el.textContent = String(portVal);
  });
  ['helpGuideUdpPort', 'faqUdpPort'].forEach(id => {
    const el = document.getElementById(id);
    if (el) el.textContent = String(udpVal);
  });
  const faqCmd = document.getElementById('faqFirewallCmdCode');
  if (faqCmd) faqCmd.textContent = getFirewallPowerShellCommand(portVal, udpVal);

  const overall = check ? String(check.overall || 'ok').toLowerCase() : 'unknown';
  ['helpBtnAlertDot', 'navNetworkAlertDot'].forEach(dotId => {
    const dot = document.getElementById(dotId);
    if (!dot) return;
    if (overall === 'error' || overall === 'warn') {
      dot.className = (dotId === 'helpBtnAlertDot' ? 'help-btn-dot ' : 'nav-alert-dot ') + (overall === 'error' ? 'is-error' : 'is-warn');
    } else {
      dot.className = (dotId === 'helpBtnAlertDot' ? 'help-btn-dot' : 'nav-alert-dot') + ' is-hidden';
    }
  });

  if (!badge || !summaryEl) return;
  if (!check) {
    badge.className = 'badge badge-guest';
    badge.textContent = 'Checking';
    summaryEl.textContent = 'Run a reachability check to verify your LAN adapter, port, and firewall.';
    return;
  }
  badge.className = 'badge ' + (
    overall === 'error' ? 'badge-rose' : (overall === 'warn' ? 'badge-amber' : 'badge-emerald')
  );
  badge.textContent = overall === 'error' ? 'Issue Detected' : (overall === 'warn' ? 'Warning' : 'Ready');
  summaryEl.textContent = check.summary || 'LAN reachability check complete.';
}

function renderNetworkAlertBanner(check) {
  const banner = document.getElementById('networkAlertBanner');
  const titleEl = document.getElementById('networkAlertTitle');
  const textEl = document.getElementById('networkAlertText');
  if (!banner || !titleEl || !textEl) return;

  if (!check) {
    setElementVisible(banner, false);
    return;
  }
  const overall = String(check.overall || 'ok').toLowerCase();
  if (overall !== 'error' && overall !== 'warn') {
    dismissedNetworkAlertKey = null;
    setElementVisible(banner, false);
    return;
  }

  const issueKey = `${overall}|${check.summary || ''}`;
  if (dismissedNetworkAlertKey === issueKey) {
    setElementVisible(banner, false);
    return;
  }
  if (dismissedNetworkAlertKey && dismissedNetworkAlertKey !== issueKey) {
    dismissedNetworkAlertKey = null;
  }

  banner.className = 'banner ' + (overall === 'error' ? 'banner-rose' : 'banner-amber');
  titleEl.textContent = overall === 'error'
    ? 'Reachability Issue Detected:'
    : 'Firewall & Reachability Notice:';
  const firstHint = (Array.isArray(check.hints) && check.hints.length > 0) ? check.hints[0] : '';
  textEl.textContent = firstHint || check.summary || 'Check your network adapter and firewall settings.';
  setElementVisible(banner, true);
}

function dismissNetworkAlert() {
  const check = currentState && currentState.network_check ? currentState.network_check : null;
  if (check) {
    dismissedNetworkAlertKey = `${String(check.overall || 'ok').toLowerCase()}|${check.summary || ''}`;
  }
  setElementVisible(document.getElementById('networkAlertBanner'), false);
}

function renderNetworkCheck(check) {
  const resultBox = document.getElementById('networkCheckResult');
  const metricPill = document.getElementById('metricNetworkHealth');
  updateHelpModalLiveStatus(check);
  if (currentState) updateHelpGuideChecklist(currentState);
  renderNetworkAlertBanner(check);
  if (!check) {
    setElementVisible(resultBox, false);
    setElementVisible(metricPill, false);
    return;
  }

  const overall = String(check.overall || 'ok').toLowerCase();
  if (metricPill) {
    if (overall === 'error' || overall === 'warn') {
      metricPill.textContent = overall === 'error' ? 'Reachability issue' : 'Firewall unconfirmed';
      metricPill.className = 'stat-substatus ' + (overall === 'error' ? 'is-error' : 'is-warn');
      setElementVisible(metricPill, true);
    } else {
      metricPill.textContent = '';
      setElementVisible(metricPill, false);
    }
  }

  if (!resultBox) return;
  resultBox.innerHTML = '';
  resultBox.className = 'network-check-box ' + (
    overall === 'error' ? 'is-error' : (overall === 'warn' ? 'is-warn' : 'is-ok')
  );

  const summaryRow = document.createElement('div');
  summaryRow.className = 'network-check-summary';
  const badge = document.createElement('span');
  badge.className = 'badge ' + (
    overall === 'error' ? 'badge-rose' : (overall === 'warn' ? 'badge-amber' : 'badge-emerald')
  );
  badge.textContent = overall === 'error' ? 'Issue Detected' : (overall === 'warn' ? 'Warning' : 'Reachable');

  const summaryText = document.createElement('span');
  summaryText.textContent = check.summary || 'Network check complete.';
  summaryRow.append(badge, summaryText);
  resultBox.appendChild(summaryRow);

  const pillsRow = document.createElement('div');
  pillsRow.className = 'network-check-pills';

  const makeCheckPill = (label, okState, warnText = null) => {
    const p = document.createElement('span');
    p.className = 'chip network-check-chip';
    if (warnText !== null) {
      p.textContent = `${label}: ${warnText}`;
    } else {
      p.textContent = `${label}: ${okState ? 'OK' : 'Check'}`;
    }
    return p;
  };

  pillsRow.appendChild(makeCheckPill('Adapter', Boolean(check.adapter_ok)));
  pillsRow.appendChild(makeCheckPill('Port ' + (check.port || '-'), Boolean(check.server_port_ok)));
  if (check.udp_discovery_ok !== null && check.udp_discovery_ok !== undefined) {
    pillsRow.appendChild(makeCheckPill('UDP ' + (check.udp_discovery_port || 5001), Boolean(check.udp_discovery_ok)));
  }
  if (check.vlc_port_ok !== null && check.vlc_port_ok !== undefined) {
    pillsRow.appendChild(makeCheckPill('VLC Bridge', Boolean(check.vlc_port_ok)));
  }
  const fwMap = {
    allowed: 'Allowed',
    blocked: 'Blocked',
    not_configured: 'Not Confirmed',
    unsupported: 'N/A',
    unknown: 'Unknown'
  };
  pillsRow.appendChild(makeCheckPill('Firewall', false, fwMap[check.firewall_status] || check.firewall_status || 'Unknown'));
  resultBox.appendChild(pillsRow);

  if (Array.isArray(check.hints) && check.hints.length > 0) {
    const hintsList = document.createElement('ul');
    hintsList.className = 'network-check-hints';
    check.hints.forEach(h => {
      const li = document.createElement('li');
      li.textContent = h;
      hintsList.appendChild(li);
    });
    resultBox.appendChild(hintsList);
  } else if (check.firewall_detail) {
    const detail = document.createElement('div');
    detail.className = 'network-check-detail';
    detail.textContent = check.firewall_detail;
    resultBox.appendChild(detail);
  }

  if (check.firewall_status === 'not_configured' || check.firewall_status === 'blocked') {
    const cmdBox = document.createElement('div');
    cmdBox.className = 'fw-cmd-box';
    const cmdHead = document.createElement('div');
    cmdHead.className = 'fw-cmd-head';
    const cmdLabel = document.createElement('span');
    cmdLabel.textContent = 'Windows PowerShell firewall rule (Admin):';
    const copyBtn = document.createElement('button');
    copyBtn.type = 'button';
    copyBtn.className = 'btn btn-secondary btn-sm';
    copyBtn.textContent = 'Copy Command';
    copyBtn.addEventListener('click', copyFirewallRuleCommand);
    cmdHead.append(cmdLabel, copyBtn);

    const cmdCode = document.createElement('code');
    cmdCode.className = 'fw-cmd-code mono';
    cmdCode.textContent = getFirewallPowerShellCommand(check.port, check.udp_discovery_port);
    cmdBox.append(cmdHead, cmdCode);
    resultBox.appendChild(cmdBox);
  }

  setElementVisible(resultBox, true);
}

async function runNetworkReachabilityCheck(force = true) {
  const btn = document.getElementById('btnRunNetworkCheck');
  const origText = btn ? btn.textContent : 'Test Firewall & Reachability';
  if (force) {
    dismissedNetworkAlertKey = null;
  }
  if (btn) {
    btn.disabled = true;
    btn.textContent = 'Testing...';
  }
  try {
    const url = force ? '/api/web/network/check?force=1' : '/api/web/network/check';
    const result = await postJsonAction(url, {}, 'Failed to run LAN & firewall check.');
    if (result && result.network_check) {
      if (currentState) currentState.network_check = result.network_check;
      renderNetworkCheck(result.network_check);
      const ov = result.network_check.overall;
      if (ov === 'ok') {
        showToast('LAN reachability check passed.');
      } else if (ov === 'warn') {
        showToast('LAN endpoint reachable; check firewall notice.');
      } else {
        showToast(result.network_check.summary || 'LAN reachability check found an issue.', true);
      }
    }
  } finally {
    if (btn) {
      btn.disabled = false;
      btn.textContent = origText;
    }
  }
}

function setHelpModalTab(tab) {
  const isFaq = tab === 'faq';
  const guideTab = document.getElementById('tabHelpGuide');
  const faqTab = document.getElementById('tabHelpFaq');
  const guidePanel = document.getElementById('helpGuidePanel');
  const faqPanel = document.getElementById('helpFaqPanel');

  if (guideTab) {
    guideTab.classList.toggle('active', !isFaq);
    guideTab.setAttribute('aria-selected', !isFaq ? 'true' : 'false');
    guideTab.setAttribute('tabindex', !isFaq ? '0' : '-1');
  }
  if (faqTab) {
    faqTab.classList.toggle('active', isFaq);
    faqTab.setAttribute('aria-selected', isFaq ? 'true' : 'false');
    faqTab.setAttribute('tabindex', isFaq ? '0' : '-1');
  }
  setElementVisible(guidePanel, !isFaq);
  setElementVisible(faqPanel, isFaq);
}

function filterFaqItems(rawQuery) {
  const query = String(rawQuery || '').trim().toLowerCase();
  const list = document.getElementById('faqList');
  const emptyEl = document.getElementById('faqEmptyState');
  if (!list) return;
  let visibleCount = 0;
  list.querySelectorAll('details.faq-item').forEach(item => {
    const text = (item.textContent || '').toLowerCase();
    const match = !query || text.includes(query);
    setElementVisible(item, match);
    if (match) {
      visibleCount += 1;
      if (query) item.open = true;
    }
  });
  setElementVisible(emptyEl, visibleCount === 0);
}

function _onHelpModalKeyDown(ev) {
  const backdrop = document.getElementById('helpModal');
  if (!backdrop || !backdrop.classList.contains('open')) return;
  const confirmBackdrop = document.getElementById('confirmModal');
  if (confirmBackdrop && confirmBackdrop.classList.contains('open')) return;

  if (ev.key === 'Escape') {
    ev.preventDefault();
    closeHelpModal();
    return;
  }
  if (ev.key === 'Tab') {
    const dialog = backdrop.querySelector('.modal-dialog');
    const scope = dialog || backdrop;
    const focusables = Array.from(
      scope.querySelectorAll('button:not([disabled]), input:not([disabled]), summary, a[href], [tabindex]:not([tabindex="-1"])')
    ).filter(el => el.offsetParent !== null);
    if (focusables.length === 0) return;
    const first = focusables[0];
    const last = focusables[focusables.length - 1];
    if (ev.shiftKey && document.activeElement === first) {
      ev.preventDefault();
      last.focus();
    } else if (!ev.shiftKey && document.activeElement === last) {
      ev.preventDefault();
      first.focus();
    }
  }
}

function _onHelpModalBackdropClick(ev) {
  const backdrop = document.getElementById('helpModal');
  if (ev.target === backdrop) {
    closeHelpModal();
  }
}

function openHelpModal(tab = 'guide', initialFaqQuery = '') {
  const backdrop = document.getElementById('helpModal');
  if (!backdrop) return;
  helpModalPreviouslyFocused = document.activeElement;
  updateHelpModalLiveStatus(currentState && currentState.network_check ? currentState.network_check : null);
  updateHelpGuideChecklist(currentState);
  setHelpModalTab(tab);

  const searchInp = document.getElementById('faqSearchInput');
  if (searchInp) {
    searchInp.value = initialFaqQuery || '';
    filterFaqItems(searchInp.value);
  }

  backdrop.classList.add('open');
  document.body.classList.add('modal-open');
  backdrop.removeEventListener('click', _onHelpModalBackdropClick);
  backdrop.addEventListener('click', _onHelpModalBackdropClick);
  document.removeEventListener('keydown', _onHelpModalKeyDown);
  document.addEventListener('keydown', _onHelpModalKeyDown);

  setTimeout(() => {
    if (tab === 'faq' && searchInp) {
      searchInp.focus();
    } else {
      const closeBtn = document.getElementById('helpModalCloseBtn');
      if (closeBtn) closeBtn.focus();
    }
  }, 20);
}

function closeHelpModal(restoreFocus = true) {
  const backdrop = document.getElementById('helpModal');
  if (!backdrop) return;
  backdrop.classList.remove('open');
  document.body.classList.remove('modal-open');
  backdrop.removeEventListener('click', _onHelpModalBackdropClick);
  document.removeEventListener('keydown', _onHelpModalKeyDown);
  if (restoreFocus && helpModalPreviouslyFocused && typeof helpModalPreviouslyFocused.focus === 'function') {
    try { helpModalPreviouslyFocused.focus(); } catch (_) {}
  }
  helpModalPreviouslyFocused = null;
}

function jumpFromHelpModal(targetId) {
  closeHelpModal(false);
  jumpToSection(targetId);
}

async function runReachabilityFromHelpModal() {
  jumpFromHelpModal('adapterCard');
  await runNetworkReachabilityCheck(true);
  const resultBox = document.getElementById('networkCheckResult');
  if (resultBox && !resultBox.classList.contains('is-hidden')) {
    resultBox.scrollIntoView({ behavior: 'smooth', block: 'nearest' });
    resultBox.classList.add('result-highlight');
    setTimeout(() => resultBox.classList.remove('result-highlight'), 1800);
  }
}

async function updateGuestAutoExpirePolicy(rawDays) {
  const sel = document.getElementById('guestExpireSelect');
  const days = Number(rawDays || 0);
  if (sel) sel.disabled = true;
  try {
    const result = await postJsonAction(
      '/api/web/security/guest-policy',
      { guest_auto_expire_days: days },
      'Failed to update guest expiration policy.',
      true
    );
    if (result) {
      const msg = days > 0
        ? `Idle guest devices will auto-expire after ${days} days.`
        : 'Guest auto-expiration disabled.';
      showToast(msg);
      await fetchState();
    }
  } finally {
    if (sel) sel.disabled = false;
  }
}

async function revokeAllGuests() {
  const guests = (currentState && Array.isArray(currentState.clients))
    ? currentState.clients.filter(c => c && c.role !== 'admin')
    : [];
  const count = guests.length;
  if (count === 0) {
    showToast('No guest devices are currently paired.');
    return;
  }
  const ok = await showConfirmModal({
    title: 'Revoke All Guest Devices',
    message: `Remove access for all ${count} guest device${count === 1 ? '' : 's'}? Paired admin devices will remain connected.`,
    confirmText: `Revoke ${count} Guest${count === 1 ? '' : 's'}`,
    danger: true
  });
  if (!ok) return;
  const result = await postJsonAction('/api/web/clients/revoke-guests', {}, 'Failed to revoke guest devices.', true);
  if (result) {
    showToast(`Revoked ${result.revoked_count || 0} guest device(s).`);
    await fetchState();
  }
}

async function exportServerConfig() {
  const chk = document.getElementById('chkExportSecrets');
  const includeSecrets = Boolean(chk && chk.checked);
  if (includeSecrets) {
    const ok = await showConfirmModal({
      title: 'Export Backup With Secrets',
      message: 'This JSON file will contain your Master Auth Token, Admin PIN, and VLC HTTP password in plain text. Store it securely.',
      confirmText: 'Download With Secrets',
      danger: true
    });
    if (!ok) return;
  }
  const url = '/api/web/config/export?download=1' + (includeSecrets ? '&include_secrets=1' : '');
  window.location.href = url;
  showToast(includeSecrets ? 'Downloading config backup (with secrets).' : 'Downloading config backup.');
}

function triggerImportServerConfig() {
  const inp = document.getElementById('configImportFileInput');
  if (!inp) return;
  inp.value = '';
  inp.click();
}

async function handleConfigImportFileChange(event) {
  const file = event && event.target && event.target.files ? event.target.files[0] : null;
  if (!file) return;
  let parsed = null;
  try {
    const rawText = await file.text();
    parsed = JSON.parse(rawText);
  } catch (_) {
    showToast('Selected file is not valid JSON.', true);
    return;
  }
  if (!parsed || typeof parsed !== 'object' || parsed.schema !== 'lazyass_server_config_v1') {
    showToast('Unsupported backup file format (expected lazyass_server_config_v1).', true);
    return;
  }
  const hasSecrets = Boolean(parsed.secrets && typeof parsed.secrets === 'object');
  const exportedStr = parsed.exported_at
    ? new Date(Number(parsed.exported_at) * 1000).toLocaleString()
    : 'unknown date';
  const ok = await showConfirmModal({
    title: 'Restore Server Configuration',
    message: `Restore settings exported on ${exportedStr}${hasSecrets ? ' (includes auth token, PIN & VLC password)' : ' (settings only, keeps current credentials)'}?`,
    confirmText: 'Restore Backup',
    danger: hasSecrets
  });
  if (!ok) return;

  const result = await postJsonAction('/api/web/config/import', parsed, 'Failed to restore server configuration.', true);
  if (result) {
    const applied = Array.isArray(result.applied_keys) ? result.applied_keys.length : 0;
    const warnings = Array.isArray(result.warnings) ? result.warnings : [];
    showToast(`Restored ${applied} configuration setting${applied === 1 ? '' : 's'}.`);
    if (warnings.length > 0) {
      setTimeout(() => showToast(warnings[0], true), 450);
    }
    await fetchState(true);
  }
}
