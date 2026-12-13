let adminOverviewData = null;
let currentAdminPage = "admin-overview";
let adminPeriod = {
  year: new Date().getFullYear(),
  month: new Date().toISOString().slice(5, 7)
};

window.initAdminUI = async function (forceReload = false) {
  if (forceReload) adminOverviewData = null;
  document.querySelectorAll("#adminNavigation .nav-item").forEach(btn => {
    btn.onclick = () => {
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
    "admin-overview": "Pantau Sawah Anggota",
    "admin-detail": "Detail Data Anggota",
    "admin-accounts": "Manajemen Akun"
  };
  document.getElementById("crumb").textContent = labels[section] || "Pantau Sawah Anggota";

  if (!adminOverviewData) {
    adminOverviewData = await api("/admin/overview");
  }

  if (section === "admin-overview") renderAdminOverview(adminOverviewData);
  else if (section === "admin-detail") await renderAdminMemberDetailPage(adminOverviewData.members || []);
  else if (section === "admin-accounts") renderAdminAccountsPage(adminOverviewData.members || []);
}

function renderAdminOverview(data) {
  document.getElementById("pageContent").innerHTML = `
    <div class="page-heading">
      <div>
        <h1>Pantau produksi sawah anggota</h1>
        <p>Rekap gabungan seluruh anggota. Klik "Ringkasan &amp; Laporan" pada anggota aktif untuk memantau satu anggota saja.</p>
      </div>
      <span class="pill">Read-Only Monitoring</span>
    </div>

    <div class="summary-board">
      <div class="summary-intro">
        <div>
          <div class="summary-kicker">REKAP GABUNGAN ANGGOTA</div>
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
    </div>

    <div class="table-panel section-gap">
      <div class="panel-head">
        <div><h3>Ringkasan per Anggota</h3><p>Anggota nonaktif harus diaktifkan terlebih dahulu di Manajemen Akun agar laporannya bisa dipilih</p></div>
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
                ? `<button class="icon-btn" onclick="jumpToMemberDetail(${m.userId})">Ringkasan &amp; Laporan</button>`
                : `<span class="subtext">Nonaktif</span>`}</td>
            </tr>
          `;
          }).join("") : `<tr><td colspan="8"><div class="empty">Belum ada akun anggota terdaftar.</div></td></tr>`}</tbody>
        </table>
      </div>
    </div>
  `;
}

window.jumpToMemberDetail = async function (memberId) {
  const activeMembers = (adminOverviewData?.members || []).filter(m => m.isActive !== false);
  const chosen = activeMembers.find(m => Number(m.userId) === Number(memberId));
  if (!chosen) {
    toast("Aktifkan akun anggota terlebih dahulu untuk melihat laporannya.");
    return;
  }
  window._selectedAdminMemberId = chosen.userId;
  document.querySelectorAll("#adminNavigation .nav-item").forEach(b => {
    b.classList.toggle("active", b.dataset.adminPage === "admin-detail");
  });
  await openAdminSection("admin-detail");
};

async function renderAdminMemberDetailPage(members) {
  const activeMembers = members.filter(m => m.isActive !== false);
  const currentSelected = activeMembers.find(m => Number(m.userId) === Number(window._selectedAdminMemberId));
  const activeId = currentSelected ? currentSelected.userId : (activeMembers[0] && activeMembers[0].userId);

  const monthOptions = Array.from({ length: 12 }, (_, i) => {
    const m = String(i + 1).padStart(2, "0");
    const label = new Intl.DateTimeFormat("id-ID", { month: "long" }).format(new Date(`2020-${m}-01T00:00:00`));
    return `<option value="${m}" ${m === adminPeriod.month ? "selected" : ""}>${label}</option>`;
  }).join("");

  document.getElementById("pageContent").innerHTML = `
    <div class="page-heading">
      <div>
        <h1>Ringkasan &amp; laporan per anggota</h1>
        <p>Hanya akun anggota berstatus aktif yang dapat dipilih dan ditampilkan laporannya.</p>
      </div>
      <div class="period-filters">
        <label>Anggota aktif
          <select id="adminMemberPicker" ${activeMembers.length ? "" : "disabled"}>
            ${activeMembers.length
              ? activeMembers.map(m => `<option value="${m.userId}" ${Number(m.userId) === Number(activeId) ? "selected" : ""}>${esc(m.displayName)}</option>`).join("")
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
    </div>

    ${activeMembers.length ? `
      <div id="admMemberSummaryBox"></div>
      <div id="admMemberReportBox" class="section-gap"></div>

      <div class="table-panel section-gap">
        <div class="panel-head"><div><h3>Produk &amp; Stok Anggota</h3></div></div>
        <div class="table-wrap">
          <table>
            <thead><tr><th>Produk</th><th>Kategori</th><th>Harga / kg</th><th>Stok</th><th>Batas min</th><th>Status</th></tr></thead>
            <tbody id="admProdRows"></tbody>
          </table>
        </div>
      </div>

      <div class="table-panel section-gap">
        <div class="panel-head"><div><h3>Riwayat Panen</h3></div></div>
        <div class="table-wrap">
          <table>
            <thead><tr><th>Tanggal</th><th>Produk</th><th>Jumlah panen</th><th>Catatan</th></tr></thead>
            <tbody id="admHarvRows"></tbody>
          </table>
        </div>
      </div>

      <div class="table-panel section-gap">
        <div class="panel-head"><div><h3>Riwayat Penjualan</h3></div></div>
        <div class="table-wrap">
          <table>
            <thead><tr><th>Tanggal</th><th>Produk</th><th>Terjual</th><th>Harga / kg</th><th>Total</th></tr></thead>
            <tbody id="admSaleRows"></tbody>
          </table>
        </div>
      </div>

      <div class="table-panel section-gap">
        <div class="panel-head"><div><h3>Biaya Usaha</h3></div></div>
        <div class="table-wrap">
          <table>
            <thead><tr><th>Tanggal</th><th>Kebutuhan</th><th>Kategori</th><th>Nominal</th><th>Catatan</th></tr></thead>
            <tbody id="admCostRows"></tbody>
          </table>
        </div>
      </div>
    ` : `
      <div class="table-panel">
        <div class="empty">Tidak ada anggota aktif saat ini. Aktifkan akun anggota terlebih dahulu pada menu <strong>Manajemen Akun</strong> untuk melihat laporannya.</div>
      </div>
    `}
  `;

  if (!activeMembers.length) return;

  const picker  = document.getElementById("adminMemberPicker");
  const monthEl = document.getElementById("adminMonthFilter");
  const yearEl  = document.getElementById("adminYearFilter");

  async function loadDetail(id) {
    if (!id) return;
    window._selectedAdminMemberId = Number(id);
    const y = Number(adminPeriod.year);
    const m = Number(adminPeriod.month);
    const d = await api(`/admin/members/${id}/summary?year=${y}&month=${m}`);
    const dash = d.dashboard;
    const rep  = d.report;
    const monthName = new Intl.DateTimeFormat("id-ID", { month: "long" }).format(new Date(2020, m - 1, 1));

    document.getElementById("admMemberSummaryBox").innerHTML = `
      <section class="summary-board">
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
      <div class="table-panel">
        <div class="panel-head">
          <div>
            <h3>Laporan Usaha — ${esc(d.member.displayName)}</h3>
            <p>Akumulasi seluruh data tercatat pada akun anggota ini</p>
          </div>
        </div>
        <div class="report-cards" style="padding:0 20px 16px;">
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
      </div>
    `;

    document.getElementById("admProdRows").innerHTML = d.products.length ? d.products.map(p => `
      <tr>
        <td><span class="product-name">${esc(p.name)}</span></td>
        <td>${esc(p.category)}</td>
        <td>${money(p.pricePerKg)}</td>
        <td><strong>${qty(p.stock)}</strong></td>
        <td>${qty(p.minStock)}</td>
        <td>${p.lowStock ? '<span class="pill warn">Stok rendah</span>' : '<span class="pill">Stok aman</span>'}</td>
      </tr>
    `).join("") : `<tr><td colspan="6"><div class="empty">Belum ada produk.</div></td></tr>`;

    document.getElementById("admHarvRows").innerHTML = d.harvests.length ? d.harvests.map(h => `
      <tr><td>${h.date}</td><td><span class="product-name">${esc(h.productName)}</span></td><td><strong>${qty(h.quantityKg)}</strong></td><td>${esc(h.note || "-")}</td></tr>
    `).join("") : `<tr><td colspan="4"><div class="empty">Belum ada data panen.</div></td></tr>`;

    document.getElementById("admSaleRows").innerHTML = d.sales.length ? d.sales.map(s => `
      <tr><td>${s.date}</td><td><span class="product-name">${esc(s.productName)}</span></td><td>${qty(s.quantityKg)}</td><td>${money(s.unitPrice)}</td><td><strong>${money(s.totalPrice)}</strong></td></tr>
    `).join("") : `<tr><td colspan="5"><div class="empty">Belum ada penjualan.</div></td></tr>`;

    document.getElementById("admCostRows").innerHTML = d.costs.length ? d.costs.map(c => `
      <tr><td>${c.date}</td><td><span class="product-name">${esc(c.need)}</span></td><td><span class="pill ${c.category === "Produksi" ? "production" : "operational"}">${esc(c.category)}</span></td><td><strong>${money(c.amount)}</strong></td><td>${esc(c.note || "-")}</td></tr>
    `).join("") : `<tr><td colspan="5"><div class="empty">Belum ada biaya usaha.</div></td></tr>`;
  }

  if (picker) {
    picker.onchange = () => loadDetail(picker.value);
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
    <div class="page-heading">
      <div>
        <h1>Manajemen akun anggota</h1>
        <p>Aktifkan atau nonaktifkan akun anggota (data tetap tersimpan) serta reset kata sandi jika diperlukan.</p>
      </div>
    </div>

    <div class="table-panel">
      <div class="table-wrap">
        <table>
          <thead><tr><th>ID</th><th>Email</th><th>Nama usaha</th><th>Status</th><th>Terdaftar</th><th>Aksi</th></tr></thead>
          <tbody>${members.length ? members.map(m => {
            const active = m.isActive !== false;
            return `
            <tr>
              <td>#${m.userId}</td>
              <td><span class="product-name">${esc(m.email || m.username || "")}</span></td>
              <td>${esc(m.displayName)}</td>
              <td>${active ? '<span class="pill">Aktif</span>' : '<span class="pill warn">Nonaktif</span>'}</td>
              <td>${m.createdAt}</td>
              <td>
                <div class="actions">
                  <button class="icon-btn ${active ? "delete" : ""}" onclick="toggleMemberStatus(${m.userId}, ${!active}, '${esc(m.displayName)}')">
                    ${active ? "Nonaktifkan" : "Aktifkan"}
                  </button>
                  <button class="icon-btn" onclick="openAdminResetPassword(${m.userId}, '${esc(m.email || m.username || "")}')">Reset sandi</button>
                </div>
              </td>
            </tr>
          `;
          }).join("") : `<tr><td colspan="6"><div class="empty">Belum ada akun anggota.</div></td></tr>`}</tbody>
        </table>
      </div>
    </div>
  `;
}

