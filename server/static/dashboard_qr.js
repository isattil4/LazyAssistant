function renderManualPairingDetails(data) {
  const hostEl = document.getElementById('manualHostVal');
  const portEl = document.getElementById('manualPortVal');
  const pinEl = document.getElementById('manualPinVal');
  if (hostEl) hostEl.textContent = (data && data.active_ip) || '-';
  if (portEl) portEl.textContent = (data && data.port) ? String(data.port) : '-';
  if (pinEl) {
    pinEl.textContent = secretRevealed.pin ? ((data && data.admin_pin) || '------') : '\u2022\u2022\u2022\u2022\u2022\u2022';
  }
}

function renderQrCode() {
  if (!currentState) return;
  const payloadStr = currentRole === 'admin' ? currentState.admin_qr : currentState.guest_qr;
  const qrDiv = document.getElementById('qrcode');
  if (!qrDiv) return;
  try {
    const qr = qrcode(0, 'M');
    qr.addData(payloadStr, 'Byte');
    qr.make();
    const count = qr.getModuleCount();
    const margin = 4;
    const cellSize = 8;
    const size = (count + margin * 2) * cellSize;
    const canvas = document.createElement('canvas');
    canvas.width = size;
    canvas.height = size;
    canvas.style.width = '100%';
    canvas.style.height = '100%';
    canvas.setAttribute('role', 'img');
    canvas.setAttribute('aria-label', 'Lazy Assistant pairing QR code');
    const ctx = canvas.getContext('2d');
    if (ctx) {
      ctx.fillStyle = '#ffffff';
      ctx.fillRect(0, 0, size, size);
      ctx.fillStyle = '#000000';
      for (let r = 0; r < count; r++) {
        for (let c = 0; c < count; c++) {
          if (qr.isDark(r, c)) {
            ctx.fillRect((c + margin) * cellSize, (r + margin) * cellSize, cellSize, cellSize);
          }
        }
      }
      qrDiv.replaceChildren(canvas);
    } else {
      qrDiv.textContent = 'Failed to render QR code';
    }
    qrInstance = qr;
  } catch (e) {
    console.error('QR render error:', e);
    qrDiv.textContent = 'Failed to generate QR code';
  }
}

function renderQrCountdownNow() {
  const badge = document.getElementById('qrExpiryBadge');
  const textEl = document.getElementById('qrExpiryText');
  const fillEl = document.getElementById('qrExpiryFill');
  if (!badge || !textEl) return;

  if (!qrExpiresAtLocalMs) {
    textEl.textContent = '--:--';
    badge.classList.remove('is-warning', 'is-expired');
    if (fillEl) {
      fillEl.style.width = '100%';
      fillEl.classList.remove('is-warning', 'is-expired');
    }
    return;
  }

  const totalTtlSec = Math.max(1, Number((currentState && currentState.qr_ttl_seconds) || 600));
  const remainingSec = Math.max(0, Math.ceil((qrExpiresAtLocalMs - Date.now()) / 1000));
  const pct = Math.max(0, Math.min(100, (remainingSec / totalTtlSec) * 100));

  if (remainingSec <= 0) {
    textEl.textContent = 'Refreshing…';
    badge.classList.remove('is-warning');
    badge.classList.add('is-expired');
    if (fillEl) {
      fillEl.style.width = '0%';
      fillEl.classList.remove('is-warning');
      fillEl.classList.add('is-expired');
    }
    if (!qrAutoRefreshTriggered && !document.hidden) {
      qrAutoRefreshTriggered = true;
      fetchState(true);
    }
    return;
  }

  const isWarning = remainingSec <= 60;
  textEl.textContent = formatCountdownMmSs(remainingSec);
  badge.classList.remove('is-expired');
  badge.classList.toggle('is-warning', isWarning);
  if (fillEl) {
    fillEl.style.width = `${pct.toFixed(1)}%`;
    fillEl.classList.remove('is-expired');
    fillEl.classList.toggle('is-warning', isWarning);
  }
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
