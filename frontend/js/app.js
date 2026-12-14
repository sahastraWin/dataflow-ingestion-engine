/* ============================================================
   DataFlow Console: API client and views.
   Plain JavaScript, no build step, no dependencies.
   ============================================================ */

(() => {
  "use strict";

  const $ = (id) => document.getElementById(id);

  // ---------- Settings storage (falls back to memory when blocked) ----------
  const memory = {};
  const storage = {
    get(key, fallback) {
      try {
        const value = window.localStorage.getItem(key);
        return value === null ? fallback : value;
      } catch {
        return key in memory ? memory[key] : fallback;
      }
    },
    set(key, value) {
      try { window.localStorage.setItem(key, value); } catch { memory[key] = value; }
    },
  };

  function defaultBaseUrl() {
    const { protocol, hostname, port, origin } = window.location;
    if (!protocol.startsWith("http")) return "http://localhost:8080";
    // A static dev server (Live Server on :5500, etc.) is not the API.
    const isLocal = hostname === "localhost" || hostname === "127.0.0.1";
    if (isLocal && port && port !== "8080") return `http://${hostname}:8080`;
    return origin;
  }

  let apiBase = storage.get("dataflow.apiBase", defaultBaseUrl());

  // ---------- API ----------
  async function api(path, options = {}) {
    const res = await fetch(`${apiBase}${path}`, {
      headers: { "Content-Type": "application/json" },
      ...options,
    });
    let body = null;
    const text = await res.text();
    if (text) {
      try { body = JSON.parse(text); } catch { body = text; }
    }
    return { ok: res.ok, status: res.status, headers: res.headers, body };
  }

  const Api = {
    submitJob: (payload) => api("/api/v1/jobs", { method: "POST", body: JSON.stringify(payload) }),
    getJob: (id) => api(`/api/v1/jobs/${id}`),
    listJobs: (status) => api(`/api/v1/jobs${status ? `?status=${status}` : ""}`),
    cancelJob: (id) => api(`/api/v1/jobs/${id}`, { method: "DELETE" }),
    getJobLogs: (id, limit) => api(`/api/v1/jobs/${id}/logs${limit ? `?limit=${limit}` : ""}`),
    efficiency: () => api("/api/v1/metrics/job-efficiency"),
    systemHealth: () => api("/api/v1/metrics/system-health"),
    jobsOverTime: (from, to) => {
      const params = new URLSearchParams();
      if (from) params.set("from", from);
      if (to) params.set("to", to);
      const query = params.toString();
      return api(`/api/v1/metrics/jobs-over-time${query ? `?${query}` : ""}`);
    },
    actuatorHealth: () => api("/actuator/health"),
  };

  // ---------- Helpers ----------
  // Everything that comes from the server is escaped before it reaches innerHTML.
  const esc = (value) => String(value).replace(/[&<>"']/g, (c) => ({
    "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;", "'": "&#39;",
  }[c]));

  const count = (n) => Number(n ?? 0).toLocaleString();
  const badge = (status) => `<span class="badge badge-${esc(status)}">${esc(status)}</span>`;
  const emptyRow = (cols, message) => `<tr><td colspan="${cols}" class="empty-row">${esc(message)}</td></tr>`;

  function fmtDate(iso) {
    if (!iso) return "–";
    const date = new Date(iso);
    return Number.isNaN(date.getTime()) ? iso : date.toLocaleString(undefined, {
      month: "short", day: "numeric", hour: "2-digit", minute: "2-digit", second: "2-digit",
    });
  }

  // One batch, split into valid and rejected records.
  function recordBar(job) {
    const total = job.totalRecords || 0;
    const valid = job.processedRecords || 0;
    const rejected = job.failedRecords || 0;
    const width = (n) => (total ? Math.min(100, (n / total) * 100) : 0);
    const label = total ? `${count(valid)}/${count(total)}` : "–";
    return `<div class="records" title="${count(valid)} valid, ${count(rejected)} rejected">
      <span class="records-track"><i class="valid" style="width:${width(valid)}%"></i><i class="rejected" style="width:${width(rejected)}%"></i></span>
      <span class="num muted">${label}</span>
    </div>`;
  }

  function toast(message, type = "info") {
    const el = document.createElement("div");
    el.className = "toast";
    el.innerHTML = `<span class="dot ${type}"></span><span>${esc(message)}</span>`;
    $("toastStack").appendChild(el);
    setTimeout(() => el.remove(), 4200);
  }

  // ---------- Navigation ----------
  const views = {
    dashboard: ["Pipeline", "Where every job is right now"],
    submit: ["Submit job", "POST /api/v1/jobs"],
    jobs: ["Jobs", "Browse, filter, cancel and inspect"],
    metrics: ["Metrics", "Efficiency, system health and time ranges"],
    health: ["Health", "GET /actuator/health"],
    settings: ["Settings", "Backend connection and theme"],
  };
  let currentView = "dashboard";

  function setView(name) {
    currentView = name;
    document.querySelectorAll(".view").forEach((v) => v.classList.toggle("is-active", v.id === `view-${name}`));
    document.querySelectorAll(".nav-item").forEach((item) => {
      const active = item.dataset.view === name;
      item.classList.toggle("is-active", active);
      if (active) item.setAttribute("aria-current", "page");
      else item.removeAttribute("aria-current");
    });
    [$("viewTitle").textContent, $("viewSubtitle").textContent] = views[name];
    $("sidebar").classList.remove("is-open");
    if (name === "settings") $("settingsBaseUrl").value = apiBase;
    refreshView();
  }

  function refreshView() {
    if (currentView === "dashboard") return refreshDashboard();
    if (currentView === "jobs") return refreshJobs();
    if (currentView === "metrics") return refreshMetrics();
    if (currentView === "health") return refreshHealth();
    return Promise.resolve();
  }

  $("nav").addEventListener("click", (e) => {
    const item = e.target.closest(".nav-item");
    if (item) setView(item.dataset.view);
  });
  document.querySelectorAll("[data-view-link]").forEach((el) => {
    el.addEventListener("click", () => setView(el.dataset.viewLink));
  });
  $("menuToggle").addEventListener("click", () => $("sidebar").classList.toggle("is-open"));
  $("scrim").addEventListener("click", () => $("sidebar").classList.remove("is-open"));
  $("refreshBtn").addEventListener("click", async () => {
    await refreshView();
    pingConnection();
  });

  // ---------- Connection status ----------
  async function pingConnection() {
    const dot = $("connDot");
    const label = $("connLabel");
    try {
      const res = await Api.actuatorHealth();
      dot.className = `dot ${res.ok ? "online" : "offline"}`;
      label.textContent = res.ok ? "Backend online" : `Backend returned ${res.status}`;
    } catch {
      dot.className = "dot offline";
      label.textContent = "Backend unreachable";
    }
  }

  // ---------- Pipeline view ----------
  async function refreshDashboard() {
    try {
      const [eff, health, jobs] = await Promise.all([Api.efficiency(), Api.systemHealth(), Api.listJobs()]);

      if (eff.ok) {
        const b = eff.body;
        $("statQueued").textContent = count(b.pendingJobs);
        $("statRunning").textContent = count(b.runningJobs);
        $("statCompleted").textContent = count(b.completedJobs);
        $("statFailed").textContent = count(b.failedJobs);
        $("statCancelled").textContent = count(b.cancelledJobs);
        $("statTotal").textContent = count(b.totalJobs);
        $("statRecords").textContent = count(b.totalRecordsProcessed);
        const finished = (b.completedJobs ?? 0) + (b.failedJobs ?? 0);
        $("statSuccess").textContent = finished ? `${(b.overallSuccessRate ?? 0).toFixed(1)}%` : "–";
        $("beltIn").classList.toggle("is-live", b.pendingJobs > 0 || b.runningJobs > 0);
        $("beltOut").classList.toggle("is-live", b.runningJobs > 0);
      }
      if (health.ok) $("statHealth").innerHTML = badge(health.body.healthStatus);
      if (jobs.ok && Array.isArray(jobs.body)) {
        renderJobs($("recentJobsBody"), newestFirst(jobs.body).slice(0, 8), false);
      }
    } catch {
      $("recentJobsBody").innerHTML = emptyRow(5, `Cannot reach ${apiBase}. Start the backend, or change the URL in Settings.`);
    }
  }

  const newestFirst = (jobs) => [...jobs].sort((a, b) => b.jobId - a.jobId);

  function renderJobs(tbody, jobs, detailed) {
    if (!jobs.length) {
      tbody.innerHTML = emptyRow(detailed ? 8 : 5, detailed
        ? "No jobs match this filter."
        : "No jobs yet. Send a test batch to see one move through the pipeline.");
      return;
    }
    tbody.innerHTML = jobs.map((j) => `
      <tr class="clickable" data-job-id="${Number(j.jobId)}" tabindex="0">
        <td class="num">#${Number(j.jobId)}</td>
        <td class="name" title="${esc(j.jobName)}">${esc(j.jobName)}</td>
        ${detailed ? `<td class="num">${esc(j.dataType)}</td>` : ""}
        <td>${badge(j.status)}</td>
        <td>${recordBar(j)}</td>
        ${detailed ? `<td class="num">${j.totalRecords ? `${(j.successRate ?? 0).toFixed(1)}%` : "–"}</td>` : ""}
        <td class="num muted">${esc(fmtDate(j.submittedAt))}</td>
        ${detailed ? `<td class="actions">
          <button class="btn small">Inspect</button>
          ${j.status === "PENDING" ? `<button class="btn danger small" data-cancel>Cancel</button>` : ""}
        </td>` : ""}
      </tr>`).join("");
  }

  // One delegated handler per table, so rows can be re-rendered freely.
  ["recentJobsBody", "jobsBody"].forEach((id) => {
    const tbody = $(id);
    tbody.addEventListener("click", (e) => {
      const row = e.target.closest("tr[data-job-id]");
      if (!row) return;
      if (e.target.closest("[data-cancel]")) handleCancel(row.dataset.jobId);
      else openJob(row.dataset.jobId);
    });
    tbody.addEventListener("keydown", (e) => {
      if (e.key === "Enter" && e.target.matches("tr[data-job-id]")) openJob(e.target.dataset.jobId);
    });
  });

  // ---------- Jobs view ----------
  let jobsTimer = null;

  async function refreshJobs() {
    try {
      const res = await Api.listJobs($("jobsStatusFilter").value || undefined);
      if (res.ok) renderJobs($("jobsBody"), newestFirst(res.body), true);
      else $("jobsBody").innerHTML = emptyRow(8, `Could not load jobs (HTTP ${res.status}).`);
    } catch {
      $("jobsBody").innerHTML = emptyRow(8, `Cannot reach ${apiBase}.`);
    }
  }

  function scheduleJobsPoll() {
    clearInterval(jobsTimer);
    if (!$("autoPollToggle").checked) return;
    jobsTimer = setInterval(() => {
      if (currentView === "jobs" && !document.hidden) refreshJobs();
    }, 5000);
  }

  $("jobsStatusFilter").addEventListener("change", refreshJobs);
  $("autoPollToggle").addEventListener("change", scheduleJobsPoll);

  async function handleCancel(id) {
    try {
      const res = await Api.cancelJob(id);
      if (res.ok) toast(`Job #${id} cancelled`, "success");
      else toast(`Cancel failed: ${res.body?.message || res.status}`, "error");
      refreshView();
    } catch (err) {
      toast(`Cancel failed: ${err.message}`, "error");
    }
  }

  // ---------- Submit ----------
  const samples = {
    csv: {
      name: "sales-csv", type: "CSV",
      content: `transaction_id,product_id,customer_id,price,quantity,category
TXN001,PROD_A,CUST_001,29.99,2,Electronics
TXN002,PROD_B,CUST_002,15.00,1,Books
TXN003,PROD_C,CUST_003,49.99,3,Clothing`,
    },
    json: {
      name: "orders-json", type: "JSON",
      content: JSON.stringify([
        { transaction_id: "T001", product_id: "P001", customer_id: "C001", price: 29.99, quantity: 5 },
        { transaction_id: "T002", product_id: "P002", customer_id: "C002", price: 15.0, quantity: 2 },
      ], null, 2),
    },
    bad: {
      name: "validation-test", type: "CSV",
      content: `transaction_id,product_id,customer_id,price,quantity,category
TXN001,PROD_A,CUST_001,29.99,2,Electronics
TXN004,PROD_D,CUST_004,bad_price,1,Toys`,
    },
  };

  document.querySelectorAll("[data-template]").forEach((button) => {
    button.addEventListener("click", () => {
      const sample = samples[button.dataset.template];
      if (!sample) { $("f-rawContent").value = ""; return; }
      $("f-dataType").value = sample.type;
      $("f-rawContent").value = sample.content;
      if (!$("f-jobName").value) $("f-jobName").value = sample.name;
    });
  });

  async function submit(payload) {
    const box = $("submitResponse");
    try {
      const res = await Api.submitJob(payload);
      box.className = `response-box ${res.ok ? "ok" : "err"}`;
      box.textContent = JSON.stringify({
        httpStatus: res.status,
        body: res.body,
        rateLimitHeaders: {
          limit: res.headers.get("X-RateLimit-Limit"),
          remaining: res.headers.get("X-RateLimit-Remaining"),
          reset: res.headers.get("X-RateLimit-Reset"),
        },
      }, null, 2);
      if (res.ok) toast(`Job #${res.body.jobId} accepted`, "success");
      else toast(res.body?.message || `Submission failed (HTTP ${res.status})`, "error");
      refreshView();
    } catch (err) {
      box.className = "response-box err";
      box.textContent = `Network error: ${err.message}\n\nIs the backend running at ${apiBase}?`;
      toast("Cannot reach the backend", "error");
    }
  }

  $("submitForm").addEventListener("submit", async (e) => {
    e.preventDefault();
    const jobName = $("f-jobName").value.trim();
    const rawContent = $("f-rawContent").value;
    if (!jobName || !rawContent.trim()) {
      toast("Job name and raw content are required", "error");
      return;
    }
    const button = $("submitJobBtn");
    button.disabled = true;
    button.querySelector(".spinner").hidden = false;
    await submit({ jobName, rawContent, dataType: $("f-dataType").value, priority: Number($("f-priority").value) });
    button.disabled = false;
    button.querySelector(".spinner").hidden = true;
  });

  document.querySelectorAll("[data-sample]").forEach((button) => {
    button.addEventListener("click", async () => {
      const sample = samples[button.dataset.sample];
      button.disabled = true;
      await submit({ jobName: `${sample.name}-${Date.now().toString().slice(-6)}`, dataType: sample.type, priority: 1, rawContent: sample.content });
      button.disabled = false;
    });
  });

  // ---------- Job detail ----------
  let modalTimer = null;
  let modalJobId = null;
  let modalOpener = null;

  async function openJob(id) {
    modalJobId = id;
    modalOpener = document.activeElement;
    $("modalBackdrop").classList.add("is-open");
    $("appShell").inert = true;
    $("modalClose").focus();
    $("modalTitle").textContent = `Job #${id}`;
    $("modalStats").innerHTML = "";
    $("modalLogs").innerHTML = "";
    $("modalCancelBtn").disabled = true;
    clearInterval(modalTimer);
    modalTimer = setInterval(() => {
      if ($("modalAutoPoll").checked) refreshModal();
    }, 3000);
    await refreshModal();
  }

  function closeModal() {
    if (!modalJobId) return;
    modalJobId = null;
    clearInterval(modalTimer);
    $("modalBackdrop").classList.remove("is-open");
    $("appShell").inert = false;
    modalOpener?.focus?.();
  }

  $("modalClose").addEventListener("click", closeModal);
  $("modalBackdrop").addEventListener("click", (e) => { if (e.target === $("modalBackdrop")) closeModal(); });
  document.addEventListener("keydown", (e) => { if (e.key === "Escape") closeModal(); });
  $("modalCancelBtn").addEventListener("click", async () => {
    await handleCancel(modalJobId);
    refreshModal();
  });

  async function refreshModal() {
    const id = modalJobId;
    if (!id) return;
    try {
      const [job, logs] = await Promise.all([Api.getJob(id), Api.getJobLogs(id, $("modalLogLimit").value)]);
      if (id !== modalJobId) return; // another job was opened meanwhile
      if (job.ok) renderModalStats(job.body);
      if (logs.ok) renderModalLogs(logs.body);
    } catch (err) {
      toast(`Could not refresh the job: ${err.message}`, "error");
    }
  }

  function renderModalStats(job) {
    const tile = (label, value, cls = "") => `<div class="tile"><dt>${label}</dt><dd class="${cls}">${value}</dd></div>`;
    $("modalStats").innerHTML =
      tile("Status", badge(job.status), "text") +
      tile("Data type", esc(job.dataType)) +
      tile("Total records", count(job.totalRecords)) +
      tile("Processed", count(job.processedRecords)) +
      tile("Rejected", count(job.failedRecords)) +
      tile("Success rate", job.totalRecords ? `${(job.successRate ?? 0).toFixed(1)}%` : "–") +
      tile("Submitted", esc(fmtDate(job.submittedAt)), "text") +
      tile("Duration", job.durationSeconds >= 0 ? `${Number(job.durationSeconds)}s` : "–") +
      tile("Client", esc(job.clientId || "–"), "text") +
      (job.errorMessage ? `<div class="tile wide"><dt>Error</dt><dd class="text">${esc(job.errorMessage)}</dd></div>` : "");
    $("modalCancelBtn").disabled = job.status !== "PENDING";
  }

  function renderModalLogs(logs) {
    $("modalLogs").innerHTML = logs.length
      ? logs.map((l) => `
        <div class="log-entry">
          <span class="log-level ${esc(l.logLevel)}">${esc(l.logLevel)}</span>
          <div>
            <div class="log-message">${esc(l.message)}</div>
            <div class="log-meta">${esc(l.stage || "–")} · ${esc(fmtDate(l.createdAt))}</div>
          </div>
        </div>`).join("")
      : `<div class="empty-row">No log entries yet.</div>`;
  }

  $("modalLogLimit").addEventListener("change", refreshModal);

  // ---------- Metrics ----------
  async function refreshMetrics() {
    try {
      const [eff, health] = await Promise.all([Api.efficiency(), Api.systemHealth()]);
      if (eff.ok) {
        const b = eff.body;
        const fields = {
          mTotal: b.totalJobs, mCompleted: b.completedJobs, mFailed: b.failedJobs, mPending: b.pendingJobs,
          mRunning: b.runningJobs, mCancelled: b.cancelledJobs, mRecords: b.totalRecordsProcessed,
        };
        Object.entries(fields).forEach(([id, value]) => { $(id).textContent = count(value); });
        $("mSuccessRate").textContent = `${(b.overallSuccessRate ?? 0).toFixed(1)}%`;
        $("mThroughput").textContent = (b.averageProcessingRatePerSecond ?? 0).toFixed(1);
      }
      if (health.ok) {
        const h = health.body;
        $("hStatus").innerHTML = badge(h.healthStatus);
        $("hQueue").textContent = count(h.queueDepth);
        $("hActive").textContent = count(h.activeJobs);
        $("hRecentFail").textContent = count(h.recentFailuresLastHour);
        $("hThreads").textContent = count(h.activeThreadCount);
        $("hMem").textContent = `${count(h.jvmUsedMemoryMb)} / ${count(h.jvmMaxMemoryMb)} MB`;
        const pct = Number(h.jvmMemoryUsagePercent ?? 0);
        $("hMemPct").textContent = `${pct.toFixed(1)}%`;
        $("hMemBar").style.width = `${Math.min(100, pct)}%`;
      }
    } catch (err) {
      toast(`Could not load metrics: ${err.message}`, "error");
    }
  }

  $("rangeQueryBtn").addEventListener("click", async () => {
    const box = $("rangeResult");
    try {
      const res = await Api.jobsOverTime($("rangeFrom").value, $("rangeTo").value);
      box.className = `response-box ${res.ok ? "ok" : "err"}`;
      box.textContent = JSON.stringify(res.body, null, 2);
    } catch (err) {
      box.className = "response-box err";
      box.textContent = `Network error: ${err.message}`;
    }
  });

  // ---------- Health ----------
  async function refreshHealth() {
    const text = $("healthStatusText");
    const sub = $("healthStatusSub");
    const body = $("healthBody");
    try {
      const res = await Api.actuatorHealth();
      const status = res.body?.status || (res.ok ? "UP" : "DOWN");
      text.className = `health-status ${status === "UP" ? "up" : "down"}`;
      text.textContent = status;
      sub.textContent = `HTTP ${res.status} from ${apiBase}`;
      const components = Object.entries(res.body?.components || {});
      body.innerHTML = components.length
        ? components.map(([name, c]) => `
          <tr>
            <td>${esc(name)}</td>
            <td>${badge(c.status)}</td>
            <td class="num muted">${c.details ? esc(JSON.stringify(c.details)) : "–"}</td>
          </tr>`).join("")
        : emptyRow(3, "No component details returned.");
    } catch (err) {
      text.className = "health-status down";
      text.textContent = "UNREACHABLE";
      sub.textContent = `${err.message}. Check the API base URL in Settings.`;
      body.innerHTML = emptyRow(3, `Could not reach ${apiBase}`);
    }
  }
  $("healthRefreshBtn").addEventListener("click", refreshHealth);

  // ---------- Settings ----------
  const typedUrl = () => $("settingsBaseUrl").value.trim().replace(/\/$/, "");

  function useBaseUrl(url, message) {
    apiBase = url;
    storage.set("dataflow.apiBase", url);
    $("settingsBaseUrl").value = url;
    toast(message, "success");
    pingConnection();
  }

  $("settingsForm").addEventListener("submit", (e) => {
    e.preventDefault();
    if (!typedUrl()) { toast("Enter a base URL first", "error"); return; }
    useBaseUrl(typedUrl(), "API base URL saved");
  });
  $("settingsResetBtn").addEventListener("click", () => useBaseUrl(defaultBaseUrl(), "Reset to default URL"));
  $("settingsTestBtn").addEventListener("click", async () => {
    const box = $("settingsTestResult");
    const url = typedUrl() || apiBase;
    box.className = "response-box empty";
    box.textContent = "Testing…";
    try {
      const res = await fetch(`${url}/actuator/health`);
      const json = await res.json().catch(() => ({}));
      box.className = `response-box ${res.ok ? "ok" : "err"}`;
      box.textContent = `HTTP ${res.status}\n${JSON.stringify(json, null, 2)}`;
    } catch (err) {
      box.className = "response-box err";
      box.textContent = `Failed to reach ${url}\n\n${err.message}\n\nCheck that the backend is running, the port is right, and CORS_ALLOWED_ORIGINS includes this page's origin.`;
    }
  });

  // ---------- Boot ----------
  window.DataFlow = { setView };
  pingConnection();
  setInterval(pingConnection, 15000);
  setInterval(() => {
    if (currentView === "dashboard" && !document.hidden) refreshDashboard();
  }, 3000);
  scheduleJobsPoll();
  refreshDashboard();
})();
