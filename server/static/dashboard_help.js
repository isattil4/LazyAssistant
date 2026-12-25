let helpModalPreviouslyFocused = null;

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
