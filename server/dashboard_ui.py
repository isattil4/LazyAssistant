# Embedded HTML/CSS/JS template and inline SVG favicon for the localhost PC companion web dashboard.
"""Embedded web dashboard HTML template and inline SVG favicon."""

FAVICON_SVG = (
    '<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 64 64">'
    '<defs><linearGradient id="g" x1="0" y1="0" x2="1" y2="1">'
    '<stop offset="0%" stop-color="#06b6d4"/><stop offset="100%" stop-color="#3b82f6"/>'
    '</linearGradient></defs>'
    '<rect width="64" height="64" rx="16" fill="url(#g)"/>'
    '<path d="M36 12L18 36h13l-3 16 18-24H33z" fill="#ffffff"/>'
    '</svg>'
)

DASHBOARD_HTML_TEMPLATE = r"""<!DOCTYPE html>
<html lang="en">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<meta name="color-scheme" content="dark">
<title>Lazy Assistant - PC Companion Dashboard</title>
<link rel="icon" type="image/svg+xml" href="/favicon.ico">
<style>
:root {
  --bg: #060b14;
  --bg-glow: radial-gradient(900px 420px at 15% -5%, rgba(6, 182, 212, 0.14), transparent 65%),
             radial-gradient(750px 380px at 88% 0%, rgba(59, 130, 246, 0.12), transparent 60%);
  --card: rgba(15, 23, 42, 0.86);
  --card-solid: #0f172a;
  --card-elevated: #172238;
  --input-bg: #0b1322;
  --border: rgba(148, 163, 184, 0.16);
  --border-strong: rgba(148, 163, 184, 0.28);
  --border-focus: #22d3ee;
  --text-main: #f1f5f9;
  --text-sub: #94a3b8;
  --text-muted: #64748b;
  --primary: #06b6d4;
  --primary-bright: #22d3ee;
  --primary-hover: #0891b2;
  --emerald: #10b981;
  --emerald-soft: rgba(16, 185, 129, 0.14);
  --amber: #f59e0b;
  --amber-soft: rgba(245, 158, 11, 0.14);
  --rose: #ef4444;
  --rose-soft: rgba(239, 68, 68, 0.14);
  --radius-lg: 18px;
  --radius-md: 12px;
  --radius-sm: 9px;
  --shadow-card: 0 18px 40px -18px rgba(0, 0, 0, 0.72), inset 0 1px 0 rgba(255, 255, 255, 0.04);
}
* { box-sizing: border-box; margin: 0; padding: 0; }
body {
  min-height: 100vh;
  background-color: var(--bg);
  background-image: var(--bg-glow);
  background-attachment: fixed;
  color: var(--text-main);
  font-family: 'Inter', -apple-system, BlinkMacSystemFont, 'Segoe UI', Roboto, Helvetica, Arial, sans-serif;
  -webkit-font-smoothing: antialiased;
  line-height: 1.5;
  padding: 28px 22px 48px;
}
.container { max-width: 1180px; margin: 0 auto; }

/* Header */
header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 16px 20px;
  background: rgba(15, 23, 42, 0.78);
  backdrop-filter: blur(14px);
  -webkit-backdrop-filter: blur(14px);
  border: 1px solid var(--border);
  border-radius: var(--radius-lg);
  margin-bottom: 20px;
  flex-wrap: wrap;
  gap: 16px;
  box-shadow: var(--shadow-card);
}
.header-left { display: flex; align-items: center; gap: 14px; }
.logo-icon {
  width: 44px; height: 44px; border-radius: 13px;
  background: linear-gradient(135deg, #06b6d4 0%, #3b82f6 100%);
  display: flex; align-items: center; justify-content: center;
  color: #fff;
  box-shadow: 0 8px 20px -4px rgba(6, 182, 212, 0.45);
  flex-shrink: 0;
}
h1 {
  font-size: 18px;
  font-weight: 700;
  letter-spacing: -0.02em;
  color: #fff;
  margin: 0;
}
.subtitle {
  font-size: 12.5px;
  color: var(--text-sub);
  margin-top: 2px;
  font-variant-numeric: tabular-nums;
}
.header-badges { display: flex; align-items: center; gap: 10px; flex-wrap: wrap; }
.pill {
  display: inline-flex;
  align-items: center;
  gap: 7px;
  padding: 6px 12px;
  border-radius: 9999px;
  font-size: 12px;
  font-weight: 600;
  white-space: nowrap;
}
.status-pill {
  background: var(--emerald-soft);
  border: 1px solid rgba(16, 185, 129, 0.34);
  color: #34d399;
}
.status-dot {
  width: 8px; height: 8px; border-radius: 50%;
  background: #34d399;
  box-shadow: 0 0 0 0 rgba(52, 211, 153, 0.65);
  animation: pulseDot 2.2s infinite;
}
@keyframes pulseDot {
  0% { box-shadow: 0 0 0 0 rgba(52, 211, 153, 0.65); }
  70% { box-shadow: 0 0 0 7px rgba(52, 211, 153, 0); }
  100% { box-shadow: 0 0 0 0 rgba(52, 211, 153, 0); }
}
.localhost-badge {
  background: rgba(6, 182, 212, 0.11);
  border: 1px solid rgba(34, 211, 238, 0.28);
  color: var(--primary-bright);
}

/* Telemetry Summary Strip */
.stats-strip {
  display: grid;
  grid-template-columns: repeat(4, 1fr);
  gap: 14px;
  margin-bottom: 20px;
}
@media (max-width: 920px) { .stats-strip { grid-template-columns: repeat(2, 1fr); } }
@media (max-width: 520px) { .stats-strip { grid-template-columns: 1fr; } }
.stat-tile {
  background: var(--card);
  border: 1px solid var(--border);
  border-radius: 14px;
  padding: 14px 16px;
  display: flex;
  align-items: center;
  gap: 12px;
  box-shadow: var(--shadow-card);
}
.stat-icon {
  width: 36px; height: 36px; border-radius: 10px;
  background: rgba(34, 211, 238, 0.1);
  border: 1px solid rgba(34, 211, 238, 0.2);
  color: var(--primary-bright);
  display: flex; align-items: center; justify-content: center;
  flex-shrink: 0;
}
.stat-icon.emerald { background: var(--emerald-soft); border-color: rgba(16,185,129,0.28); color: #34d399; }
.stat-icon.amber { background: var(--amber-soft); border-color: rgba(245,158,11,0.28); color: #fbbf24; }
.stat-icon.blue { background: rgba(59,130,246,0.14); border-color: rgba(59,130,246,0.28); color: #60a5fa; }
.stat-label { font-size: 11px; text-transform: uppercase; letter-spacing: 0.06em; color: var(--text-muted); font-weight: 600; }
.stat-value {
  font-size: 14.5px; font-weight: 700; color: #fff;
  margin-top: 1px; font-variant-numeric: tabular-nums;
  white-space: nowrap; overflow: hidden; text-overflow: ellipsis;
}

/* Alert Banners */
.banner {
  border-radius: 14px;
  padding: 14px 18px;
  margin-bottom: 18px;
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 14px;
  font-size: 13.5px;
  flex-wrap: wrap;
}
.banner-content { display: flex; align-items: center; gap: 10px; }
.banner-amber { background: var(--amber-soft); border: 1px solid rgba(245, 158, 11, 0.36); color: #fde68a; }
.banner-cyan { background: rgba(6, 182, 212, 0.14); border: 1px solid rgba(34, 211, 238, 0.4); color: #cffafe; }
.banner-rose { background: var(--rose-soft); border: 1px solid rgba(239, 68, 68, 0.38); color: #fecaca; }
.banner-actions { display: flex; gap: 8px; align-items: center; flex-wrap: wrap; }

/* Main Grid */
.grid { display: grid; grid-template-columns: 1fr 1.08fr; gap: 20px; align-items: start; }
.col-stack { display: flex; flex-direction: column; gap: 20px; min-width: 0; }
@media (max-width: 920px) { .grid { grid-template-columns: 1fr; } }

.card {
  background: var(--card);
  backdrop-filter: blur(12px);
  -webkit-backdrop-filter: blur(12px);
  border: 1px solid var(--border);
  border-radius: var(--radius-lg);
  padding: 22px;
  box-shadow: var(--shadow-card);
  transition: border-color 0.2s ease;
  min-width: 0;
}
.card:hover { border-color: var(--border-strong); }
.card.card-highlight {
  border-color: var(--primary-bright);
  box-shadow: 0 0 0 2px rgba(34, 211, 238, 0.25), var(--shadow-card);
}
.autostart-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  padding: 12px 14px;
  margin-top: 14px;
  margin-bottom: 10px;
  border-radius: var(--radius-md);
  background: rgba(11, 19, 34, 0.72);
  border: 1px solid var(--border);
  flex-wrap: wrap;
}
.autostart-title { font-size: 13px; font-weight: 700; color: #f8fafc; }
.autostart-sub { font-size: 12px; color: var(--text-sub); margin-top: 2px; }

.card-header {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 12px;
  margin-bottom: 18px;
  padding-bottom: 14px;
  border-bottom: 1px solid rgba(148, 163, 184, 0.1);
}
.card-title-row { display: flex; align-items: center; gap: 10px; }
.card-icon {
  width: 32px; height: 32px; border-radius: 9px;
  background: rgba(148, 163, 184, 0.1);
  border: 1px solid rgba(148, 163, 184, 0.16);
  color: var(--primary-bright);
  display: flex; align-items: center; justify-content: center;
  flex-shrink: 0;
}
.card-title { font-size: 15.5px; font-weight: 700; color: #fff; letter-spacing: -0.01em; }
.card-subtitle { font-size: 12.5px; color: var(--text-sub); margin-top: 2px; }

/* QR Section */
.qr-tab-bar {
  display: grid;
  grid-template-columns: 1fr 1fr;
  background: var(--input-bg);
  border: 1px solid var(--border);
  border-radius: 11px;
  padding: 4px;
  gap: 4px;
  margin-bottom: 16px;
}
.qr-tab {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  gap: 7px;
  padding: 9px 12px;
  border-radius: 8px;
  font-size: 13px;
  font-weight: 600;
  cursor: pointer;
  border: none;
  background: transparent;
  color: var(--text-sub);
  transition: all 0.18s ease;
  white-space: nowrap;
}
.qr-tab:hover { color: #fff; }
.qr-tab.active {
  background: linear-gradient(135deg, #06b6d4 0%, #22d3ee 100%);
  color: #04101d;
  box-shadow: 0 4px 14px rgba(6, 182, 212, 0.35);
}

.qr-stage {
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  padding: 18px;
  border-radius: 18px;
  background: radial-gradient(circle at center, rgba(6, 182, 212, 0.09), rgba(11, 19, 34, 0.65));
  border: 1px dashed rgba(34, 211, 238, 0.25);
  margin-bottom: 14px;
}
.qr-container {
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  background: #ffffff;
  padding: 16px;
  border-radius: 16px;
  max-width: 100%;
  box-shadow: 0 20px 40px -12px rgba(0, 0, 0, 0.7), 0 0 0 1px rgba(255, 255, 255, 0.15);
}
#qrcode {
  width: 340px;
  max-width: 100%;
  aspect-ratio: 1 / 1;
  display: flex;
  align-items: center;
  justify-content: center;
  background: #ffffff;
}
#qrcode svg {
  width: 100%;
  height: 100%;
  display: block;
}
.info-chips { display: flex; flex-wrap: wrap; gap: 8px; justify-content: center; }
.chip {
  background: var(--input-bg);
  border: 1px solid var(--border);
  padding: 5px 10px;
  border-radius: 8px;
  font-size: 12px;
  font-family: ui-monospace, SFMono-Regular, Menlo, Consolas, monospace;
  color: var(--text-sub);
}
.chip strong { color: #f8fafc; font-weight: 600; }
.helper-note {
  text-align: center;
  margin-top: 12px;
  font-size: 12.5px;
  color: var(--text-sub);
}

/* Forms & Inputs */
.form-group { margin-bottom: 16px; }
.form-group:last-of-type { margin-bottom: 12px; }
label {
  display: flex;
  align-items: center;
  justify-content: space-between;
  font-size: 11.5px;
  font-weight: 700;
  color: var(--text-sub);
  text-transform: uppercase;
  letter-spacing: 0.06em;
  margin-bottom: 7px;
}
.label-hint { font-weight: 500; text-transform: none; letter-spacing: 0; color: var(--text-muted); font-size: 11.5px; }

select, input[type="text"], input[type="password"], input[type="number"] {
  width: 100%;
  min-width: 0;
  flex: 1;
  background: var(--input-bg);
  border: 1px solid var(--border);
  border-radius: var(--radius-sm);
  padding: 10px 13px;
  color: #f8fafc;
  font-size: 13.5px;
  outline: none;
  transition: border-color 0.18s ease, box-shadow 0.18s ease;
}
input[type="password"], input[type="text"].mono {
  font-family: ui-monospace, SFMono-Regular, Menlo, Consolas, monospace;
  letter-spacing: 0.03em;
}
select:focus, input:focus {
  border-color: var(--border-focus);
  box-shadow: 0 0 0 3px rgba(34, 211, 238, 0.14);
}
.input-with-button {
  display: flex;
  gap: 8px;
  align-items: stretch;
  flex-wrap: nowrap;
}
@media (max-width: 560px) {
  .input-with-button { flex-wrap: wrap; }
  .input-with-button input, .input-with-button select { flex: 1 1 100%; }
}

/* Buttons */
.btn {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  gap: 6px;
  padding: 9px 14px;
  border-radius: var(--radius-sm);
  font-size: 12.5px;
  font-weight: 600;
  cursor: pointer;
  border: 1px solid transparent;
  transition: all 0.15s ease;
  white-space: nowrap;
  flex-shrink: 0;
  text-decoration: none;
}
.btn:active { transform: translateY(1px); }
.btn:disabled { opacity: 0.6; cursor: not-allowed; }
.btn-primary {
  background: linear-gradient(135deg, #06b6d4 0%, #22d3ee 100%);
  color: #04101d;
  box-shadow: 0 4px 14px -2px rgba(6, 182, 212, 0.38);
}
.btn-primary:hover { filter: brightness(1.07); }
.btn-secondary {
  background: var(--card-elevated);
  color: var(--text-main);
  border-color: var(--border);
}
.btn-secondary:hover { background: #21304d; border-color: var(--border-strong); }
.btn-danger {
  background: var(--rose-soft);
  color: #fda4af;
  border-color: rgba(239, 68, 68, 0.34);
}
.btn-danger:hover { background: rgba(239, 68, 68, 0.24); color: #fff; }
.btn-sm { padding: 7px 11px; font-size: 12px; }

/* VLC Callout */
.vlc-spotlight {
  background: linear-gradient(135deg, rgba(6, 182, 212, 0.12), rgba(59, 130, 246, 0.08));
  border: 1px solid rgba(34, 211, 238, 0.26);
  border-radius: var(--radius-md);
  padding: 14px;
  margin-bottom: 16px;
}
.vlc-spotlight-row {
  display: flex;
  justify-content: space-between;
  align-items: center;
  gap: 12px;
  flex-wrap: wrap;
}
.vlc-grid {
  display: grid;
  grid-template-columns: 110px 1fr;
  gap: 10px;
  margin-bottom: 12px;
}
@media (max-width: 560px) { .vlc-grid { grid-template-columns: 1fr; } }

details.manual-guide {
  font-size: 12.5px;
  color: var(--text-sub);
  border-top: 1px solid rgba(148, 163, 184, 0.12);
  padding-top: 12px;
  margin-top: 8px;
}
details.manual-guide summary {
  cursor: pointer;
  color: var(--primary-bright);
  font-weight: 600;
  list-style: none;
  display: flex;
  align-items: center;
  gap: 6px;
}
details.manual-guide summary::-webkit-details-marker { display: none; }
details.manual-guide ol { margin-left: 18px; margin-top: 8px; line-height: 1.7; }

.live-indicator {
  font-size: 12px;
  color: var(--text-sub);
  display: flex;
  align-items: center;
  gap: 8px;
}
.live-indicator-dot {
  width: 7px; height: 7px; border-radius: 50%;
  background: var(--emerald);
  box-shadow: 0 0 8px var(--emerald);
  flex-shrink: 0;
}

/* Table */
.table-wrap {
  overflow-x: auto;
  border: 1px solid var(--border);
  border-radius: var(--radius-md);
  background: rgba(11, 19, 34, 0.55);
}
table { width: 100%; border-collapse: collapse; font-size: 13px; }
th {
  text-align: left;
  padding: 11px 14px;
  color: var(--text-muted);
  font-size: 11px;
  font-weight: 700;
  letter-spacing: 0.06em;
  text-transform: uppercase;
  border-bottom: 1px solid var(--border);
  background: rgba(23, 34, 56, 0.65);
}
td { padding: 12px 14px; border-bottom: 1px solid rgba(148, 163, 184, 0.08); color: var(--text-main); }
tr:last-child td { border-bottom: none; }
tbody tr:hover td { background: rgba(30, 41, 59, 0.35); }
.badge {
  display: inline-flex; align-items: center;
  padding: 3px 9px; border-radius: 9999px;
  font-size: 11px; font-weight: 700; text-transform: uppercase; letter-spacing: 0.04em;
}
.badge-admin { background: rgba(6, 182, 212, 0.16); color: #38bdf8; border: 1px solid rgba(6, 182, 212, 0.35); }
.badge-guest { background: rgba(148, 163, 184, 0.14); color: #cbd5e1; border: 1px solid rgba(148, 163, 184, 0.28); }
.text-success { color: #34d399; font-weight: 600; }
.text-muted { color: var(--text-muted); }

/* Toast Stack */
.toast-container {
  position: fixed;
  right: 20px;
  bottom: 20px;
  z-index: 9999;
  display: flex;
  flex-direction: column;
  gap: 8px;
  pointer-events: none;
}
.toast {
  pointer-events: auto;
  display: flex;
  align-items: center;
  gap: 9px;
  min-width: 240px;
  max-width: 360px;
  padding: 11px 15px;
  border-radius: 12px;
  background: rgba(15, 23, 42, 0.96);
  border: 1px solid rgba(34, 211, 238, 0.35);
  color: #f8fafc;
  font-size: 13px;
  font-weight: 500;
  box-shadow: 0 18px 36px rgba(0, 0, 0, 0.6);
  animation: toastIn 0.2s ease-out;
}
.toast.toast-error { border-color: rgba(239, 68, 68, 0.5); color: #fecaca; }
@keyframes toastIn {
  from { opacity: 0; transform: translateY(8px) scale(0.98); }
  to { opacity: 1; transform: translateY(0) scale(1); }
}
</style>
</head>
<body>
<div class="container">
  <header>
    <div class="header-left">
      <div class="logo-icon" aria-hidden="true">
        <svg width="22" height="22" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.4" stroke-linecap="round" stroke-linejoin="round"><polygon points="13 2 3 14 12 14 11 22 21 10 12 10 13 2"/></svg>
      </div>
      <div>
        <h1>Lazy Assistant Companion</h1>
        <div class="subtitle" id="headerSubtitle">Initializing companion runtime...</div>
      </div>
    </div>
    <div class="header-badges">
      <div class="pill status-pill"><span class="status-dot"></span> Active &amp; Listening</div>
      <div class="pill localhost-badge">
        <svg width="13" height="13" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.2" stroke-linecap="round" stroke-linejoin="round"><rect x="3" y="11" width="18" height="11" rx="2"/><path d="M7 11V7a5 5 0 0 1 10 0v4"/></svg>
        Localhost Admin
      </div>
      <button class="btn btn-danger btn-sm" onclick="shutdownServer()">
        <svg width="13" height="13" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.2" stroke-linecap="round" stroke-linejoin="round"><path d="M18.36 6.64a9 9 0 1 1-12.73 0"/><line x1="12" y1="2" x2="12" y2="12"/></svg>
        Shut Down
      </button>
    </div>
  </header>

  <div class="stats-strip">
    <div class="stat-tile">
      <div class="stat-icon" aria-hidden="true">
        <svg width="17" height="17" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"><path d="M5 12.55a11 11 0 0 1 14.08 0"/><path d="M1.42 9a16 16 0 0 1 21.16 0"/><path d="M8.53 16.11a6 6 0 0 1 6.95 0"/><line x1="12" y1="20" x2="12.01" y2="20"/></svg>
      </div>
      <div style="min-width:0;">
        <div class="stat-label">Host Endpoint</div>
        <div class="stat-value" id="metricEndpoint">-</div>
      </div>
    </div>
    <div class="stat-tile">
      <div class="stat-icon emerald" aria-hidden="true">
        <svg width="17" height="17" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"><path d="M12 22s8-4 8-10V5l-8-3-8 3v7c0 6 8 10 8 10z"/></svg>
      </div>
      <div style="min-width:0;">
        <div class="stat-label">Transport &amp; Auth</div>
        <div class="stat-value">TLS 1.2+ &bull; HMAC</div>
      </div>
    </div>
    <div class="stat-tile">
      <div class="stat-icon amber" aria-hidden="true">
        <svg width="17" height="17" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"><polygon points="5 3 19 12 5 21 5 3"/></svg>
      </div>
      <div style="min-width:0;">
        <div class="stat-label">VLC Bridge</div>
        <div class="stat-value" id="metricVlc">Checking...</div>
      </div>
    </div>
    <div class="stat-tile">
      <div class="stat-icon blue" aria-hidden="true">
        <svg width="17" height="17" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"><rect x="5" y="2" width="14" height="20" rx="2"/><line x1="12" y1="18" x2="12.01" y2="18"/></svg>
      </div>
      <div style="min-width:0;">
        <div class="stat-label">Connected Clients</div>
        <div class="stat-value"><span id="activeDeviceCount">0</span> active</div>
      </div>
    </div>
  </div>

  <div id="ipAlertBanner" class="banner banner-amber" style="display:none;">
    <div class="banner-content">
      <svg width="18" height="18" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.2" stroke-linecap="round" stroke-linejoin="round"><path d="M10.29 3.86L1.82 18a2 2 0 0 0 1.71 3h16.94a2 2 0 0 0 1.71-3L13.71 3.86a2 2 0 0 0-3.42 0z"/><line x1="12" y1="9" x2="12" y2="13"/><line x1="12" y1="17" x2="12.01" y2="17"/></svg>
      <div>
        <strong>Network IP Shift Detected:</strong>
        <span id="ipAlertText">Your host IP address changed. The pairing QR code and configuration have automatically updated.</span>
      </div>
    </div>
    <div class="banner-actions">
      <button class="btn btn-secondary btn-sm" onclick="dismissIpAlert()">Dismiss</button>
    </div>
  </div>

  <div id="powerTimerBanner" class="banner banner-rose" style="display:none;">
    <div class="banner-content">
      <svg width="18" height="18" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.2" stroke-linecap="round" stroke-linejoin="round"><path d="M18.36 6.64a9 9 0 1 1-12.73 0"/><line x1="12" y1="2" x2="12" y2="12"/></svg>
      <div>
        <strong id="powerTimerTitle">Scheduled Power Action:</strong>
        <span id="powerTimerText">Executing soon...</span>
      </div>
    </div>
    <div class="banner-actions">
      <button class="btn btn-danger btn-sm" id="btnCancelPowerTimer" onclick="cancelWebPowerTimer()">Cancel Timer</button>
    </div>
  </div>

  <div id="vlcEndActionBanner" class="banner banner-amber" style="display:none;">
    <div class="banner-content">
      <svg width="18" height="18" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.2" stroke-linecap="round" stroke-linejoin="round"><circle cx="12" cy="12" r="10"/><polyline points="12 6 12 12 16 14"/></svg>
      <div>
        <strong id="vlcEndActionTitle">VLC Finish Timer Active:</strong>
        <span id="vlcEndActionText">Monitoring VLC playback...</span>
      </div>
    </div>
    <div class="banner-actions">
      <button class="btn btn-danger btn-sm" onclick="cancelWebVlcEndAction()">Cancel Finish Timer</button>
    </div>
  </div>

  <div id="vlcAlertBanner" class="banner banner-rose" style="display:none;">
    <div class="banner-content">
      <svg width="18" height="18" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.2" stroke-linecap="round" stroke-linejoin="round"><circle cx="12" cy="12" r="10"/><line x1="12" y1="8" x2="12" y2="12"/><line x1="12" y1="16" x2="12.01" y2="16"/></svg>
      <div>
        <strong>VLC Media Player Not Detected:</strong>
        <span>VLC is required for remote media playback control. Install VLC or skip setup.</span>
      </div>
    </div>
    <div class="banner-actions">
      <a href="https://www.videolan.org/vlc/" target="_blank" rel="noopener noreferrer" class="btn btn-primary btn-sm">Download VLC</a>
      <button class="btn btn-secondary btn-sm" onclick="skipVlcSetup()">Skip VLC Setup</button>
      <button class="btn btn-danger btn-sm" onclick="shutdownServer()">Shut Down</button>
    </div>
  </div>

  <div class="grid">
    <div class="col-stack">
      <div class="card" id="pairingCard">
        <div class="card-header">
          <div class="card-title-row">
            <div class="card-icon" aria-hidden="true">
              <svg width="16" height="16" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"><rect x="3" y="3" width="7" height="7"/><rect x="14" y="3" width="7" height="7"/><rect x="3" y="14" width="7" height="7"/><path d="M14 14h3v3h-3z"/><path d="M17 17h4v4h-4z"/></svg>
            </div>
            <div>
              <div class="card-title">Scan &amp; Go Pairing QR</div>
              <div class="card-subtitle">Auto-configures Host IP, Port, HTTPS, Tokens &amp; Role</div>
            </div>
          </div>
          <button class="btn btn-secondary btn-sm" onclick="refreshQrCode()" title="Generate a fresh QR signature now">
            <svg width="13" height="13" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.2" stroke-linecap="round" stroke-linejoin="round"><polyline points="23 4 23 10 17 10"/><path d="M20.49 15a9 9 0 1 1-2.12-9.36L23 10"/></svg>
            Refresh QR
          </button>
        </div>

        <div class="qr-tab-bar">
          <button class="qr-tab active" id="tabAdmin" onclick="setQrRole('admin')">
            <svg width="14" height="14" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.2" stroke-linecap="round" stroke-linejoin="round"><path d="M12 22s8-4 8-10V5l-8-3-8 3v7c0 6 8 10 8 10z"/></svg>
            Admin (Full Access)
          </button>
          <button class="qr-tab" id="tabGuest" onclick="setQrRole('guest')">
            <svg width="14" height="14" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.2" stroke-linecap="round" stroke-linejoin="round"><path d="M17 21v-2a4 4 0 0 0-4-4H5a4 4 0 0 0-4 4v2"/><circle cx="9" cy="7" r="4"/><path d="M23 21v-2a4 4 0 0 0-3-3.87"/><path d="M16 3.13a4 4 0 0 1 0 7.75"/></svg>
            Guest (Media Only)
          </button>
        </div>

        <div class="qr-stage">
          <div class="qr-container">
            <div id="qrcode"></div>
          </div>
        </div>

        <div class="info-chips">
          <div class="chip">Host: <strong id="chipHost">-</strong></div>
          <div class="chip">Port: <strong id="chipPort">-</strong></div>
          <div class="chip">Transport: <strong>HTTPS</strong></div>
          <div class="chip">Auth: <strong>HMAC-SHA256</strong></div>
        </div>

        <div class="helper-note">
          Open the Lazy Assistant mobile app and tap <strong>Scan QR</strong> to import this profile instantly.
        </div>
      </div>

      <div class="card">
        <div class="card-header">
          <div class="card-title-row">
            <div class="card-icon" aria-hidden="true">
              <svg width="16" height="16" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"><circle cx="12" cy="12" r="10"/><line x1="2" y1="12" x2="22" y2="12"/><path d="M12 2a15.3 15.3 0 0 1 4 10 15.3 15.3 0 0 1-4 10 15.3 15.3 0 0 1-4-10 15.3 15.3 0 0 1 4-10z"/></svg>
            </div>
            <div>
              <div class="card-title">Network Adapter Selection</div>
              <div class="card-subtitle">Physical interfaces prioritized with Wi-Fi first</div>
            </div>
          </div>
        </div>

        <div class="form-group">
          <label for="adapterSelect">Active Host Interface / IP</label>
          <div class="input-with-button">
            <select id="adapterSelect"></select>
            <button class="btn btn-primary" onclick="applyAdapter()">Apply</button>
          </div>
        </div>

        <div class="live-indicator">
          <span class="live-indicator-dot"></span>
          <span>Live dashboard stream &amp; dynamic IP monitor active.</span>
        </div>
      </div>
    </div>

    <div class="col-stack">
      <div class="card">
        <div class="card-header">
          <div class="card-title-row">
            <div class="card-icon" aria-hidden="true">
              <svg width="16" height="16" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"><path d="M21 2l-2 2m-7.61 7.61a5.5 5.5 0 1 1-7.778 7.778 5.5 5.5 0 0 1 7.777-7.777zm0 0L15.5 7.5m0 0l3 3L22 7l-3-3m-3.5 3.5L19 4"/></svg>
            </div>
            <div>
              <div class="card-title">Security &amp; Access Controls</div>
              <div class="card-subtitle">HMAC token rotation and 4-digit admin pairing PIN</div>
            </div>
          </div>
        </div>

        <div class="form-group">
          <label for="pinInput">
            <span>4-Digit Admin Pairing PIN</span>
            <span class="label-hint">Used for PIN pairing</span>
          </label>
          <div class="input-with-button">
            <input type="password" id="pinInput" class="mono" value="__INITIAL_PIN__" readonly>
            <button class="btn btn-secondary btn-sm" id="btnRevealPin" onclick="togglePinVisibility()">Reveal</button>
            <button class="btn btn-secondary btn-sm" onclick="copyFieldValue('pinInput', 'Admin PIN')">Copy</button>
            <button class="btn btn-secondary btn-sm" onclick="randomizePin()">Randomize</button>
          </div>
        </div>

        <div class="form-group">
          <label for="tokenInput">
            <span>Master Authentication Token</span>
            <span class="label-hint">48-char hex secret</span>
          </label>
          <div class="input-with-button">
            <input type="password" id="tokenInput" class="mono" value="__INITIAL_TOKEN__" readonly>
            <button class="btn btn-secondary btn-sm" id="btnRevealToken" onclick="toggleTokenVisibility()">Reveal</button>
            <button class="btn btn-secondary btn-sm" onclick="copyFieldValue('tokenInput', 'Master Token')">Copy</button>
            <button class="btn btn-primary btn-sm" onclick="rotateToken()">Rotate Token</button>
          </div>
        </div>

        <div class="autostart-row">
          <div>
            <div class="autostart-title">Launch at Login</div>
            <div class="autostart-sub" id="autostartSubtitle">Checking startup registration...</div>
          </div>
          <button class="btn btn-secondary btn-sm" id="btnToggleAutostart" onclick="toggleWebAutostart()">Checking...</button>
        </div>

        <div style="font-size: 12px; color: var(--text-muted);">
          All mobile client requests require valid bearer tokens and timestamped HMAC-SHA256 signatures.
        </div>
      </div>

      <div class="card">
        <div class="card-header">
          <div class="card-title-row">
            <div class="card-icon" aria-hidden="true">
              <svg width="16" height="16" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"><rect x="2" y="2" width="20" height="20" rx="2.18"/><line x1="7" y1="2" x2="7" y2="22"/><line x1="17" y1="2" x2="17" y2="22"/><line x1="2" y1="12" x2="22" y2="12"/></svg>
            </div>
            <div>
              <div class="card-title">VLC Remote Connection Setup</div>
              <div class="card-subtitle" id="vlcStatusSubtitle">Detecting VLC status...</div>
            </div>
          </div>
        </div>

        <div class="vlc-spotlight">
          <div class="vlc-spotlight-row">
            <div>
              <div style="font-weight: 700; color: var(--primary-bright); font-size: 13px;">Automatic 1-Click VLC Setup</div>
              <div style="font-size: 12px; color: var(--text-sub); margin-top: 2px;">
                Generates a secure password and configures VLC Lua HTTP automatically.
              </div>
            </div>
            <button class="btn btn-primary btn-sm" onclick="autoconfigVlc()" id="btnAutoconfigVlc">Auto-Configure VLC</button>
          </div>
          <div id="vlcAutoconfigAlert" style="display: none; margin-top: 10px; font-size: 12px; padding: 8px 10px; border-radius: 8px; background: var(--emerald-soft); border: 1px solid rgba(16,185,129,0.4); color: #6ee7b7;"></div>
        </div>

        <div class="vlc-grid">
          <div class="form-group" style="margin-bottom: 0;">
            <label for="vlcPortInput">HTTP Port</label>
            <input type="number" id="vlcPortInput" value="8080">
          </div>
          <div class="form-group" style="margin-bottom: 0;">
            <label for="vlcPasswordInput">HTTP Password</label>
            <div class="input-with-button">
              <input type="password" id="vlcPasswordInput" placeholder="Password from VLC / Auto-config">
              <button class="btn btn-secondary btn-sm" id="btnRevealVlc" onclick="toggleVlcPasswordVisibility()">Reveal</button>
              <button class="btn btn-secondary btn-sm" onclick="copyVlcPassword()">Copy</button>
            </div>
          </div>
        </div>

        <div style="display: flex; justify-content: flex-end; margin-bottom: 12px; gap: 8px;">
          <button class="btn btn-secondary btn-sm" onclick="saveVlcConfig()">Save Custom Settings</button>
        </div>

        <div style="border-top: 1px solid var(--border); padding-top: 14px; margin-bottom: 10px;">
          <div style="display: flex; align-items: center; justify-content: space-between; gap: 10px; margin-bottom: 8px; flex-wrap: wrap;">
            <div>
              <label class="field-label" style="margin-bottom: 2px;">Allowed Media Folders (Phone Browser)</label>
              <div style="font-size: 12px; color: var(--text-muted);">
                Only folders explicitly selected here can be browsed or played from your phone.
              </div>
            </div>
            <button type="button" class="btn btn-secondary btn-sm" id="btnPickMediaFolder" onclick="pickAndAddMediaFolder()">Select Folder...</button>
          </div>
          <div class="input-group" id="vlcMediaFolderFallback" style="display: none; margin-bottom: 8px;">
            <input type="text" id="vlcMediaFolderInput" placeholder="e.g. D:\Movies or /home/user/Videos" autocomplete="off">
            <button type="button" class="btn btn-secondary btn-sm" id="btnAddMediaFolder" onclick="addMediaFolder()">Add Folder</button>
          </div>
          <div id="vlcMediaFoldersList" style="display: flex; flex-direction: column; gap: 6px;"></div>
        </div>

        <details class="manual-guide">
          <summary>
            <svg width="14" height="14" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.2" stroke-linecap="round" stroke-linejoin="round"><polyline points="9 18 15 12 9 6"/></svg>
            Manual setup instructions (if not using 1-Click)
          </summary>
          <ol>
            <li>In VLC, go to <strong>Tools &gt; Preferences</strong> (Ctrl+P).</li>
            <li>At bottom-left, select <strong>All</strong> under &ldquo;Show settings&rdquo;.</li>
            <li>Navigate to <strong>Interface &gt; Main interfaces</strong> and check <strong>Web</strong>.</li>
            <li>Click <strong>Main interfaces &gt; Lua</strong>, and set a password in <strong>Lua HTTP</strong>.</li>
            <li>Click <strong>Save</strong> and restart VLC.</li>
          </ol>
        </details>
      </div>

      <div class="card">
        <div class="card-header">
          <div class="card-title-row">
            <div class="card-icon" aria-hidden="true">
              <svg width="16" height="16" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"><rect x="2" y="3" width="20" height="14" rx="2"/><line x1="8" y1="21" x2="16" y2="21"/><line x1="12" y1="17" x2="12" y2="21"/></svg>
            </div>
            <div>
              <div class="card-title">Paired Mobile Devices</div>
              <div class="card-subtitle">Authorized clients paired via PIN or QR scan</div>
            </div>
          </div>
        </div>

        <div class="table-wrap">
          <table>
            <thead>
              <tr>
                <th>Device</th>
                <th>Role</th>
                <th>IP Address</th>
                <th>Status</th>
                <th>Action</th>
              </tr>
            </thead>
            <tbody id="devicesTableBody">
              <tr><td colspan="5" style="text-align:center; color:var(--text-muted);">No devices paired yet.</td></tr>
            </tbody>
          </table>
        </div>
      </div>
    </div>
  </div>
</div>

<div id="toastContainer" class="toast-container" aria-live="polite"></div>

<script>
/* Kazuhiko Arase qrcode-generator v1.4.4 */
var qrcode=(function(){var P=function(x,w){var g=236,l=17,n=x,s=O[w],t=null,r=0,h=null,i=[],v={},_=function(a,f){r=n*4+17,t=(function(e){for(var u=new Array(e),o=0;o<e;o+=1){u[o]=new Array(e);for(var d=0;d<e;d+=1)u[o][d]=null}return u})(r),B(0,0),B(r-7,0),B(0,r-7),E(),T(),m(a,f),n>=7&&N(a),h==null&&(h=nr(n,s,i)),U(h,f)},B=function(a,f){for(var e=-1;e<=7;e+=1)if(!(a+e<=-1||r<=a+e))for(var u=-1;u<=7;u+=1)f+u<=-1||r<=f+u||(0<=e&&e<=6&&(u==0||u==6)||0<=u&&u<=6&&(e==0||e==6)||2<=e&&e<=4&&2<=u&&u<=4?t[a+e][f+u]=!0:t[a+e][f+u]=!1)},y=function(){for(var a=0,f=0,e=0;e<8;e+=1){_(!0,e);var u=k.getLostPoint(v);(e==0||a>u)&&(a=u,f=e)}return f},T=function(){for(var a=8;a<r-8;a+=1)t[a][6]==null&&(t[a][6]=a%2==0);for(var f=8;f<r-8;f+=1)t[6][f]==null&&(t[6][f]=f%2==0)},E=function(){for(var a=k.getPatternPosition(n),f=0;f<a.length;f+=1)for(var e=0;e<a.length;e+=1){var u=a[f],o=a[e];if(t[u][o]==null)for(var d=-2;d<=2;d+=1)for(var c=-2;c<=2;c+=1)d==-2||d==2||c==-2||c==2||d==0&&c==0?t[u+d][o+c]=!0:t[u+d][o+c]=!1}},N=function(a){for(var f=k.getBCHTypeNumber(n),e=0;e<18;e+=1){var u=!a&&(f>>e&1)==1;t[Math.floor(e/3)][e%3+r-8-3]=u}for(var e=0;e<18;e+=1){var u=!a&&(f>>e&1)==1;t[e%3+r-8-3][Math.floor(e/3)]=u}},m=function(a,f){for(var e=s<<3|f,u=k.getBCHTypeInfo(e),o=0;o<15;o+=1){var d=!a&&(u>>o&1)==1;o<6?t[o][8]=d:o<8?t[o+1][8]=d:t[r-15+o][8]=d}for(var o=0;o<15;o+=1){var d=!a&&(u>>o&1)==1;o<8?t[8][r-o-1]=d:o<9?t[8][15-o-1+1]=d:t[8][15-o-1]=d}t[r-8][8]=!a},U=function(a,f){for(var e=-1,u=r-1,o=7,d=0,c=k.getMaskFunction(f),p=r-1;p>0;p-=2)for(p==6&&(p-=1);;){for(var b=0;b<2;b+=1)if(t[u][p-b]==null){var C=!1;d<a.length&&(C=(a[d]>>>o&1)==1);var A=c(u,p-b);A&&(C=!C),t[u][p-b]=C,o-=1,o==-1&&(d+=1,o=7)}if(u+=e,u<0||r<=u){u-=e,e=-e;break}}},H=function(a,f){for(var e=0,u=0,o=0,d=new Array(f.length),c=new Array(f.length),p=0;p<f.length;p+=1){var b=f[p].dataCount,C=f[p].totalCount-b;u=Math.max(u,b),o=Math.max(o,C),d[p]=new Array(b);for(var A=0;A<d[p].length;A+=1)d[p][A]=255&a.getBuffer()[A+e];e+=b;var R=k.getErrorCorrectPolynomial(C),I=K(d[p],R.getLength()-1),S=I.mod(R);c[p]=new Array(R.getLength()-1);for(var A=0;A<c[p].length;A+=1){var X=A+S.getLength()-c[p].length;c[p][A]=X>=0?S.getAt(X):0}}for(var Z=0,A=0;A<f.length;A+=1)Z+=f[A].totalCount;for(var J=new Array(Z),Q=0,A=0;A<u;A+=1)for(var p=0;p<f.length;p+=1)A<d[p].length&&(J[Q]=d[p][A],Q+=1);for(var A=0;A<o;A+=1)for(var p=0;p<f.length;p+=1)A<c[p].length&&(J[Q]=c[p][A],Q+=1);return J},nr=function(a,f,e){for(var u=Y.getRSBlocks(a,f),o=G(),d=0;d<e.length;d+=1){var c=e[d];o.put(c.getMode(),4),o.put(c.getLength(),k.getLengthInBits(c.getMode(),a)),c.write(o)}for(var p=0,d=0;d<u.length;d+=1)p+=u[d].dataCount;if(o.getLengthInBits()>p*8)throw"code length overflow. ("+o.getLengthInBits()+">"+p*8+")";for(o.getLengthInBits()+4<=p*8&&o.put(0,4);o.getLengthInBits()%8!=0;)o.putBit(!1);for(;!(o.getLengthInBits()>=p*8||(o.put(g,8),o.getLengthInBits()>=p*8));)o.put(l,8);return H(o,u)};v.addData=function(a,f){f=f||"Byte";var e=null;switch(f){case"Numeric":e=$(a);break;case"Alphanumeric":e=W(a);break;case"Byte":e=V(a);break;case"Kanji":e=q(a);break;default:throw"mode:"+f}i.push(e),h=null},v.isDark=function(a,f){if(a<0||r<=a||f<0||r<=f)throw a+","+f;return t[a][f]},v.getModuleCount=function(){return r},v.make=function(){if(n<1){for(var a=1;a<40;a++){for(var f=Y.getRSBlocks(a,s),e=G(),u=0;u<i.length;u++){var o=i[u];e.put(o.getMode(),4),e.put(o.getLength(),k.getLengthInBits(o.getMode(),a)),o.write(e)}for(var d=0,u=0;u<f.length;u++)d+=f[u].dataCount;if(e.getLengthInBits()<=d*8)break}n=a}_(!1,y())},v.createTableTag=function(a,f){a=a||2,f=typeof f>"u"?a*4:f;var e="";e+='<table style="',e+=" border-width: 0px; border-style: none;",e+=" border-collapse: collapse;",e+=" padding: 0px; margin: "+f+"px;",e+='">',e+="<tbody>";for(var u=0;u<v.getModuleCount();u+=1){e+="<tr>";for(var o=0;o<v.getModuleCount();o+=1)e+='<td style="',e+=" border-width: 0px; border-style: none;",e+=" border-collapse: collapse;",e+=" padding: 0px; margin: 0px;",e+=" width: "+a+"px;",e+=" height: "+a+"px;",e+=" background-color: ",e+=v.isDark(u,o)?"#000000":"#ffffff",e+=";",e+='"/>';e+="</tr>"}return e+="</tbody>",e+="</table>",e},v.createSvgTag=function(a,f,e,u){var o={};typeof arguments[0]=="object"&&(o=arguments[0],a=o.cellSize,f=o.margin,e=o.alt,u=o.title),a=a||2,f=typeof f>"u"?a*4:f,e=typeof e=="string"?{text:e}:e||{},e.text=e.text||null,e.id=e.text?e.id||"qrcode-description":null,u=typeof u=="string"?{text:u}:u||{},u.text=u.text||null,u.id=u.text?u.id||"qrcode-title":null;var d=v.getModuleCount()*a+f*2,c,p,b,C,A="",R;for(R="l"+a+",0 0,"+a+" -"+a+",0 0,-"+a+"z ",A+='<svg version="1.1" xmlns="http://www.w3.org/2000/svg"',A+=o.scalable?"":' width="'+d+'px" height="'+d+'px"',A+=' viewBox="0 0 '+d+" "+d+'" ',A+=' preserveAspectRatio="xMinYMin meet"',A+=u.text||e.text?' role="img" aria-labelledby="'+F([u.id,e.id].join(" ").trim())+'"':"",A+=">",A+=u.text?'<title id="'+F(u.id)+'">'+F(u.text)+"</title>":"",A+=e.text?'<description id="'+F(e.id)+'">'+F(e.text)+"</description>":"",A+='<rect width="100%" height="100%" fill="white" cx="0" cy="0"/>',A+='<path d="',b=0;b<v.getModuleCount();b+=1)for(C=b*a+f,c=0;c<v.getModuleCount();c+=1)v.isDark(b,c)&&(p=c*a+f,A+="M"+p+","+C+R);return A+='" stroke="transparent" fill="black"/>',A+="</svg>",A},v.createDataURL=function(a,f){a=a||2,f=typeof f>"u"?a*4:f;var e=v.getModuleCount()*a+f*2,u=f,o=e-f;return er(e,e,function(d,c){if(u<=d&&d<o&&u<=c&&c<o){var p=Math.floor((d-u)/a),b=Math.floor((c-u)/a);return v.isDark(b,p)?0:1}else return 1})},v.createImgTag=function(a,f,e){a=a||2,f=typeof f>"u"?a*4:f;var u=v.getModuleCount()*a+f*2,o="";return o+="<img",o+=' src="',o+=v.createDataURL(a,f),o+='"',o+=' width="',o+=u,o+='"',o+=' height="',o+=u,o+='"',e&&(o+=' alt="',o+=F(e),o+='"'),o+="/>",o};var F=function(a){for(var f="",e=0;e<a.length;e+=1){var u=a.charAt(e);switch(u){case"<":f+="&lt;";break;case">":f+="&gt;";break;case"&":f+="&amp;";break;case'"':f+="&quot;";break;default:f+=u;break}}return f},ar=function(a){var f=1;a=typeof a>"u"?f*2:a;var e=v.getModuleCount()*f+a*2,u=a,o=e-a,d,c,p,b,C,A={"\u2588\u2588":"\u2588","\u2588 ":"\u2580"," \u2588":"\u2584","  ":" "},R={"\u2588\u2588":"\u2580","\u2588 ":"\u2580"," \u2588":" ","  ":" "},I="";for(d=0;d<e;d+=2){for(p=Math.floor((d-u)/f),b=Math.floor((d+1-u)/f),c=0;c<e;c+=1)C="\u2588",u<=c&&c<o&&u<=d&&d<o&&v.isDark(p,Math.floor((c-u)/f))&&(C=" "),u<=c&&c<o&&u<=d+1&&d+1<o&&v.isDark(b,Math.floor((c-u)/f))?C+=" ":C+="\u2588",I+=a<1&&d+1>=o?R[C]:A[C];I+=`
`}return e%2&&a>0?I.substring(0,I.length-e-1)+Array(e+1).join("\u2580"):I.substring(0,I.length-1)};return v.createASCII=function(a,f){if(a=a||1,a<2)return ar(f);a-=1,f=typeof f>"u"?a*2:f;var e=v.getModuleCount()*a+f*2,u=f,o=e-f,d,c,p,b,C=Array(a+1).join("\u2588\u2588"),A=Array(a+1).join("  "),R="",I="";for(d=0;d<e;d+=1){for(p=Math.floor((d-u)/a),I="",c=0;c<e;c+=1)b=1,u<=c&&c<o&&u<=d&&d<o&&v.isDark(p,Math.floor((c-u)/a))&&(b=0),I+=b?C:A;for(p=0;p<a;p+=1)R+=I+`
`}return R.substring(0,R.length-1)},v.renderTo2dContext=function(a,f){f=f||2;for(var e=v.getModuleCount(),u=0;u<e;u++)for(var o=0;o<e;o++)a.fillStyle=v.isDark(u,o)?"black":"white",a.fillRect(u*f,o*f,f,f)},v};P.stringToBytesFuncs={default:function(x){for(var w=[],g=0;g<x.length;g+=1){var l=x.charCodeAt(g);w.push(l&255)}return w}},P.stringToBytes=P.stringToBytesFuncs.default,P.createStringToBytes=function(x,w){var g=(function(){for(var n=rr(x),s=function(){var T=n.read();if(T==-1)throw"eof";return T},t=0,r={};;){var h=n.read();if(h==-1)break;var i=s(),v=s(),_=s(),B=String.fromCharCode(h<<8|i),y=v<<8|_;r[B]=y,t+=1}if(t!=w)throw t+" != "+w;return r})(),l=63;return function(n){for(var s=[],t=0;t<n.length;t+=1){var r=n.charCodeAt(t);if(r<128)s.push(r);else{var h=g[n.charAt(t)];typeof h=="number"?(h&255)==h?s.push(h):(s.push(h>>>8),s.push(h&255)):s.push(l)}}return s}};var D={MODE_NUMBER:1,MODE_ALPHA_NUM:2,MODE_8BIT_BYTE:4,MODE_KANJI:8},O={L:1,M:0,Q:3,H:2},L={PATTERN000:0,PATTERN001:1,PATTERN010:2,PATTERN011:3,PATTERN100:4,PATTERN101:5,PATTERN110:6,PATTERN111:7},k=(function(){var x=[[],[6,18],[6,22],[6,26],[6,30],[6,34],[6,22,38],[6,24,42],[6,26,46],[6,28,50],[6,30,54],[6,32,58],[6,34,62],[6,26,46,66],[6,26,48,70],[6,26,50,74],[6,30,54,78],[6,30,56,82],[6,30,58,86],[6,34,62,90],[6,28,50,72,94],[6,26,50,74,98],[6,30,54,78,102],[6,28,54,80,106],[6,32,58,84,110],[6,30,58,86,114],[6,34,62,90,118],[6,26,50,74,98,122],[6,30,54,78,102,126],[6,26,52,78,104,130],[6,30,56,82,108,134],[6,34,60,86,112,138],[6,30,58,86,114,142],[6,34,62,90,118,146],[6,30,54,78,102,126,150],[6,24,50,76,102,128,154],[6,28,54,80,106,132,158],[6,32,58,84,110,136,162],[6,26,54,82,110,138,166],[6,30,58,86,114,142,170]],w=1335,g=7973,l=21522,n={},s=function(t){for(var r=0;t!=0;)r+=1,t>>>=1;return r};return n.getBCHTypeInfo=function(t){for(var r=t<<10;s(r)-s(w)>=0;)r^=w<<s(r)-s(w);return(t<<10|r)^l},n.getBCHTypeNumber=function(t){for(var r=t<<12;s(r)-s(g)>=0;)r^=g<<s(r)-s(g);return t<<12|r},n.getPatternPosition=function(t){return x[t-1]},n.getMaskFunction=function(t){switch(t){case L.PATTERN000:return function(r,h){return(r+h)%2==0};case L.PATTERN001:return function(r,h){return r%2==0};case L.PATTERN010:return function(r,h){return h%3==0};case L.PATTERN011:return function(r,h){return(r+h)%3==0};case L.PATTERN100:return function(r,h){return(Math.floor(r/2)+Math.floor(h/3))%2==0};case L.PATTERN101:return function(r,h){return r*h%2+r*h%3==0};case L.PATTERN110:return function(r,h){return(r*h%2+r*h%3)%2==0};case L.PATTERN111:return function(r,h){return(r*h%3+(r+h)%2)%2==0};default:throw"bad maskPattern:"+t}},n.getErrorCorrectPolynomial=function(t){for(var r=K([1],0),h=0;h<t;h+=1)r=r.multiply(K([1,M.gexp(h)],0));return r},n.getLengthInBits=function(t,r){if(1<=r&&r<10)switch(t){case D.MODE_NUMBER:return 10;case D.MODE_ALPHA_NUM:return 9;case D.MODE_8BIT_BYTE:return 8;case D.MODE_KANJI:return 8;default:throw"mode:"+t}else if(r<27)switch(t){case D.MODE_NUMBER:return 12;case D.MODE_ALPHA_NUM:return 11;case D.MODE_8BIT_BYTE:return 16;case D.MODE_KANJI:return 10;default:throw"mode:"+t}else if(r<41)switch(t){case D.MODE_NUMBER:return 14;case D.MODE_ALPHA_NUM:return 13;case D.MODE_8BIT_BYTE:return 16;case D.MODE_KANJI:return 12;default:throw"mode:"+t}else throw"type:"+r},n.getLostPoint=function(t){for(var r=t.getModuleCount(),h=0,i=0;i<r;i+=1)for(var v=0;v<r;v+=1){for(var _=0,B=t.isDark(i,v),y=-1;y<=1;y+=1)if(!(i+y<0||r<=i+y))for(var T=-1;T<=1;T+=1)v+T<0||r<=v+T||y==0&&T==0||B==t.isDark(i+y,v+T)&&(_+=1);_>5&&(h+=3+_-5)}for(var i=0;i<r-1;i+=1)for(var v=0;v<r-1;v+=1){var E=0;t.isDark(i,v)&&(E+=1),t.isDark(i+1,v)&&(E+=1),t.isDark(i,v+1)&&(E+=1),t.isDark(i+1,v+1)&&(E+=1),(E==0||E==4)&&(h+=3)}for(var i=0;i<r;i+=1)for(var v=0;v<r-6;v+=1)t.isDark(i,v)&&!t.isDark(i,v+1)&&t.isDark(i,v+2)&&t.isDark(i,v+3)&&t.isDark(i,v+4)&&!t.isDark(i,v+5)&&t.isDark(i,v+6)&&(h+=40);for(var v=0;v<r;v+=1)for(var i=0;i<r-6;i+=1)t.isDark(i,v)&&!t.isDark(i+1,v)&&t.isDark(i+2,v)&&t.isDark(i+3,v)&&t.isDark(i+4,v)&&!t.isDark(i+5,v)&&t.isDark(i+6,v)&&(h+=40);for(var N=0,v=0;v<r;v+=1)for(var i=0;i<r;i+=1)t.isDark(i,v)&&(N+=1);var m=Math.abs(100*N/r/r-50)/5;return h+=m*10,h},n})(),M=(function(){for(var x=new Array(256),w=new Array(256),g=0;g<8;g+=1)x[g]=1<<g;for(var g=8;g<256;g+=1)x[g]=x[g-4]^x[g-5]^x[g-6]^x[g-8];for(var g=0;g<255;g+=1)w[x[g]]=g;var l={};return l.glog=function(n){if(n<1)throw"glog("+n+")";return w[n]},l.gexp=function(n){for(;n<0;)n+=255;for(;n>=256;)n-=255;return x[n]},l})();function K(x,w){if(typeof x.length>"u")throw x.length+"/"+w;var g=(function(){for(var n=0;n<x.length&&x[n]==0;)n+=1;for(var s=new Array(x.length-n+w),t=0;t<x.length-n;t+=1)s[t]=x[t+n];return s})(),l={};return l.getAt=function(n){return g[n]},l.getLength=function(){return g.length},l.multiply=function(n){for(var s=new Array(l.getLength()+n.getLength()-1),t=0;t<l.getLength();t+=1)for(var r=0;r<n.getLength();r+=1)s[t+r]^=M.gexp(M.glog(l.getAt(t))+M.glog(n.getAt(r)));return K(s,0)},l.mod=function(n){if(l.getLength()-n.getLength()<0)return l;for(var s=M.glog(l.getAt(0))-M.glog(n.getAt(0)),t=new Array(l.getLength()),r=0;r<l.getLength();r+=1)t[r]=l.getAt(r);for(var r=0;r<n.getLength();r+=1)t[r]^=M.gexp(M.glog(n.getAt(r))+s);return K(t,0).mod(n)},l}var Y=(function(){var x=[[1,26,19],[1,26,16],[1,26,13],[1,26,9],[1,44,34],[1,44,28],[1,44,22],[1,44,16],[1,70,55],[1,70,44],[2,35,17],[2,35,13],[1,100,80],[2,50,32],[2,50,24],[4,25,9],[1,134,108],[2,67,43],[2,33,15,2,34,16],[2,33,11,2,34,12],[2,86,68],[4,43,27],[4,43,19],[4,43,15],[2,98,78],[4,49,31],[2,32,14,4,33,15],[4,39,13,1,40,14],[2,121,97],[2,60,38,2,61,39],[4,40,18,2,41,19],[4,40,14,2,41,15],[2,146,116],[3,58,36,2,59,37],[4,36,16,4,37,17],[4,36,12,4,37,13],[2,86,68,2,87,69],[4,69,43,1,70,44],[6,43,19,2,44,20],[6,43,15,2,44,16],[4,101,81],[1,80,50,4,81,51],[4,50,22,4,51,23],[3,36,12,8,37,13],[2,116,92,2,117,93],[6,58,36,2,59,37],[4,46,20,6,47,21],[7,42,14,4,43,15],[4,133,107],[8,59,37,1,60,38],[8,44,20,4,45,21],[12,33,11,4,34,12],[3,145,115,1,146,116],[4,64,40,5,65,41],[11,36,16,5,37,17],[11,36,12,5,37,13],[5,109,87,1,110,88],[5,65,41,5,66,42],[5,54,24,7,55,25],[11,36,12,7,37,13],[5,122,98,1,123,99],[7,73,45,3,74,46],[15,43,19,2,44,20],[3,45,15,13,46,16],[1,135,107,5,136,108],[10,74,46,1,75,47],[1,50,22,15,51,23],[2,42,14,17,43,15],[5,150,120,1,151,121],[9,69,43,4,70,44],[17,50,22,1,51,23],[2,42,14,19,43,15],[3,141,113,4,142,114],[3,70,44,11,71,45],[17,47,21,4,48,22],[9,39,13,16,40,14],[3,135,107,5,136,108],[3,67,41,13,68,42],[15,54,24,5,55,25],[15,43,15,10,44,16],[4,144,116,4,145,117],[17,68,42],[17,50,22,6,51,23],[19,46,16,6,47,17],[2,139,111,7,140,112],[17,74,46],[7,54,24,16,55,25],[34,37,13],[4,151,121,5,152,122],[4,75,47,14,76,48],[11,54,24,14,55,25],[16,45,15,14,46,16],[6,147,117,4,148,118],[6,73,45,14,74,46],[11,54,24,16,55,25],[30,46,16,2,47,17],[8,132,106,4,133,107],[8,75,47,13,76,48],[7,54,24,22,55,25],[22,45,15,13,46,16],[10,142,114,2,143,115],[19,74,46,4,75,47],[28,50,22,6,51,23],[33,46,16,4,47,17],[8,152,122,4,153,123],[22,73,45,3,74,46],[8,53,23,26,54,24],[12,45,15,28,46,16],[3,147,117,10,148,118],[3,73,45,23,74,46],[4,54,24,31,55,25],[11,45,15,31,46,16],[7,146,116,7,147,117],[21,73,45,7,74,46],[1,53,23,37,54,24],[19,45,15,26,46,16],[5,145,115,10,146,116],[19,75,47,10,76,48],[15,54,24,25,55,25],[23,45,15,25,46,16],[13,145,115,3,146,116],[2,74,46,29,75,47],[42,54,24,1,55,25],[23,45,15,28,46,16],[17,145,115],[10,74,46,23,75,47],[10,54,24,35,55,25],[19,45,15,35,46,16],[17,145,115,1,146,116],[14,74,46,21,75,47],[29,54,24,19,55,25],[11,45,15,46,46,16],[13,145,115,6,146,116],[14,74,46,23,75,47],[44,54,24,7,55,25],[59,46,16,1,47,17],[12,151,121,7,152,122],[12,75,47,26,76,48],[39,54,24,14,55,25],[22,45,15,41,46,16],[6,151,121,14,152,122],[6,75,47,34,76,48],[46,54,24,10,55,25],[2,45,15,64,46,16],[17,152,122,4,153,123],[29,74,46,14,75,47],[49,54,24,10,55,25],[24,45,15,46,46,16],[4,152,122,18,153,123],[13,74,46,32,75,47],[48,54,24,14,55,25],[42,45,15,32,46,16],[20,147,117,4,148,118],[40,75,47,7,76,48],[43,54,24,22,55,25],[10,45,15,67,46,16],[19,148,118,6,149,119],[18,75,47,31,76,48],[34,54,24,34,55,25],[20,45,15,61,46,16]],w=function(n,s){var t={};return t.totalCount=n,t.dataCount=s,t},g={},l=function(n,s){switch(s){case O.L:return x[(n-1)*4+0];case O.M:return x[(n-1)*4+1];case O.Q:return x[(n-1)*4+2];case O.H:return x[(n-1)*4+3];default:return}};return g.getRSBlocks=function(n,s){var t=l(n,s);if(typeof t>"u")throw"bad rs block @ typeNumber:"+n+"/errorCorrectionLevel:"+s;for(var r=t.length/3,h=[],i=0;i<r;i+=1)for(var v=t[i*3+0],_=t[i*3+1],B=t[i*3+2],y=0;y<v;y+=1)h.push(w(_,B));return h},g})(),G=function(){var x=[],w=0,g={};return g.getBuffer=function(){return x},g.getAt=function(l){var n=Math.floor(l/8);return(x[n]>>>7-l%8&1)==1},g.put=function(l,n){for(var s=0;s<n;s+=1)g.putBit((l>>>n-s-1&1)==1)},g.getLengthInBits=function(){return w},g.putBit=function(l){var n=Math.floor(w/8);x.length<=n&&x.push(0),l&&(x[n]|=128>>>w%8),w+=1},g},$=function(x){var w=D.MODE_NUMBER,g=x,l={};l.getMode=function(){return w},l.getLength=function(t){return g.length},l.write=function(t){for(var r=g,h=0;h+2<r.length;)t.put(n(r.substring(h,h+3)),10),h+=3;h<r.length&&(r.length-h==1?t.put(n(r.substring(h,h+1)),4):r.length-h==2&&t.put(n(r.substring(h,h+2)),7))};var n=function(t){for(var r=0,h=0;h<t.length;h+=1)r=r*10+s(t.charAt(h));return r},s=function(t){if("0"<=t&&t<="9")return t.charCodeAt(0)-48;throw"illegal char :"+t};return l},W=function(x){var w=D.MODE_ALPHA_NUM,g=x,l={};l.getMode=function(){return w},l.getLength=function(s){return g.length},l.write=function(s){for(var t=g,r=0;r+1<t.length;)s.put(n(t.charAt(r))*45+n(t.charAt(r+1)),11),r+=2;r<t.length&&s.put(n(t.charAt(r)),6)};var n=function(s){if("0"<=s&&s<="9")return s.charCodeAt(0)-48;if("A"<=s&&s<="Z")return s.charCodeAt(0)-65+10;switch(s){case" ":return 36;case"$":return 37;case"%":return 38;case"*":return 39;case"+":return 40;case"-":return 41;case".":return 42;case"/":return 43;case":":return 44;default:throw"illegal char :"+s}};return l},V=function(x){var w=D.MODE_8BIT_BYTE,g=x,l=P.stringToBytes(x),n={};return n.getMode=function(){return w},n.getLength=function(s){return l.length},n.write=function(s){for(var t=0;t<l.length;t+=1)s.put(l[t],8)},n},q=function(x){var w=D.MODE_KANJI,g=x,l=P.stringToBytesFuncs.SJIS;if(!l)throw"sjis not supported.";(function(t,r){var h=l(t);if(h.length!=2||(h[0]<<8|h[1])!=r)throw"sjis not supported."})("\u53CB",38726);var n=l(x),s={};return s.getMode=function(){return w},s.getLength=function(t){return~~(n.length/2)},s.write=function(t){for(var r=n,h=0;h+1<r.length;){var i=(255&r[h])<<8|255&r[h+1];if(33088<=i&&i<=40956)i-=33088;else if(57408<=i&&i<=60351)i-=49472;else throw"illegal char at "+(h+1)+"/"+i;i=(i>>>8&255)*192+(i&255),t.put(i,13),h+=2}if(h<r.length)throw"illegal char at "+(h+1)},s},j=function(){var x=[],w={};return w.writeByte=function(g){x.push(g&255)},w.writeShort=function(g){w.writeByte(g),w.writeByte(g>>>8)},w.writeBytes=function(g,l,n){l=l||0,n=n||g.length;for(var s=0;s<n;s+=1)w.writeByte(g[s+l])},w.writeString=function(g){for(var l=0;l<g.length;l+=1)w.writeByte(g.charCodeAt(l))},w.toByteArray=function(){return x},w.toString=function(){var g="";g+="[";for(var l=0;l<x.length;l+=1)l>0&&(g+=","),g+=x[l];return g+="]",g},w},z=function(){var x=0,w=0,g=0,l="",n={},s=function(r){l+=String.fromCharCode(t(r&63))},t=function(r){if(!(r<0)){if(r<26)return 65+r;if(r<52)return 97+(r-26);if(r<62)return 48+(r-52);if(r==62)return 43;if(r==63)return 47}throw"n:"+r};return n.writeByte=function(r){for(x=x<<8|r&255,w+=8,g+=1;w>=6;)s(x>>>w-6),w-=6},n.flush=function(){if(w>0&&(s(x<<6-w),x=0,w=0),g%3!=0)for(var r=3-g%3,h=0;h<r;h+=1)l+="="},n.toString=function(){return l},n},rr=function(x){var w=x,g=0,l=0,n=0,s={};s.read=function(){for(;n<8;){if(g>=w.length){if(n==0)return-1;throw"unexpected end of file./"+n}var r=w.charAt(g);if(g+=1,r=="=")return n=0,-1;if(r.match(/^\s$/))continue;l=l<<6|t(r.charCodeAt(0)),n+=6}var h=l>>>n-8&255;return n-=8,h};var t=function(r){if(65<=r&&r<=90)return r-65;if(97<=r&&r<=122)return r-97+26;if(48<=r&&r<=57)return r-48+52;if(r==43)return 62;if(r==47)return 63;throw"c:"+r};return s},tr=function(x,w){var g=x,l=w,n=new Array(x*w),s={};s.setPixel=function(i,v,_){n[v*g+i]=_},s.write=function(i){i.writeString("GIF87a"),i.writeShort(g),i.writeShort(l),i.writeByte(128),i.writeByte(0),i.writeByte(0),i.writeByte(0),i.writeByte(0),i.writeByte(0),i.writeByte(255),i.writeByte(255),i.writeByte(255),i.writeString(","),i.writeShort(0),i.writeShort(0),i.writeShort(g),i.writeShort(l),i.writeByte(0);var v=2,_=r(v);i.writeByte(v);for(var B=0;_.length-B>255;)i.writeByte(255),i.writeBytes(_,B,255),B+=255;i.writeByte(_.length-B),i.writeBytes(_,B,_.length-B),i.writeByte(0),i.writeString(";")};var t=function(i){var v=i,_=0,B=0,y={};return y.write=function(T,E){if(T>>>E)throw"length over";for(;_+E>=8;)v.writeByte(255&(T<<_|B)),E-=8-_,T>>>=8-_,B=0,_=0;B=T<<_|B,_=_+E},y.flush=function(){_>0&&v.writeByte(B)},y},r=function(i){for(var v=1<<i,_=(1<<i)+1,B=i+1,y=h(),T=0;T<v;T+=1)y.add(String.fromCharCode(T));y.add(String.fromCharCode(v)),y.add(String.fromCharCode(_));var E=j(),N=t(E);N.write(v,B);var m=0,U=String.fromCharCode(n[m]);for(m+=1;m<n.length;){var H=String.fromCharCode(n[m]);m+=1,y.contains(U+H)?U=U+H:(N.write(y.indexOf(U),B),y.size()<4095&&(y.size()==1<<B&&(B+=1),y.add(U+H)),U=H)}return N.write(y.indexOf(U),B),N.write(_,B),N.flush(),E.toByteArray()},h=function(){var i={},v=0,_={};return _.add=function(B){if(_.contains(B))throw"dup key:"+B;i[B]=v,v+=1},_.size=function(){return v},_.indexOf=function(B){return i[B]},_.contains=function(B){return typeof i[B]<"u"},_};return s},er=function(x,w,g){for(var l=tr(x,w),n=0;n<w;n+=1)for(var s=0;s<x;s+=1)l.setPixel(s,n,g(s,n));var t=j();l.write(t);for(var r=z(),h=t.toByteArray(),i=0;i<h.length;i+=1)r.writeByte(h[i]);return r.flush(),"data:image/gif;base64,"+r};return P})();(function(){qrcode.stringToBytesFuncs["UTF-8"]=function(P){function D(O){for(var L=[],k=0;k<O.length;k++){var M=O.charCodeAt(k);M<128?L.push(M):M<2048?L.push(192|M>>6,128|M&63):M<55296||M>=57344?L.push(224|M>>12,128|M>>6&63,128|M&63):(k++,M=65536+((M&1023)<<10|O.charCodeAt(k)&1023),L.push(240|M>>18,128|M>>12&63,128|M>>6&63,128|M&63))}return L}return D(P)}})(),(function(P){typeof define=="function"&&define.amd?define([],P):typeof exports=="object"&&(module.exports=P())})(function(){return qrcode});
</script>

<script>
let csrfToken = "__CSRF_TOKEN__";
let currentRole = 'admin';
let currentState = null;
let qrInstance = null;
let pinRevealed = false;
let tokenRevealed = false;
let vlcPasswordRevealed = false;
let pollTimer = null;
let webEventSource = null;
let syncScheduled = false;
let activePowerTimer = null;
let powerCountdownInterval = null;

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

function copyTextWithFallback(text, label) {
  if (!text) {
    showToast(`No ${label} available to copy.`, true);
    return;
  }
  if (navigator.clipboard && navigator.clipboard.writeText) {
    navigator.clipboard.writeText(text).then(() => {
      showToast(`${label} copied to clipboard.`);
    }).catch(() => {
      legacyCopyText(text, label);
    });
  } else {
    legacyCopyText(text, label);
  }
}

function legacyCopyText(text, label) {
  const ta = document.createElement('textarea');
  ta.value = text;
  ta.style.position = 'fixed';
  ta.style.opacity = '0';
  document.body.appendChild(ta);
  ta.select();
  try {
    document.execCommand('copy');
    showToast(`${label} copied to clipboard.`);
  } catch (e) {
    showToast(`Failed to copy ${label}.`, true);
  } finally {
    ta.remove();
  }
}

function copyFieldValue(inputId, label) {
  const inp = document.getElementById(inputId);
  copyTextWithFallback(inp ? inp.value : '', label);
}

function csrfHeaders(extra = {}) {
  return Object.assign({ 'X-CSRF-Token': csrfToken }, extra);
}

async function fetchWithCsrfRetry(url, options = {}) {
  const { headers: extraHeaders = {}, ...rest } = options;
  let res = await fetch(url, {
    ...rest,
    headers: csrfHeaders(extraHeaders)
  });
  if (res.status === 403) {
    try {
      const stateRes = await fetch('/api/web/state', { cache: 'no-store' });
      if (stateRes.ok) {
        const stateData = await stateRes.json().catch(() => null);
        if (stateData && stateData.csrf_token && stateData.csrf_token !== csrfToken) {
          csrfToken = stateData.csrf_token;
          res = await fetch(url, {
            ...rest,
            headers: csrfHeaders(extraHeaders)
          });
        }
      }
    } catch (_) {}
  }
  return res;
}

function setQrRole(role) {
  currentRole = role;
  document.getElementById('tabAdmin').className = 'qr-tab' + (role === 'admin' ? ' active' : '');
  document.getElementById('tabGuest').className = 'qr-tab' + (role === 'guest' ? ' active' : '');
  renderQrCode();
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
    console.error("QR render error:", e);
    qrDiv.textContent = 'Failed to generate QR code';
  }
}

function refreshQrCode() {
  fetchState(true);
  showToast('Pairing QR signature refreshed.');
}

async function fetchState(forceQr = false) {
  if (document.hidden && !forceQr) return;
  try {
    const url = forceQr ? '/api/web/state?refresh_qr=1' : '/api/web/state';
    const res = await fetch(url, { cache: 'no-store' });
    if (!res.ok) return;
    const data = await res.json();
    if (data && data.csrf_token) {
      csrfToken = data.csrf_token;
    }
    const prevIp = currentState ? currentState.active_ip : null;
    const prevToken = currentState ? currentState.auth_token : null;
    const prevVlcPort = (currentState && currentState.vlc) ? currentState.vlc.port : null;
    const currentVlcPort = data.vlc ? data.vlc.port : null;
    currentState = data;

    document.getElementById('headerSubtitle').textContent = `${data.hostname} (${data.os.toUpperCase()}) • Port ${data.port}`;
    document.getElementById('chipHost').textContent = data.active_ip || '0.0.0.0';
    document.getElementById('chipPort').textContent = data.port;
    const metricEndpoint = document.getElementById('metricEndpoint');
    if (metricEndpoint) metricEndpoint.textContent = `${data.active_ip || '0.0.0.0'}:${data.port}`;
    document.getElementById('activeDeviceCount').textContent = data.active_clients_count || 0;

    document.getElementById('pinInput').value = data.admin_pin || '';
    document.getElementById('tokenInput').value = data.auth_token || '';
    if (!vlcPasswordRevealed && data.vlc && data.vlc.password !== undefined) {
      document.getElementById('vlcPasswordInput').value = data.vlc.password;
    }

    const ipBanner = document.getElementById('ipAlertBanner');
    if (data.ip_changed) {
      document.getElementById('ipAlertText').textContent = `Host IP shifted to ${data.new_ip}. Dynamic configuration updated.`;
      ipBanner.style.display = 'flex';
    } else {
      ipBanner.style.display = 'none';
    }

    const vlcBanner = document.getElementById('vlcAlertBanner');
    const vlcSubtitle = document.getElementById('vlcStatusSubtitle');
    const metricVlc = document.getElementById('metricVlc');
    if (!data.vlc.installed && !data.vlc.skipped) {
      vlcBanner.style.display = 'flex';
      vlcSubtitle.textContent = 'VLC Not Detected (Remote features disabled)';
      vlcSubtitle.style.color = 'var(--rose)';
      if (metricVlc) metricVlc.textContent = 'Not Installed';
    } else {
      vlcBanner.style.display = 'none';
      if (data.vlc.instance_warning) {
        vlcSubtitle.textContent = data.vlc.instance_warning;
        vlcSubtitle.style.color = 'var(--amber)';
        if (metricVlc) metricVlc.textContent = data.vlc.running
          ? `${data.vlc.instance_count || 1} Windows :${data.vlc.port}`
          : `No HTTP (${data.vlc.instance_count || 1} open)`;
      } else if (data.vlc.running) {
        vlcSubtitle.textContent = `VLC HTTP Interface Active on port ${data.vlc.port}`;
        vlcSubtitle.style.color = 'var(--emerald)';
        if (metricVlc) metricVlc.textContent = `Active :${data.vlc.port}`;
      } else if (data.vlc.installed) {
        vlcSubtitle.textContent = `VLC Installed • HTTP Interface Stopped on port ${data.vlc.port}`;
        vlcSubtitle.style.color = 'var(--amber)';
        if (metricVlc) metricVlc.textContent = `Idle :${data.vlc.port}`;
      } else {
        vlcSubtitle.textContent = 'VLC Setup Skipped';
        vlcSubtitle.style.color = 'var(--text-muted)';
        if (metricVlc) metricVlc.textContent = 'Skipped';
      }
    }

    const vlcEndBanner = document.getElementById('vlcEndActionBanner');
    const vlcEndTitle = document.getElementById('vlcEndActionTitle');
    const vlcEndText = document.getElementById('vlcEndActionText');
    const endAct = data.vlc_end_action;
    if (vlcEndBanner && endAct && endAct.armed) {
      const actionMap = { sleep: 'Sleep', shutdown: 'Shutdown', hibernate: 'Hibernate', lock: 'Lock PC' };
      const modeMap = { after_track: 'After Current Track', after_playlist: 'After Playlist Ends' };
      const actionLabel = actionMap[endAct.action] || (endAct.action || 'Action');
      const modeLabel = modeMap[endAct.mode] || (endAct.mode || '');
      if (endAct.countdown_remaining !== null && endAct.countdown_remaining !== undefined) {
        vlcEndTitle.textContent = `${actionLabel} in ${endAct.countdown_remaining}s:`;
        vlcEndText.textContent = `VLC finished (${modeLabel}). Click Cancel to abort.`;
      } else {
        vlcEndTitle.textContent = `On VLC Finish: ${actionLabel} Armed`;
        vlcEndText.textContent = endAct.warning
          ? `${modeLabel} — ${endAct.warning}`
          : `Waiting for ${modeLabel.toLowerCase()} (${endAct.grace_seconds || 30}s grace timer).`;
      }
      vlcEndBanner.style.display = 'flex';
    } else if (vlcEndBanner) {
      vlcEndBanner.style.display = 'none';
    }

    updatePowerTimerBanner(data.scheduled_power);

    const autostartBtn = document.getElementById('btnToggleAutostart');
    const autostartSub = document.getElementById('autostartSubtitle');
    if (autostartBtn && autostartSub && data.autostart) {
      if (!data.autostart.supported) {
        autostartBtn.disabled = true;
        autostartBtn.textContent = 'Unsupported';
        autostartBtn.className = 'btn btn-secondary btn-sm';
        autostartSub.textContent = 'Not supported on this platform.';
      } else {
        autostartBtn.disabled = false;
        const enabled = Boolean(data.autostart.enabled);
        const diag = data.autostart.diagnostic ? String(data.autostart.diagnostic) : '';
        autostartBtn.textContent = enabled ? 'Enabled (Turn Off)' : 'Enable Startup';
        autostartBtn.className = enabled ? 'btn btn-primary btn-sm' : 'btn btn-secondary btn-sm';
        autostartSub.textContent = diag
          ? diag
          : (enabled
              ? 'Starts automatically in background (--no-browser) at login.'
              : 'Start Lazy Assistant automatically when you sign in.');
      }
    }

    document.getElementById('vlcPortInput').value = data.vlc.port;

    const select = document.getElementById('adapterSelect');
    const adapterSig = (data.adapters || []).map(a => a.ip).join(',') + '|' + (data.active_ip || '');
    if (select.dataset.adapterSig !== adapterSig) {
      select.innerHTML = '';
      const adaptersList = data.adapters || [];
      if (adaptersList.length === 0) {
        const opt = document.createElement('option');
        opt.value = '';
        opt.textContent = 'No physical network adapters detected';
        opt.disabled = true;
        opt.selected = true;
        select.appendChild(opt);
      } else {
        adaptersList.forEach(ad => {
          const opt = document.createElement('option');
          opt.value = ad.ip;
          opt.textContent = `${ad.name} (${ad.ip})`;
          if (ad.ip === data.active_ip) opt.selected = true;
          select.appendChild(opt);
        });
      }
      select.dataset.adapterSig = adapterSig;
    }

    if (forceQr || !qrInstance || prevIp !== data.active_ip || prevToken !== data.auth_token || prevVlcPort !== currentVlcPort) {
      renderQrCode();
    }

    renderClients(data.clients);
    renderAllowedMediaFolders(data.vlc_media_folders || []);
  } catch (err) {
    console.error("State polling error:", err);
  }
}

function scheduleStateSync() {
  if (syncScheduled || document.hidden) return;
  syncScheduled = true;
  requestAnimationFrame(() => {
    syncScheduled = false;
    fetchState();
  });
}

function renderClients(clients) {
  const tbody = document.getElementById('devicesTableBody');
  tbody.innerHTML = '';
  if (!clients || clients.length === 0) {
    const tr = document.createElement('tr');
    const td = document.createElement('td');
    td.colSpan = 5;
    td.style.textAlign = 'center';
    td.style.color = 'var(--text-muted)';
    td.textContent = 'No devices paired yet.';
    tr.appendChild(td);
    tbody.appendChild(tr);
    return;
  }

  clients.forEach(c => {
    const tr = document.createElement('tr');

    const tdName = document.createElement('td');
    const strong = document.createElement('strong');
    strong.textContent = c.name || c.device_id || 'Device';
    tdName.appendChild(strong);

    const tdRole = document.createElement('td');
    const roleBadge = document.createElement('span');
    roleBadge.className = c.role === 'admin' ? 'badge badge-admin' : 'badge badge-guest';
    roleBadge.textContent = c.role === 'admin' ? 'Admin' : 'Guest';
    tdRole.appendChild(roleBadge);

    const tdIp = document.createElement('td');
    const ipSpan = document.createElement('span');
    ipSpan.style.fontFamily = 'ui-monospace, SFMono-Regular, Menlo, Consolas, monospace';
    ipSpan.textContent = c.last_ip || '-';
    tdIp.appendChild(ipSpan);

    const tdStatus = document.createElement('td');
    const stSpan = document.createElement('span');
    if (c.is_active) {
      stSpan.className = 'text-success';
      stSpan.textContent = '\u25CF Active';
    } else {
      stSpan.className = 'text-muted';
      stSpan.textContent = 'Idle';
    }
    tdStatus.appendChild(stSpan);

    const tdAction = document.createElement('td');
    const btn = document.createElement('button');
    btn.type = 'button';
    btn.className = 'btn btn-danger btn-sm';
    btn.textContent = 'Revoke';
    btn.addEventListener('click', () => revokeClient(c.device_id));
    tdAction.appendChild(btn);

    tr.appendChild(tdName);
    tr.appendChild(tdRole);
    tr.appendChild(tdIp);
    tr.appendChild(tdStatus);
    tr.appendChild(tdAction);
    tbody.appendChild(tr);
  });
}

function togglePinVisibility() {
  const inp = document.getElementById('pinInput');
  const btn = document.getElementById('btnRevealPin');
  pinRevealed = !pinRevealed;
  inp.type = pinRevealed ? 'text' : 'password';
  if (btn) btn.textContent = pinRevealed ? 'Hide' : 'Reveal';
}

function toggleTokenVisibility() {
  const inp = document.getElementById('tokenInput');
  const btn = document.getElementById('btnRevealToken');
  tokenRevealed = !tokenRevealed;
  inp.type = tokenRevealed ? 'text' : 'password';
  if (btn) btn.textContent = tokenRevealed ? 'Hide' : 'Reveal';
}

async function rotateToken() {
  if (!confirm('Rotate Master Auth Token? Mobile clients will need to scan the new QR code.')) return;
  const res = await fetchWithCsrfRetry('/api/web/token/rotate', {
    method: 'POST'
  });
  if (res.ok) {
    fetchState(true);
    showToast('Master Auth Token rotated.');
  }
}

async function randomizePin() {
  const res = await fetchWithCsrfRetry('/api/web/pin/randomize', {
    method: 'POST'
  });
  if (res.ok) {
    fetchState();
    showToast('Admin pairing PIN randomized.');
  }
}

async function applyAdapter() {
  const ip = document.getElementById('adapterSelect').value;
  if (!ip) {
    showToast('No physical network adapter selected.', true);
    return;
  }
  const res = await fetchWithCsrfRetry('/api/web/adapter', {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ ip })
  });
  if (res.ok) {
    fetchState(true);
    showToast(`Active adapter set to ${ip}.`);
  } else {
    showToast('Failed to apply network adapter.', true);
  }
}

function toggleVlcPasswordVisibility() {
  const inp = document.getElementById('vlcPasswordInput');
  const btn = document.getElementById('btnRevealVlc');
  vlcPasswordRevealed = !vlcPasswordRevealed;
  inp.type = vlcPasswordRevealed ? 'text' : 'password';
  if (btn) btn.textContent = vlcPasswordRevealed ? 'Hide' : 'Reveal';
}

function copyVlcPassword() {
  const inp = document.getElementById('vlcPasswordInput');
  copyTextWithFallback(inp ? inp.value : '', 'VLC password');
}

async function autoconfigVlc() {
  const btn = document.getElementById('btnAutoconfigVlc');
  const originalText = btn.textContent;
  btn.disabled = true;
  btn.textContent = 'Configuring...';
  try {
    const port = parseInt(document.getElementById('vlcPortInput').value, 10) || 8080;
    const res = await fetchWithCsrfRetry('/api/web/vlc/autoconfig', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ port })
    });
    const result = await res.json();
    if (res.ok) {
      const alertDiv = document.getElementById('vlcAutoconfigAlert');
      alertDiv.style.display = 'block';
      alertDiv.textContent = result.message || 'VLC successfully configured!';
      document.getElementById('vlcPasswordInput').value = result.password;
      document.getElementById('vlcPasswordInput').type = 'text';
      vlcPasswordRevealed = true;
      const revBtn = document.getElementById('btnRevealVlc');
      if (revBtn) revBtn.textContent = 'Hide';
      fetchState();
      showToast('VLC HTTP configured automatically.');
    } else {
      showToast(result.error || 'Failed to auto-configure VLC.', true);
    }
  } catch (e) {
    showToast('Request failed: ' + e, true);
  } finally {
    btn.disabled = false;
    btn.textContent = originalText;
  }
}

async function saveVlcConfig() {
  const port = parseInt(document.getElementById('vlcPortInput').value, 10) || 8080;
  const pwd = document.getElementById('vlcPasswordInput').value;
  const res = await fetchWithCsrfRetry('/api/web/vlc/config', {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({ port, password: pwd })
  });
  if (res.ok) {
    showToast('VLC settings saved.');
    fetchState(true);
  } else {
    showToast('Failed to save VLC settings.', true);
  }
}

async function skipVlcSetup() {
  const res = await fetchWithCsrfRetry('/api/web/vlc/skip', {
    method: 'POST'
  });
  if (res.ok) {
    document.getElementById('vlcAlertBanner').style.display = 'none';
    fetchState();
    showToast('VLC setup skipped.');
  }
}

async function dismissIpAlert() {
  const res = await fetchWithCsrfRetry('/api/web/dismiss-ip-alert', {
    method: 'POST'
  });
  if (res.ok) {
    document.getElementById('ipAlertBanner').style.display = 'none';
  }
}

async function shutdownServer() {
  if (!confirm('Are you sure you want to shut down the Lazy Assistant PC server?')) return;
  await fetchWithCsrfRetry('/api/web/shutdown', {
    method: 'POST'
  });
  if (webEventSource) {
    try { webEventSource.close(); } catch (_) {}
    webEventSource = null;
  }
  document.body.innerHTML = '<div style="display:flex;align-items:center;justify-content:center;height:100vh;background:#060b14;color:#f8fafc;font-family:sans-serif;text-align:center;padding:24px;"><div><h2 style="margin-bottom:8px;">Server shut down safely</h2><p style="color:#94a3b8;font-size:14px;">You may close this browser tab.</p></div></div>';
}

async function revokeClient(devId) {
  if (!confirm('Revoke access for this device?')) return;
  try {
    const res = await fetchWithCsrfRetry('/api/web/clients/revoke', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ device_id: devId })
    });
    if (res.ok) {
      await fetchState();
      showToast('Device access revoked.');
    } else {
      let errMsg = 'Failed to revoke device.';
      try {
        const data = await res.json();
        if (data && data.error) errMsg = data.error;
      } catch (_) {}
      if (res.status === 403 && errMsg.toLowerCase().includes('csrf')) {
        showToast('Dashboard session expired — reloading...', true);
        setTimeout(() => window.location.reload(), 800);
        return;
      }
      showToast(errMsg, true);
    }
  } catch (e) {
    showToast('Request failed: ' + e, true);
  }
}

async function toggleWebAutostart() {
  const btn = document.getElementById('btnToggleAutostart');
  const nextEnabled = !(currentState && currentState.autostart && currentState.autostart.enabled);
  if (btn) btn.disabled = true;
  try {
    const res = await fetchWithCsrfRetry('/api/web/autostart', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ enabled: nextEnabled })
    });
    const result = await res.json().catch(() => ({}));
    if (res.ok) {
      showToast(nextEnabled ? 'Launch at login enabled.' : 'Launch at login disabled.');
      await fetchState();
    } else {
      showToast(result.error || 'Failed to update launch at login.', true);
    }
  } catch (e) {
    showToast('Request failed: ' + e, true);
  } finally {
    if (btn) btn.disabled = false;
  }
}

async function cancelWebVlcEndAction() {
  try {
    const res = await fetchWithCsrfRetry('/api/web/vlc/end-action/cancel', {
      method: 'POST'
    });
    const result = await res.json().catch(() => ({}));
    if (res.ok) {
      showToast('VLC finish timer cancelled.');
      await fetchState();
    } else {
      showToast(result.error || 'Failed to cancel VLC finish timer.', true);
    }
  } catch (e) {
    showToast('Request failed: ' + e, true);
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

async function cancelWebPowerTimer() {
  try {
    const res = await fetchWithCsrfRetry('/api/web/power/cancel', {
      method: 'POST'
    });
    const result = await res.json().catch(() => ({}));
    if (res.ok) {
      activePowerTimer = null;
      renderPowerTimerBannerNow();
      showToast('Scheduled power timer cancelled.');
      await fetchState();
    } else {
      showToast(result.error || 'Failed to cancel scheduled power timer.', true);
    }
  } catch (e) {
    showToast('Request failed: ' + e, true);
  }
}

function renderAllowedMediaFolders(folders) {
  const container = document.getElementById('vlcMediaFoldersList');
  if (!container) return;
  container.innerHTML = '';
  if (!folders || folders.length === 0) {
    const empty = document.createElement('div');
    empty.style.fontSize = '12px';
    empty.style.color = 'var(--text-muted)';
    empty.textContent = 'No media folders pinned yet.';
    container.appendChild(empty);
    return;
  }
  folders.forEach(folderPath => {
    const row = document.createElement('div');
    row.style.display = 'flex';
    row.style.alignItems = 'center';
    row.style.justifyContent = 'space-between';
    row.style.gap = '8px';
    row.style.padding = '6px 10px';
    row.style.borderRadius = '8px';
    row.style.border = '1px solid var(--border)';
    row.style.background = 'var(--bg-input, rgba(255,255,255,0.03))';

    const label = document.createElement('span');
    label.style.fontSize = '12.5px';
    label.style.fontFamily = 'ui-monospace, SFMono-Regular, Menlo, Consolas, monospace';
    label.style.wordBreak = 'break-all';
    label.textContent = folderPath;

    const btn = document.createElement('button');
    btn.type = 'button';
    btn.className = 'btn btn-danger btn-sm';
    btn.textContent = 'Remove';
    btn.addEventListener('click', () => removeMediaFolder(folderPath));

    row.appendChild(label);
    row.appendChild(btn);
    container.appendChild(row);
  });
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
      if (result.cancelled) {
        return;
      }
      showToast('Media folder added to allowlist.');
      await fetchState();
    } else if (result.picker_unavailable) {
      const fb = document.getElementById('vlcMediaFolderFallback');
      if (fb) fb.style.display = 'flex';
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
  try {
    const res = await fetchWithCsrfRetry('/api/web/vlc/folders/add', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ path: raw })
    });
    const result = await res.json().catch(() => ({}));
    if (res.ok) {
      if (inp) inp.value = '';
      showToast('Media folder added to allowlist.');
      await fetchState();
    } else {
      showToast(result.error || 'Failed to add folder.', true);
    }
  } catch (e) {
    showToast('Request failed: ' + e, true);
  }
}

async function removeMediaFolder(folderPath) {
  try {
    const res = await fetchWithCsrfRetry('/api/web/vlc/folders/remove', {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ path: folderPath })
    });
    const result = await res.json().catch(() => ({}));
    if (res.ok) {
      showToast('Media folder removed.');
      await fetchState();
    } else {
      showToast(result.error || 'Failed to remove media folder.', true);
    }
  } catch (e) {
    showToast('Request failed: ' + e, true);
  }
}

function highlightPairingCardFromHash() {
  if (window.location.hash !== '#pairing') return;
  const card = document.getElementById('pairingCard');
  if (!card) return;
  card.scrollIntoView({ behavior: 'smooth', block: 'center' });
  card.classList.add('card-highlight');
  setTimeout(() => card.classList.remove('card-highlight'), 2400);
}

function startWebEventStream() {
  if (typeof EventSource === 'undefined') return;
  if (webEventSource) {
    try { webEventSource.close(); } catch (_) {}
  }
  webEventSource = new EventSource('/api/web/events');
  webEventSource.onmessage = () => {
    scheduleStateSync();
  };
}

function startPolling() {
  if (pollTimer) clearInterval(pollTimer);
  pollTimer = setInterval(() => {
    if (!document.hidden) fetchState();
  }, 10000);
}

document.addEventListener('visibilitychange', () => {
  if (!document.hidden) fetchState();
});

window.addEventListener('hashchange', highlightPairingCardFromHash);

window.addEventListener('beforeunload', () => {
  if (webEventSource) {
    try { webEventSource.close(); } catch (_) {}
    webEventSource = null;
  }
});

fetchState();
startWebEventStream();
startPolling();
setTimeout(highlightPairingCardFromHash, 150);
</script>
</body>
</html>
"""
