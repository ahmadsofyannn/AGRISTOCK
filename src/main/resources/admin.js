let adminOverviewData = null;
let currentAdminPage = "admin-overview";
let editingMemberId = null;
let currentMemberDetailData = null;
let adminPeriod = {
  year: new Date().getFullYear(),
  month: new Date().toISOString().slice(5, 7)
};

const defaultDatePart = () => ({ day: "", month: "", year: "" });

const defaultDetailFilters = () => ({
  prodDate: defaultDatePart(),
  prodSearch: "",
  prodCategory: "all",
  prodStatus: "all",
  harvDate: defaultDatePart(),
  harvSearch: "",
  saleDate: defaultDatePart(),
  saleSearch: "",
  costDate: defaultDatePart(),
  costSearch: "",
  costCategory: "all"
});

let adminDetailFilters = defaultDetailFilters();

function resetDetailFilterInputsOnly() {
  adminDetailFilters = defaultDetailFilters();
  for (const prefix of ["admProd", "admHarv", "admSale", "admCost"]) {
    for (const suffix of ["DayFilter", "MonthFilter", "YearFilter"]) {
      const el = document.getElementById(`${prefix}${suffix}`);
      if (el) el.value = "";
    }
  }
  for (const id of ["admProdSearchInput", "admHarvSearchInput", "admSaleSearchInput", "admCostSearchInput"]) {
    const el = document.getElementById(id);
    if (el) el.value = "";
  }
  const prodCat = document.getElementById("admProdCategoryFilter");
  if (prodCat) prodCat.value = "all";
  const prodSt = document.getElementById("admProdStatusFilter");
  if (prodSt) prodSt.value = "all";
  const costCat = document.getElementById("admCostCategoryFilter");
  if (costCat) costCat.value = "all";
}

function formatDateId(rawDate) {
  const s = String(rawDate || "").trim();
  const isoMatch = s.match(/^(\d{4})-(\d{2})-(\d{2})/);
  if (isoMatch) return `${isoMatch[3]}/${isoMatch[2]}/${isoMatch[1]}`;
  return s;
}

function matchesDateParts(itemDate, partFilter) {
  const f = partFilter || defaultDatePart();
  const dayInput = String(f.day || "").trim();
  const monthInput = String(f.month || "").trim();
  const yearInput = String(f.year || "").trim();

  if (!dayInput && !monthInput && !yearInput) return true;

  const raw = String(itemDate || "").trim();
  if (!raw) return false;

  const formatted = formatDateId(raw);
  const slashParts = formatted.split("/");
  const isoParts = raw.split("-");

  const itemDay = (slashParts[0] || isoParts[2] || "").replace(/^0+/, "");
  const itemMonth = (slashParts[1] || isoParts[1] || "").replace(/^0+/, "");
  const itemYear = slashParts[2] || isoParts[0] || "";

  if (dayInput && itemDay !== dayInput.replace(/^0+/, "")) return false;
  if (monthInput && itemMonth !== monthInput.replace(/^0+/, "")) return false;
  if (yearInput && !itemYear.startsWith(yearInput)) return false;

  return true;
}

function dateFilterInputsHtml(prefix, partFilter, ariaPrefix) {
  const f = partFilter || defaultDatePart();
  return `
    <div class="date-parts-group" role="group" aria-label="Filter ${esc(ariaPrefix)} berdasarkan tanggal, bulan, dan tahun">
      <input id="${prefix}DayFilter" type="number" min="1" max="31" step="1" class="date-part-input" placeholder="Tgl" value="${esc(f.day)}" aria-label="Tanggal ${esc(ariaPrefix)}">
      <input id="${prefix}MonthFilter" type="number" min="1" max="12" step="1" class="date-part-input" placeholder="Bulan" value="${esc(f.month)}" aria-label="Bulan ${esc(ariaPrefix)}">
      <input id="${prefix}YearFilter" type="number" min="1" max="9999" step="1" class="date-part-input year" placeholder="Tahun" value="${esc(f.year)}" aria-label="Tahun ${esc(ariaPrefix)}">
    </div>
  `;
}

window.initAdminUI = async function (forceReload = false) {
  if (forceReload) adminOverviewData = null;
  document.querySelectorAll("#adminNavigation .nav-item").forEach(btn => {
    btn.onclick = () => {
      editingMemberId = null;
      document.querySelectorAll("#adminNavigation .nav-item").forEach(b => b.classList.remove("active"));
      btn.classList.add("active");
      openAdminSection(btn.dataset.adminPage);
    };
  });
  await openAdminSection(currentAdminPage);
};