window.toggleMemberStatus = async function (memberId, nextActive, labelName) {
  const actionText = nextActive ? "mengaktifkan" : "menonaktifkan";
  if (!confirm(`Yakin ingin ${actionText} akun "${labelName}"?`)) return;
  try {
    const res = await api(`/admin/members/${memberId}/status`, {
      method: "PUT",
      body: JSON.stringify({ active: nextActive })
    });
    if (!nextActive && Number(window._selectedAdminMemberId) === Number(memberId)) {
      window._selectedAdminMemberId = null;
    }
    adminOverviewData = await api("/admin/overview");
    renderAdminAccountsPage(adminOverviewData.members || []);
    toast(res.message || (nextActive ? "Akun anggota berhasil diaktifkan." : "Akun anggota berhasil dinonaktifkan."));
  } catch (err) {
    toast(err.message);
  }
};

window.openAdminResetPassword = function (memberId, labelAccount) {
  document.getElementById("modalRoot").innerHTML = `
    <div class="modal-backdrop" id="resetPassBackdrop">
      <div class="modal">
        <div class="modal-head">
          <h2>Reset Sandi (${esc(labelAccount)})</h2>
          <button type="button" class="close-modal" id="closeResetModal">&times;</button>
        </div>
        <form id="resetPassForm">
          <div class="form-grid">
            <label class="field full-row">Password baru (minimal 8 karakter)
              <input type="password" name="newPassword" minlength="8" placeholder="Minimal 8 karakter" required>
            </label>
          </div>
          <div class="modal-actions">
            <button type="button" class="btn secondary" id="cancelResetModal">Batal</button>
            <button type="submit" class="btn primary">Simpan sandi baru</button>
          </div>
        </form>
      </div>
    </div>
  `;
  const close = () => { document.getElementById("modalRoot").innerHTML = ""; };
  document.getElementById("closeResetModal").onclick = close;
  document.getElementById("cancelResetModal").onclick = close;
  document.getElementById("resetPassBackdrop").addEventListener("click", e => {
    if (e.target.id === "resetPassBackdrop") close();
  });
  document.getElementById("resetPassForm").onsubmit = async e => {
    e.preventDefault();
    const pwd = e.target.newPassword.value;
    if (pwd.length < 8) {
      toast("Password minimal 8 karakter.");
      return;
    }
    try {
      const res = await api(`/admin/members/${memberId}/password`, {
        method: "PUT",
        body: JSON.stringify({ newPassword: pwd })
      });
      close();
      toast(res.message || "Kata sandi berhasil direset.");
    } catch (err) {
      toast(err.message);
    }
  };
};