async function openAdminSection(section) {
  currentAdminPage = section;
  const labels = {
    "admin-overview": "Dashboard Anggota",
    "admin-detail": "Detail Data Anggota",
    "admin-accounts": "Kelola Akun Anggota"
  };
  document.getElementById("crumb").textContent = labels[section] || "Dashboard Anggota";

  if (!adminOverviewData) {
    adminOverviewData = await api("/admin/overview");
  }

  if (section === "admin-overview") renderAdminOverview(adminOverviewData);
  else if (section === "admin-detail") await renderAdminMemberDetailPage(adminOverviewData.members || []);
  else if (section === "admin-accounts") renderAdminAccountsPage(adminOverviewData.members || []);
}

function renderAdminOverview(data) {
  document.getElementById("pageContent").innerHTML = `
    <header class="page-heading">
      <div>
        <h1>Dashboard anggota</h1>
        <p>Rekap gabungan seluruh anggota. Klik "Ringkasan &amp; Laporan" pada anggota aktif untuk memantau satu anggota saja.</p>
      </div>
      <span class="pill">Read-Only Monitoring</span>
    </header>

    <section class="summary-board" aria-label="Rekap gabungan anggota">
      <div class="summary-intro">
        <div>
          <span class="summary-kicker">REKAP GABUNGAN ANGGOTA</span>
          <h2>Ringkasan Produksi Sawah</h2>
        </div>
        <p>Angka di bawah ini adalah akumulasi dari seluruh akun anggota yang terdaftar.</p>
      </div>
      <div class="metric-grid">
        <div class="metric-item mint"><span class="metric-label">Jumlah anggota</span><strong>${data.totalMembers}</strong><small>Akun petani terdaftar</small></div>
        <div class="metric-item peach"><span class="metric-label">Total komoditas</span><strong>${data.totalProducts}</strong><small>Produk seluruh anggota</small></div>
        <div class="metric-item blue"><span class="metric-label">Total hasil panen</span><strong>${qty(data.totalHarvestKg)}</strong><small>Akumulasi panen sawah</small></div>
        <div class="metric-item lavender"><span class="metric-label">Total terjual</span><strong>${qty(data.totalSoldKg)}</strong><small>Akumulasi penjualan</small></div>
        <div class="metric-item yellow"><span class="metric-label">Total pendapatan</span><strong>${money(data.totalRevenue)}</strong><small>Nilai penjualan gabungan</small></div>
        <div class="metric-item rose"><span class="metric-label">Sisa stok tersedia</span><strong>${qty(data.totalStockKg)}</strong><small>Persediaan gabungan</small></div>
      </div>
    </section>

    <section class="table-panel section-gap" aria-label="Ringkasan per anggota">
      <div class="panel-head">
        <div><h3>Ringkasan per Anggota</h3><p>Anggota nonaktif harus diaktifkan terlebih dahulu di Kelola Akun Anggota agar laporannya bisa dipilih</p></div>
      </div>
      <div class="table-wrap">
        <table>
          <thead><tr><th>Anggota / Usaha</th><th>Status</th><th>Produk</th><th>Total panen</th><th>Terjual</th><th>Sisa stok</th><th>Pendapatan</th><th>Aksi</th></tr></thead>
          <tbody>${data.members.length ? data.members.map(m => {
            const active = m.isActive !== false;
            return `
            <tr>
              <td><span class="product-name">${esc(m.displayName)}</span><span class="subtext">${esc(m.email || m.username || "")}</span></td>
              <td>${active ? '<span class="pill">Aktif</span>' : '<span class="pill warn">Nonaktif</span>'}</td>
              <td>${m.productCount}</td>
              <td><strong>${qty(m.totalHarvestKg)}</strong></td>
              <td>${qty(m.totalSoldKg)}</td>
              <td>${qty(m.totalStockKg)}</td>
              <td><strong>${money(m.totalRevenue)}</strong></td>
              <td>${active
                ? `<button type="button" class="icon-btn" onclick="jumpToMemberDetail(${m.userId})">Ringkasan &amp; Laporan</button>`
                : `<span class="subtext">Nonaktif</span>`}</td>
            </tr>
          `;
          }).join("") : `<tr><td colspan="8"><div class="empty">Belum ada akun anggota terdaftar.</div></td></tr>`}</tbody>
        </table>
      </div>
    </section>
  `;
}

window.jumpToMemberDetail = async function (memberId) {
  const activeMembers = (adminOverviewData?.members || []).filter(m => m.isActive !== false);
  const chosen = activeMembers.find(m => Number(m.userId) === Number(memberId));
  if (!chosen) {
    toast("Aktifkan akun anggota terlebih dahulu untuk melihat laporannya.");
    return;
  }
  window._selectedAdminMemberId = Number(chosen.userId);
  document.querySelectorAll("#adminNavigation .nav-item").forEach(b => {
    b.classList.toggle("active", b.dataset.adminPage === "admin-detail");
  });
  await openAdminSection("admin-detail");
};

function renderFilteredRows({ items, predicate, infoId, tbodyId, singularLabel, colSpan, renderRow }) {
  const list = items || [];
  const filtered = list.filter(predicate);
  const infoEl = document.getElementById(infoId);
  if (infoEl) infoEl.textContent = `Menampilkan ${filtered.length} dari ${list.length} ${singularLabel}`;
  const tbody = document.getElementById(tbodyId);
  if (!tbody) return;
  tbody.innerHTML = filtered.length
    ? filtered.map(renderRow).join("")
    : `<tr><td colspan="${colSpan}"><div class="empty">Tidak ada ${esc(singularLabel)} yang cocok dengan filter.</div></td></tr>`;
}

function renderFilteredProductRows(products) {
  const f = adminDetailFilters;
  const q = (f.prodSearch || "").trim().toLowerCase();
  renderFilteredRows({
    items: products,
    infoId: "admProdCountInfo",
    tbodyId: "admProdRows",
    singularLabel: "produk",
    colSpan: 7,
    predicate: p =>
      matchesDateParts(p.date, f.prodDate) &&
      (!q || String(p.name || "").toLowerCase().includes(q)) &&
      (f.prodCategory === "all" || String(p.category || "") === f.prodCategory) &&
      (f.prodStatus === "all" || (f.prodStatus === "low" && !!p.lowStock) || (f.prodStatus === "safe" && !p.lowStock)),
    renderRow: p => `
      <tr>
        <td>${esc(formatDateId(p.date) || "-")}</td>
        <td><span class="product-name">${esc(p.name)}</span></td>
        <td>${esc(p.category)}</td>
        <td>${money(p.pricePerKg)}</td>
        <td><strong>${qty(p.stock)}</strong></td>
        <td>${qty(p.minStock)}</td>
        <td>${p.lowStock ? '<span class="pill warn">Stok rendah</span>' : '<span class="pill">Stok aman</span>'}</td>
      </tr>`
  });
}

function renderFilteredHarvestRows(harvests) {
  const f = adminDetailFilters;
  const q = (f.harvSearch || "").trim().toLowerCase();
  renderFilteredRows({
    items: harvests,
    infoId: "admHarvCountInfo",
    tbodyId: "admHarvRows",
    singularLabel: "data panen",
    colSpan: 4,
    predicate: h => matchesDateParts(h.date, f.harvDate) && (!q || String(h.productName || "").toLowerCase().includes(q)),
    renderRow: h => `<tr><td>${esc(formatDateId(h.date))}</td><td><span class="product-name">${esc(h.productName)}</span></td><td><strong>${qty(h.quantityKg)}</strong></td><td>${esc(h.note || "-")}</td></tr>`
  });
}

function renderFilteredSaleRows(sales) {
  const f = adminDetailFilters;
  const q = (f.saleSearch || "").trim().toLowerCase();
  renderFilteredRows({
    items: sales,
    infoId: "admSaleCountInfo",
    tbodyId: "admSaleRows",
    singularLabel: "penjualan",
    colSpan: 5,
    predicate: s => matchesDateParts(s.date, f.saleDate) && (!q || String(s.productName || "").toLowerCase().includes(q)),
    renderRow: s => `<tr><td>${esc(formatDateId(s.date))}</td><td><span class="product-name">${esc(s.productName)}</span></td><td>${qty(s.quantityKg)}</td><td>${money(s.unitPrice)}</td><td><strong>${money(s.totalPrice)}</strong></td></tr>`
  });
}

function renderFilteredCostRows(costs) {
  const f = adminDetailFilters;
  const q = (f.costSearch || "").trim().toLowerCase();
  renderFilteredRows({
    items: costs,
    infoId: "admCostCountInfo",
    tbodyId: "admCostRows",
    singularLabel: "biaya usaha",
    colSpan: 5,
    predicate: c =>
      matchesDateParts(c.date, f.costDate) &&
      (!q || String(c.need || "").toLowerCase().includes(q)) &&
      (f.costCategory === "all" || String(c.category || "") === f.costCategory),
    renderRow: c => `<tr><td>${esc(formatDateId(c.date))}</td><td><span class="product-name">${esc(c.need)}</span></td><td><span class="pill ${c.category === "Produksi" ? "production" : "operational"}">${esc(c.category)}</span></td><td><strong>${money(c.amount)}</strong></td><td>${esc(c.note || "-")}</td></tr>`
  });
}

function syncCategoryOptions(products) {
  const selectEl = document.getElementById("admProdCategoryFilter");
  if (!selectEl) return;
  const baseCats = ["Sayuran", "Buah", "Umbi-umbian", "Biji-bijian", "Lainnya"];
  const extraCats = (products || []).map(p => String(p.category || "").trim()).filter(Boolean);
  const allCats = Array.from(new Set([...baseCats, ...extraCats]));
  if (adminDetailFilters.prodCategory !== "all" && !allCats.includes(adminDetailFilters.prodCategory)) {
    adminDetailFilters.prodCategory = "all";
  }
  selectEl.innerHTML =
    `<option value="all" ${adminDetailFilters.prodCategory === "all" ? "selected" : ""}>Semua kategori</option>` +
    allCats.map(cat => `<option value="${esc(cat)}" ${adminDetailFilters.prodCategory === cat ? "selected" : ""}>${esc(cat)}</option>`).join("");
}

function bindDatePartControls(prefix, filterKey, onApply) {
  for (const [suffix, partKey] of [["DayFilter", "day"], ["MonthFilter", "month"], ["YearFilter", "year"]]) {
    const el = document.getElementById(`${prefix}${suffix}`);
    if (!el) continue;
    el.oninput = () => {
      adminDetailFilters[filterKey][partKey] = el.value;
      onApply();
    };
  }
}

function bindFilterControls(controls, onApply, onReset, datePartConfig = null) {
  if (datePartConfig) {
    bindDatePartControls(datePartConfig.prefix, datePartConfig.filterKey, onApply);
  }
  for (const [id, eventName, key, defaultVal] of controls) {
    const el = document.getElementById(id);
    if (!el) continue;
    el[eventName] = () => {
      adminDetailFilters[key] = el.value;
      onApply();
    };
  }
  const resetEl = document.getElementById(onReset.resetId);
  if (resetEl) {
    resetEl.onclick = () => {
      if (datePartConfig) {
        adminDetailFilters[datePartConfig.filterKey] = defaultDatePart();
        for (const suffix of ["DayFilter", "MonthFilter", "YearFilter"]) {
          const el = document.getElementById(`${datePartConfig.prefix}${suffix}`);
          if (el) el.value = "";
        }
      }
      for (const [id, , key, defaultVal] of controls) {
        adminDetailFilters[key] = defaultVal;
        const el = document.getElementById(id);
        if (el) el.value = defaultVal;
      }
      onApply();
    };
  }
}

function bindMemberDetailFilterEvents() {
  bindFilterControls(
    [
      ["admProdSearchInput", "oninput", "prodSearch", ""],
      ["admProdCategoryFilter", "onchange", "prodCategory", "all"],
      ["admProdStatusFilter", "onchange", "prodStatus", "all"]
    ],
    () => renderFilteredProductRows(currentMemberDetailData?.products || []),
    { resetId: "admProdResetBtn" },
    { prefix: "admProd", filterKey: "prodDate" }
  );

  bindFilterControls(
    [
      ["admHarvSearchInput", "oninput", "harvSearch", ""]
    ],
    () => renderFilteredHarvestRows(currentMemberDetailData?.harvests || []),
    { resetId: "admHarvResetBtn" },
    { prefix: "admHarv", filterKey: "harvDate" }
  );

  bindFilterControls(
    [
      ["admSaleSearchInput", "oninput", "saleSearch", ""]
    ],
    () => renderFilteredSaleRows(currentMemberDetailData?.sales || []),
    { resetId: "admSaleResetBtn" },
    { prefix: "admSale", filterKey: "saleDate" }
  );

  bindFilterControls(
    [
      ["admCostSearchInput", "oninput", "costSearch", ""],
      ["admCostCategoryFilter", "onchange", "costCategory", "all"]
    ],
    () => renderFilteredCostRows(currentMemberDetailData?.costs || []),
    { resetId: "admCostResetBtn" },
    { prefix: "admCost", filterKey: "costDate" }
  );
}

async function renderAdminMemberDetailPage(members) {
  const activeMembers = members.filter(m => m.isActive !== false);
  const currentSelected = activeMembers.find(m => Number(m.userId) === Number(window._selectedAdminMemberId));
  const activeId = currentSelected ? Number(currentSelected.userId) : (activeMembers[0] ? Number(activeMembers[0].userId) : null);
  if (activeId !== null) window._selectedAdminMemberId = activeId;

  const monthOptions = Array.from({ length: 12 }, (_, i) => {
    const m = String(i + 1).padStart(2, "0");
    const label = new Intl.DateTimeFormat("id-ID", { month: "long" }).format(new Date(`2020-${m}-01T00:00:00`));
    return `<option value="${m}" ${m === adminPeriod.month ? "selected" : ""}>${label}</option>`;
  }).join("");

  document.getElementById("pageContent").innerHTML = `
    <header class="page-heading">
      <div>
        <h1>Ringkasan &amp; laporan per anggota</h1>
        <p>Hanya akun anggota berstatus aktif yang dapat dipilih dan ditampilkan laporannya.</p>
      </div>
      <div class="period-filters">
        <label>Anggota aktif
          <select id="adminMemberPicker" ${activeMembers.length ? "" : "disabled"}>
            ${activeMembers.length
              ? activeMembers.map(m => `<option value="${Number(m.userId)}" ${Number(m.userId) === Number(activeId) ? "selected" : ""}>${esc(m.displayName)}</option>`).join("")
              : `<option value="">Tidak ada anggota aktif</option>`}
          </select>
        </label>
        <label>Bulannya
          <select id="adminMonthFilter" ${activeMembers.length ? "" : "disabled"}>${monthOptions}</select>
        </label>
        <label>Tahun
          <input id="adminYearFilter" type="number" min="1" max="9999" step="1" value="${adminPeriod.year}" ${activeMembers.length ? "" : "disabled"}>
        </label>
      </div>
    </header>

    ${activeMembers.length ? `
      <div id="admMemberSummaryBox"></div>
      <div id="admMemberReportBox" class="section-gap"></div>

      <section class="table-panel section-gap" aria-label="Produk dan stok anggota">
        <div class="panel-head">
          <div><h3>Produk &amp; Stok Anggota</h3></div>
          <span class="subtext" id="admProdCountInfo"></span>
        </div>
        <div class="detail-filter-bar">
          ${dateFilterInputsHtml("admProd", adminDetailFilters.prodDate, "produk")}
          <input id="admProdSearchInput" type="search" class="detail-search-input" placeholder="Cari nama produk..." value="${esc(adminDetailFilters.prodSearch)}">
          <select id="admProdCategoryFilter" class="detail-select" aria-label="Filter kategori produk">
            <option value="all">Semua kategori</option>
          </select>
          <select id="admProdStatusFilter" class="detail-select" aria-label="Filter status stok">
            <option value="all" ${adminDetailFilters.prodStatus === "all" ? "selected" : ""}>Semua status</option>
            <option value="safe" ${adminDetailFilters.prodStatus === "safe" ? "selected" : ""}>Stok aman</option>
            <option value="low" ${adminDetailFilters.prodStatus === "low" ? "selected" : ""}>Stok rendah</option>
          </select>
          <button type="button" class="icon-btn" id="admProdResetBtn">Reset</button>
        </div>
        <div class="table-wrap">
          <table>
            <thead><tr><th>Tanggal</th><th>Produk</th><th>Kategori</th><th>Harga / kg</th><th>Stok</th><th>Batas min</th><th>Status</th></tr></thead>
            <tbody id="admProdRows"></tbody>
          </table>
        </div>
      </section>

      <section class="table-panel section-gap" aria-label="Riwayat panen">
        <div class="panel-head">
          <div><h3>Riwayat Panen</h3></div>
          <span class="subtext" id="admHarvCountInfo"></span>
        </div>
        <div class="detail-filter-bar">
          ${dateFilterInputsHtml("admHarv", adminDetailFilters.harvDate, "panen")}
          <input id="admHarvSearchInput" type="search" class="detail-search-input" placeholder="Cari nama produk panen..." value="${esc(adminDetailFilters.harvSearch)}">
          <button type="button" class="icon-btn" id="admHarvResetBtn">Reset</button>
        </div>
        <div class="table-wrap">
          <table>
            <thead><tr><th>Tanggal</th><th>Produk</th><th>Jumlah panen</th><th>Catatan</th></tr></thead>
            <tbody id="admHarvRows"></tbody>
          </table>
        </div>
      </section>

      <section class="table-panel section-gap" aria-label="Riwayat penjualan">
        <div class="panel-head">
          <div><h3>Riwayat Penjualan</h3></div>
          <span class="subtext" id="admSaleCountInfo"></span>
        </div>
        <div class="detail-filter-bar">
          ${dateFilterInputsHtml("admSale", adminDetailFilters.saleDate, "penjualan")}
          <input id="admSaleSearchInput" type="search" class="detail-search-input" placeholder="Cari nama produk terjual..." value="${esc(adminDetailFilters.saleSearch)}">
          <button type="button" class="icon-btn" id="admSaleResetBtn">Reset</button>
        </div>
        <div class="table-wrap">
          <table>
            <thead><tr><th>Tanggal</th><th>Produk</th><th>Terjual</th><th>Harga / kg</th><th>Total</th></tr></thead>
            <tbody id="admSaleRows"></tbody>
          </table>
        </div>
      </section>

      <section class="table-panel section-gap" aria-label="Biaya usaha">
        <div class="panel-head">
          <div><h3>Biaya Usaha</h3></div>
          <span class="subtext" id="admCostCountInfo"></span>
        </div>
        <div class="detail-filter-bar">
          ${dateFilterInputsHtml("admCost", adminDetailFilters.costDate, "biaya")}
          <input id="admCostSearchInput" type="search" class="detail-search-input" placeholder="Cari kebutuhan biaya..." value="${esc(adminDetailFilters.costSearch)}">
          <select id="admCostCategoryFilter" class="detail-select" aria-label="Filter kategori biaya">
            <option value="all" ${adminDetailFilters.costCategory === "all" ? "selected" : ""}>Semua kategori</option>
            <option value="Produksi" ${adminDetailFilters.costCategory === "Produksi" ? "selected" : ""}>Produksi</option>
            <option value="Operasional" ${adminDetailFilters.costCategory === "Operasional" ? "selected" : ""}>Operasional</option>
          </select>
          <button type="button" class="icon-btn" id="admCostResetBtn">Reset</button>
        </div>
        <div class="table-wrap">
          <table>
            <thead><tr><th>Tanggal</th><th>Kebutuhan</th><th>Kategori</th><th>Nominal</th><th>Catatan</th></tr></thead>
            <tbody id="admCostRows"></tbody>
          </table>
        </div>
      </section>
    ` : `
      <section class="table-panel">
        <div class="empty">Tidak ada anggota aktif saat ini. Aktifkan akun anggota terlebih dahulu pada menu <strong>Kelola Akun Anggota</strong> untuk melihat laporannya.</div>
      </section>
    `}
  `;

  if (!activeMembers.length) return;

  bindMemberDetailFilterEvents();

  const picker = document.getElementById("adminMemberPicker");
  const monthEl = document.getElementById("adminMonthFilter");
  const yearEl = document.getElementById("adminYearFilter");

  async function loadDetail(id) {
    const numId = Number(id);
    if (!numId) return;
    window._selectedAdminMemberId = numId;
    if (picker && Number(picker.value) !== numId) {
      picker.value = String(numId);
    }
    const y = Number(adminPeriod.year);
    const m = Number(adminPeriod.month);
    const d = await api(`/admin/members/${numId}/summary?year=${y}&month=${m}`);
    currentMemberDetailData = d;

    const dash = d.dashboard;
    const rep = d.report;
    const monthName = new Intl.DateTimeFormat("id-ID", { month: "long" }).format(new Date(2020, m - 1, 1));

    document.getElementById("admMemberSummaryBox").innerHTML = `
      <section class="summary-board" aria-label="Ringkasan anggota terpilih">
        <div class="summary-intro">
          <div>
            <span class="summary-kicker">RINGKASAN · ${esc(d.member.displayName.toUpperCase())}</span>
            <h2>${monthName} ${y}</h2>
          </div>
          <p>Usaha: <strong>${esc(d.member.displayName)}</strong>. Ringkasan ini hanya berasal dari data milik anggota terpilih.</p>
        </div>
        <div class="metric-grid">
          <div class="metric-item mint"><span class="metric-label">Jenis produk</span><strong>${dash.productCount}</strong><small>Komoditas anggota</small></div>
          <div class="metric-item peach"><span class="metric-label">Total persediaan</span><strong>${qty(dash.stock)}</strong><small>Sisa stok bulan ini</small></div>
          <div class="metric-item blue"><span class="metric-label">Total hasil panen</span><strong>${qty(dash.harvest)}</strong><small>Panen bulan ini</small></div>
          <div class="metric-item lavender"><span class="metric-label">Total terjual</span><strong>${qty(dash.sold)}</strong><small>Penjualan bulan ini</small></div>
          <div class="metric-item yellow"><span class="metric-label">Pendapatan</span><strong>${money(dash.revenue)}</strong><small>Nilai penjualan bulan ini</small></div>
          <div class="metric-item rose"><span class="metric-label">Pendapatan bersih</span><strong>${money(dash.netRevenue)}</strong><small>Pendapatan dikurangi biaya</small></div>
        </div>
      </section>
    `;

    document.getElementById("admMemberReportBox").innerHTML = `
      <section class="table-panel" aria-label="Laporan usaha anggota">
        <div class="panel-head">
          <div>
            <h3>Laporan Usaha — ${esc(d.member.displayName)}</h3>
            <p>Akumulasi seluruh data tercatat pada akun anggota ini</p>
          </div>
        </div>
        <div class="report-cards report-cards-pad">
          <div class="report-card"><span>Total pendapatan</span><strong>${money(rep.revenue)}</strong></div>
          <div class="report-card"><span>Total biaya tercatat</span><strong>${money(rep.cost)}</strong></div>
          <div class="report-card"><span>Selisih pendapatan &amp; biaya</span><strong class="${rep.profit < 0 ? "negative" : "positive"}">${money(rep.profit)}</strong></div>
        </div>
        <div class="table-wrap">
          <table>
            <thead><tr><th>Produk</th><th>Total panen</th><th>Total terjual</th><th>Sisa stok</th><th>Pendapatan</th></tr></thead>
            <tbody>${rep.products.length ? rep.products.map(r => `
              <tr>
                <td class="product-name">${esc(r.name)}</td>
                <td>${qty(r.harvest)}</td>
                <td>${qty(r.sold)}</td>
                <td><strong>${qty(r.stock)}</strong></td>
                <td>${money(r.revenue)}</td>
              </tr>
            `).join("") : `<tr><td colspan="5"><div class="empty">Belum ada data laporan produk.</div></td></tr>`}</tbody>
          </table>
        </div>
      </section>
    `;

    syncCategoryOptions(d.products || []);
    renderFilteredProductRows(d.products || []);
    renderFilteredHarvestRows(d.harvests || []);
    renderFilteredSaleRows(d.sales || []);
    renderFilteredCostRows(d.costs || []);
  }

  if (picker) {
    picker.onchange = async (e) => {
      const selectedId = Number(e.target.value);
      resetDetailFilterInputsOnly();
      await loadDetail(selectedId);
    };
  }
  if (monthEl) {
    monthEl.onchange = () => {
      adminPeriod.month = monthEl.value;
      if (picker?.value) loadDetail(picker.value);
    };
  }
  if (yearEl) {
    yearEl.onchange = () => {
      const y = Number(yearEl.value);
      if (Number.isInteger(y) && y >= 1 && y <= 9999) {
        adminPeriod.year = y;
        if (picker?.value) loadDetail(picker.value);
      } else {
        yearEl.value = adminPeriod.year;
        toast("Masukkan tahun antara 1 sampai 9999.");
      }
    };
  }

  if (picker && picker.value) await loadDetail(picker.value);
}

function renderAdminAccountsPage(members) {
  document.getElementById("pageContent").innerHTML = `
    <header class="page-heading">
      <div>
        <h1>Kelola akun anggota</h1>
        <p>Klik <strong>Edit</strong> pada baris anggota untuk mengubah email, nama usaha, status, atau password langsung ke database.</p>
      </div>
    </header>

    <section class="table-panel" aria-label="Daftar akun anggota">
      <div class="table-wrap">
        <table>
          <thead>
            <tr>
              <th>ID</th>
              <th>Email</th>
              <th>Nama usaha</th>
              <th>Status</th>
              <th>Password baru</th>
              <th>Terdaftar</th>
              <th>Aksi</th>
            </tr>
          </thead>
          <tbody>${members.length ? members.map(m => {
            const active = m.isActive !== false;
            const isEditing = Number(editingMemberId) === Number(m.userId);
            const emailVal = m.email || m.username || "";

            if (isEditing) {
              return `
                <tr>
                  <td>#${m.userId}</td>
                  <td><input id="liveEmail_${m.userId}" type="email" class="inline-edit-input" value="${esc(emailVal)}" required></td>
                  <td><input id="liveName_${m.userId}" type="text" class="inline-edit-input" value="${esc(m.displayName)}" required></td>
                  <td>
                    <select id="liveActive_${m.userId}" class="inline-edit-input">
                      <option value="true" ${active ? "selected" : ""}>Aktif</option>
                      <option value="false" ${!active ? "selected" : ""}>Nonaktif</option>
                    </select>
                  </td>
                  <td><input id="livePass_${m.userId}" type="password" class="inline-edit-input" minlength="8" placeholder="Kosongkan jika tetap"></td>
                  <td>${esc(formatDateId(m.createdAt))}</td>
                  <td>
                    <div class="actions">
                      <button type="button" class="icon-btn save" onclick="saveLiveMemberRow(${m.userId})" title="Simpan perubahan">&#10003; Simpan</button>
                      <button type="button" class="icon-btn delete" onclick="cancelLiveMemberRow()">Batal</button>
                    </div>
                  </td>
                </tr>
              `;
            }

            return `
              <tr>
                <td>#${m.userId}</td>
                <td><span class="product-name">${esc(emailVal)}</span></td>
                <td>${esc(m.displayName)}</td>
                <td>${active ? '<span class="pill">Aktif</span>' : '<span class="pill warn">Nonaktif</span>'}</td>
                <td><span class="subtext">••••••••</span></td>
                <td>${esc(formatDateId(m.createdAt))}</td>
                <td>
                  <div class="actions">
                    <button type="button" class="icon-btn" onclick="startLiveMemberRow(${m.userId})">Edit</button>
                  </div>
                </td>
              </tr>
            `;
          }).join("") : `<tr><td colspan="7"><div class="empty">Belum ada akun anggota.</div></td></tr>`}</tbody>
        </table>
      </div>
    </section>
  `;
}

window.startLiveMemberRow = function (memberId) {
  editingMemberId = Number(memberId);
  renderAdminAccountsPage(adminOverviewData?.members || []);
  document.getElementById(`liveEmail_${memberId}`)?.focus();
};

window.cancelLiveMemberRow = function () {
  editingMemberId = null;
  renderAdminAccountsPage(adminOverviewData?.members || []);
};

window.saveLiveMemberRow = async function (memberId) {
  const emailEl = document.getElementById(`liveEmail_${memberId}`);
  const nameEl = document.getElementById(`liveName_${memberId}`);
  const activeEl = document.getElementById(`liveActive_${memberId}`);
  const passEl = document.getElementById(`livePass_${memberId}`);

  const email = (emailEl?.value || "").trim();
  const displayName = (nameEl?.value || "").trim();
  const active = activeEl?.value === "true";
  const rawPass = (passEl?.value || "").trim();

  if (!displayName) {
    toast("Nama usaha wajib diisi.");
    nameEl?.focus();
    return;
  }
  if (!email || !/^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(email)) {
    toast("Format email tidak valid.");
    emailEl?.focus();
    return;
  }
  if (rawPass && rawPass.length < 8) {
    toast("Password baru minimal 8 karakter.");
    passEl?.focus();
    return;
  }

  try {
    const res = await api(`/admin/members/${memberId}`, {
      method: "PUT",
      body: JSON.stringify({
        email,
        displayName,
        active,
        newPassword: rawPass || null
      })
    });
    if (!active && Number(window._selectedAdminMemberId) === Number(memberId)) {
      window._selectedAdminMemberId = null;
    }
    editingMemberId = null;
    adminOverviewData = await api("/admin/overview");
    renderAdminAccountsPage(adminOverviewData.members || []);
    toast(res.message || "Data akun anggota berhasil diperbarui.");
  } catch (err) {
    toast(err.message);
  }
};