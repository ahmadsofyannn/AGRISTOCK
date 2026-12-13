const $ = s => document.querySelector(s);
const state = {
  page: 'dashboard',
  data: {},
  products: [],
  search: '',
  filter: 'all',
  edit: null,
  month: new Date().toISOString().slice(5, 7),
  year: new Date().getFullYear(),
  user: null,
  authMode: 'login'
};

const money = n => new Intl.NumberFormat('id-ID', { style: 'currency', currency: 'IDR', maximumFractionDigits: 0 }).format(Number(n || 0));
const qty = n => `${Number(n || 0).toLocaleString('id-ID', { maximumFractionDigits: 2 })} kg`;
const today = new Date().toISOString().slice(0, 10);
const esc = s => String(s ?? '').replace(/[&<>"']/g, c => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c]));

async function api(url, options = {}) {
  const r = await fetch('/api' + url, {
    ...options,
    headers: { 'Content-Type': 'application/json', ...(options.headers || {}) }
  });
  let d = {};
  try { d = await r.json(); } catch {}
  if (!r.ok) throw new Error(d.error || d.message || 'Terjadi kesalahan.');
  return d;
}

function toast(t) {
  const el = $('#toast');
  el.textContent = t;
  el.classList.add('show');
  setTimeout(() => el.classList.remove('show'), 2600);
}

function initials(name) {
  const parts = String(name || 'US').trim().split(/\s+/);
  return (parts[0]?.[0] || '') + (parts[1]?.[0] || parts[0]?.[1] || '') || 'US';
}

function showLogin() {
  state.user = null;
  $('#loginScreen').classList.remove('hidden');
  $('#app').classList.add('hidden');
}

function showApp(user) {
  if (user) state.user = user;
  const display = state.user?.displayName || 'Pengguna';
  const handle = state.user?.email || state.user?.username || 'Akun aktif';
  const ini = initials(display).toUpperCase();

  $('#userDisplayName').textContent = display;
  $('#userHandle').textContent = handle;
  $('#userAvatar').textContent = ini;
  $('#topUserAvatar').textContent = ini;
  $('#loginScreen').classList.add('hidden');
  $('#app').classList.remove('hidden');
  $('#today').textContent = new Intl.DateTimeFormat('id-ID', {
    weekday: 'long',
    day: 'numeric',
    month: 'long',
    year: 'numeric'
  }).format(new Date());

  const isAdmin = state.user?.role === 'admin';
  $('#navigation').classList.toggle('hidden', isAdmin);
  $('#adminNavigation').classList.toggle('hidden', !isAdmin);
  $('#statusPill').innerHTML = isAdmin ? '<i aria-hidden="true"></i> Mode Admin' : '<i aria-hidden="true"></i> Sistem aktif';

  if (isAdmin && typeof window.initAdminUI === 'function') {
    window.initAdminUI();
  }
}

function clearAuthInputs() {
  $('#loginForm')?.reset?.();
  $('#registerForm')?.reset?.();
  if ($('#loginEmailInput')) $('#loginEmailInput').value = '';
  if ($('#loginPassword')) {
    $('#loginPassword').value = '';
    $('#loginPassword').type = 'password';
    if ($('#togglePassword')) $('#togglePassword').textContent = 'Lihat';
  }
  if ($('#registerPassword')) {
    $('#registerPassword').value = '';
    $('#registerPassword').type = 'password';
    if ($('#toggleRegisterPassword')) $('#toggleRegisterPassword').textContent = 'Lihat';
  }
}

function setAuthTab(mode) {
  state.authMode = mode;
  const isRegister = mode === 'register';
  const tabs = [
    ['#tabLogin', mode === 'login'],
    ['#tabRegister', mode === 'register'],
    ['#tabAdmin', mode === 'admin']
  ];
  for (const [sel, active] of tabs) {
    const el = $(sel);
    el.classList.toggle('primary', active);
    el.classList.toggle('secondary', !active);
    el.setAttribute('aria-selected', String(active));
  }

  $('#loginForm').classList.toggle('hidden', isRegister);
  $('#registerForm').classList.toggle('hidden', !isRegister);
  $('#loginEmailInput').placeholder = mode === 'admin' ? 'Masukkan email admin' : 'Masukkan email';
  $('#authSubmitBtn').textContent = mode === 'admin' ? 'Masuk sebagai Admin' : 'Masuk ke dashboard';
  $('#loginError').textContent = '';
  $('#registerError').textContent = '';
  clearAuthInputs();
}

function bindPasswordToggle(btnSel, inputSel) {
  $(btnSel).addEventListener('click', () => {
    const input = $(inputSel);
    const visible = input.type === 'password';
    input.type = visible ? 'text' : 'password';
    $(btnSel).textContent = visible ? 'Sembunyikan' : 'Lihat';
    $(btnSel).setAttribute('aria-label', visible ? 'Sembunyikan password' : 'Tampilkan password');
  });
}

$('#tabLogin').addEventListener('click', () => setAuthTab('login'));
$('#tabRegister').addEventListener('click', () => setAuthTab('register'));
$('#tabAdmin').addEventListener('click', () => setAuthTab('admin'));

$('#loginForm').addEventListener('submit', async e => {
  e.preventDefault();
  const payload = Object.fromEntries(new FormData(e.currentTarget || $('#loginForm')));
  if ((payload.password || '').length < 8) {
    $('#loginError').textContent = 'Password minimal 8 karakter.';
    return;
  }
  payload.loginAsAdmin = state.authMode === 'admin';
  try {
    const res = await api('/login', { method: 'POST', body: JSON.stringify(payload) });
    const userObj = res.user || res;
    if (state.authMode === 'admin' && userObj.role !== 'admin') {
      $('#loginError').textContent = 'Akun ini bukan akun admin.';
      return;
    }
    $('#loginError').textContent = '';
    showApp(userObj);
    if (userObj.role !== 'admin') await navigate('dashboard');
  } catch (err) {
    $('#loginError').textContent = err.message;
  }
});

$('#registerForm').addEventListener('submit', async e => {
  e.preventDefault();
  const payload = Object.fromEntries(new FormData(e.currentTarget || $('#registerForm')));
  const businessName = String(payload.displayName || '').trim();
  const emailVal = String(payload.email || '').trim();
  const passVal = String(payload.password || '');

  if (!businessName) {
    $('#registerError').textContent = 'Nama usaha wajib diisi.';
    return;
  }
  if (!emailVal || !/^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(emailVal)) {
    $('#registerError').textContent = 'Format email belum sesuai ketentuan.';
    return;
  }
  if (passVal.length < 8) {
    $('#registerError').textContent = 'Password minimal 8 karakter.';
    return;
  }

  payload.displayName = businessName;
  payload.email = emailVal;

  try {
    await api('/register', { method: 'POST', body: JSON.stringify(payload) });
    $('#registerError').textContent = '';
    setAuthTab('login');
    toast('daftar akun berhasil');
  } catch (err) {
    $('#registerError').textContent = err.message || 'Pendaftaran tidak sesuai ketentuan.';
  }
});

bindPasswordToggle('#togglePassword', '#loginPassword');
bindPasswordToggle('#toggleRegisterPassword', '#registerPassword');

$('#logoutBtn').addEventListener('click', async () => {
  await api('/logout', { method: 'POST' });
  showLogin();
});

$('#navigation').addEventListener('click', e => {
  const b = e.target.closest('[data-page]');
  if (b) navigate(b.dataset.page);
});

async function navigate(page) {
  state.page = page;
  state.search = '';
  state.filter = 'all';
  document.querySelectorAll('#navigation .nav-item').forEach(x => x.classList.toggle('active', x.dataset.page === page));
  const names = {
    dashboard: 'Ringkasan',
    products: 'Data Produk',
    harvests: 'Data Panen',
    sales: 'Penjualan',
    costs: 'Biaya Usaha',
    movements: 'Pergerakan Stok',
    reports: 'Laporan'
  };
  $('#crumb').textContent = names[page];
  await loadPage();
}

async function loadPage() {
  try {
    if (state.page === 'dashboard') state.data = await api(`/dashboard/${state.year}/${state.month}`);
    else if (state.page === 'products') {
      state.data = await api('/products');
      state.products = state.data;
    } else if (state.page === 'harvests') state.data = await api('/harvests');
    else if (state.page === 'sales') state.data = await api('/sales');
    else if (state.page === 'costs') state.data = await api('/costs');
    else if (state.page === 'movements') {
      const [mv, prods] = await Promise.all([api('/movements'), api('/products')]);
      state.data = mv;
      state.products = prods;
    } else state.data = await api('/reports');
    render();
  } catch (e) {
    toast(e.message);
    if (e.message.includes('Sesi')) showLogin();
  }
}

function heading(title, desc, button = '') {
  return `<header class="page-heading"><div><h1>${title}</h1><p>${desc}</p></div>${button}</header>`;
}

function metric(label, value, detail, tone) {
  return `<div class="metric-item ${tone}"><span class="metric-label">${label}</span><strong>${value}</strong><small>${detail}</small></div>`;
}

function dashboard() {
  const d = state.data;
  const monthName = new Intl.DateTimeFormat('id-ID', { month: 'long' }).format(new Date(2020, Number(state.month) - 1, 1));
  const monthOptions = Array.from({ length: 12 }, (_, i) => {
    const m = String(i + 1).padStart(2, '0');
    const label = new Intl.DateTimeFormat('id-ID', { month: 'long' }).format(new Date(`2020-${m}-01T00:00:00`));
    return `<option value="${m}" ${m === state.month ? 'selected' : ''}>${label}</option>`;
  }).join('');
  const values = (d.annualRevenue || []).map(x => Number(x.revenue || 0));
  const max = Math.max(1, ...values);
  const chart = (d.annualRevenue || []).map(x => {
    const h = Math.max(3, Number(x.revenue || 0) / max * 100);
    const label = new Intl.DateTimeFormat('id-ID', { month: 'short' }).format(new Date(2020, Number(x.month) - 1, 1));
    return `<div class="annual-bar-col" title="${label}: ${money(x.revenue)}"><div class="annual-value">${Number(x.revenue) > 0 ? money(x.revenue) : ''}</div><div class="annual-bar ${Number(x.month) === Number(state.month) ? 'selected' : ''}" style="height:${h}%"></div><span>${label}</span></div>`;
  }).join('');

  return `${heading('Ringkasan usaha', 'Pantau kondisi usaha tani berdasarkan bulan dan tahun yang dipilih.', `<div class="period-filters"><label>Bulannya<select id="monthFilter">${monthOptions}</select></label><label>Tahun<input id="yearFilter" type="number" min="1" max="9999" step="1" value="${state.year}" aria-label="Pilih tahun"></label></div>`)}<section class="summary-board" aria-label="Ringkasan bulanan"><div class="summary-intro"><div><span class="summary-kicker">RINGKASAN USAHA</span><h2>${monthName} ${state.year}</h2></div><p>Ringkasan aktivitas pada periode terpilih. Total persediaan menunjukkan sisa stok hingga akhir bulan.</p></div><div class="metric-grid">${metric('Jenis produk', d.productCount, 'Jumlah seluruh produk', 'mint')}${metric('Total persediaan', qty(d.stock), 'Sisa stok bulan ini', 'peach')}${metric('Total hasil panen', qty(d.harvest), 'Hasil panen bulan ini', 'blue')}${metric('Total terjual', qty(d.sold), 'Penjualan bulan ini', 'lavender')}${metric('Pendapatan', money(d.revenue), 'Nilai penjualan bulan ini', 'yellow')}${metric('Pendapatan bersih', money(d.netRevenue), 'Pendapatan dikurangi biaya bulan ini', 'rose')}</div></section><section class="annual-panel" aria-label="Tren pendapatan tahunan"><div class="annual-head"><div><span class="summary-kicker">TREN PENDAPATAN</span><h3>Pendapatan per bulan · ${state.year}</h3><p>Perbandingan nilai penjualan selama satu tahun.</p></div><div class="annual-total"><small>Total pendapatan tahun ini</small><strong>${money(values.reduce((a, b) => a + b, 0))}</strong></div></div><div class="annual-chart">${chart}</div><div class="annual-foot"><span>Januari</span><span>Desember</span></div></section>`;
}

function toolbar(placeholder, button, filter = '') {
  return `<div class="table-toolbar"><input class="search-box" id="searchInput" placeholder="${placeholder}" value="${esc(state.search)}">${filter}<span class="toolbar-spacer"></span>${button}</div>`;
}

function table(headers, rows, empty = 'Belum ada data untuk ditampilkan.') {
  return `<section class="table-panel"><div class="table-wrap"><table><thead><tr>${headers.map(h => `<th>${h}</th>`).join('')}</tr></thead><tbody>${rows || `<tr><td colspan="${headers.length}"><div class="empty">${empty}</div></td></tr>`}</tbody></table></div><p class="table-info">Data tersimpan di database dan diperbarui berdasarkan akun yang sedang login.</p></section>`;
}

function actionButtons(type, id) {
  return `<div class="actions"><button type="button" class="icon-btn" data-edit="${type}" data-id="${id}">Ubah</button><button type="button" class="icon-btn delete" data-delete="${type}" data-id="${id}">Hapus</button></div>`;
}

function products() {
  const rows = state.data.filter(x => (x.name + ' ' + x.category + ' ' + (x.date || '')).toLowerCase().includes(state.search.toLowerCase()));
  return `${heading('Data produk', 'Kelola jenis komoditas, harga jual, dan batas minimum persediaan.', `<button type="button" class="btn primary" data-add="product">Tambah produk</button>`)}${toolbar('Cari nama, kategori, atau tanggal...', '', `<select id="categoryFilter" class="filter-select"><option value="all" ${state.filter === 'all' ? 'selected' : ''}>Semua kategori</option>${['Sayuran', 'Buah', 'Umbi-umbian', 'Biji-bijian', 'Lainnya'].map(x => `<option value="${x}" ${state.filter === x ? 'selected' : ''}>${x}</option>`).join('')}</select>`)}${table(['TANGGAL', 'PRODUK', 'KATEGORI', 'HARGA / KG', 'STOK TERSEDIA', 'BATAS MINIMUM', 'STATUS', 'AKSI'], rows.filter(x => state.filter === 'all' || x.category === state.filter).map(x => `<tr><td>${esc(x.date || today)}</td><td><span class="product-name">${esc(x.name)}</span><span class="subtext">Kode produk #${x.id}</span></td><td>${esc(x.category)}</td><td>${money(x.pricePerKg)}</td><td><b>${qty(x.stock)}</b></td><td>${qty(x.minStock)}</td><td><span class="pill ${x.lowStock ? 'warn' : ''}">${x.lowStock ? 'Stok rendah' : 'Stok aman'}</span></td><td>${actionButtons('product', x.id)}</td></tr>`).join(''))}`;
}

function harvests() {
  const rows = state.data.filter(x => (x.productName + ' ' + x.date).toLowerCase().includes(state.search.toLowerCase()));
  return `${heading('Data panen', 'Catat hasil panen. Setiap pencatatan akan menambah stok secara otomatis.', `<button type="button" class="btn primary" data-add="harvest">Catat panen</button>`)}${toolbar('Cari berdasarkan tanggal atau produk...', '')}${table(['TANGGAL', 'PRODUK', 'JUMLAH PANEN', 'CATATAN', 'AKSI'], rows.map(x => `<tr><td>${x.date}</td><td class="product-name">${esc(x.productName)}</td><td><b>${qty(x.quantityKg)}</b></td><td>${esc(x.note || '—')}</td><td>${actionButtons('harvest', x.id)}</td></tr>`).join(''))}`;
}

function sales() {
  const rows = state.data.filter(x => (x.productName + ' ' + x.date).toLowerCase().includes(state.search.toLowerCase()));
  return `${heading('Penjualan', 'Catat transaksi penjualan dan pantau nilai pendapatan.', `<button type="button" class="btn primary" data-add="sale">Transaksi baru</button>`)}${toolbar('Cari nama produk atau tanggal...', '')}${table(['TANGGAL', 'PRODUK', 'JUMLAH TERJUAL', 'HARGA / KG', 'TOTAL', 'AKSI'], rows.map(x => `<tr><td>${x.date}</td><td class="product-name">${esc(x.productName)}</td><td>${qty(x.quantityKg)}</td><td>${money(x.unitPrice)}</td><td><b>${money(x.totalPrice)}</b></td><td>${actionButtons('sale', x.id)}</td></tr>`).join(''))}`;
}

function costs() {
  const rows = state.data.filter(x => (x.need + ' ' + x.category + ' ' + x.date).toLowerCase().includes(state.search.toLowerCase()));
  return `${heading('Biaya usaha', 'Catat kebutuhan biaya dan kelompokkan sebagai produksi atau operasional.', `<button type="button" class="btn primary" data-add="cost">Tambah biaya</button>`)}${toolbar('Cari kebutuhan, kategori, atau tanggal...', '')}${table(['TANGGAL', 'KEBUTUHAN', 'KATEGORI', 'KETERANGAN', 'NOMINAL', 'AKSI'], rows.map(x => `<tr><td>${x.date}</td><td class="product-name">${esc(x.need)}</td><td><span class="pill ${x.category === 'Produksi' ? 'production' : 'operational'}">${esc(x.category)}</span></td><td>${esc(x.note || '—')}</td><td><b>${money(x.amount)}</b></td><td>${actionButtons('cost', x.id)}</td></tr>`).join(''))}`;
}

function getProductCategory(item) {
  const prods = state.products || [];
  const matched = item.productId
    ? prods.find(p => Number(p.id) === Number(item.productId))
    : prods.find(p => String(p.name || '').toLowerCase() === String(item.product || '').toLowerCase());
  return item.category || matched?.category || '-';
}

function movements() {
  const rows = state.data.filter(x => {
    const cat = String(getProductCategory(x));
    return (x.product + ' ' + cat + ' ' + x.date).toLowerCase().includes(state.search.toLowerCase());
  });
  return `${heading('Pergerakan stok', 'Telusuri perubahan persediaan dari aktivitas panen dan penjualan.')}${toolbar('Cari produk, kategori, atau tanggal...', '')}${table(['TANGGAL', 'KATEGORI', 'PRODUK', 'ARAH', 'PERUBAHAN'], rows.map(x => {
    const cat = getProductCategory(x);
    const isOut = x.flow === 'Keluar';
    const signedQty = isOut ? -Math.abs(Number(x.quantity || 0)) : Math.abs(Number(x.quantity || 0));
    return `<tr><td>${x.date}</td><td>${esc(cat)}</td><td class="product-name">${esc(x.product)}</td><td><span class="pill ${isOut ? 'warn' : ''}">${esc(x.flow)}</span></td><td><b class="${signedQty < 0 ? 'negative' : 'positive'}">${signedQty >= 0 ? '+' : ''}${qty(signedQty)}</b></td></tr>`;
  }).join(''))}`;
}

function reports() {
  const d = state.data;
  return `${heading('Laporan usaha', 'Ringkasan kinerja berdasarkan seluruh data yang tercatat pada akun Anda.')}<section class="report-cards" aria-label="Ringkasan laporan"><div class="report-card"><span>Total pendapatan</span><strong>${money(d.revenue)}</strong></div><div class="report-card"><span>Total biaya tercatat</span><strong>${money(d.cost)}</strong></div><div class="report-card"><span>Selisih pendapatan dan biaya</span><strong class="${d.profit < 0 ? 'negative' : 'positive'}">${money(d.profit)}</strong></div></section>${table(['PRODUK', 'TOTAL PANEN', 'TOTAL TERJUAL', 'SISA STOK', 'PENDAPATAN'], d.products.map(x => `<tr><td class="product-name">${esc(x.name)}</td><td>${qty(x.harvest)}</td><td>${qty(x.sold)}</td><td><b>${qty(x.stock)}</b></td><td>${money(x.revenue)}</td></tr>`).join(''))}<p class="table-info">Catatan: selisih pendapatan dan biaya merupakan estimasi sederhana (pendapatan penjualan dikurangi seluruh biaya tercatat), bukan laporan akuntansi persediaan.</p>`;
}

function render() {
  const views = { dashboard, products, harvests, sales, costs, movements, reports };
  $('#pageContent').innerHTML = views[state.page]();
}

function openModal(type, item = null) {
  state.edit = item;
  const isEdit = !!item;
  const productOptions = (state.products || []).map(p => `<option value="${p.id}" ${item?.productId === p.id ? 'selected' : ''}>${esc(p.name)}</option>`).join('');
  let title = '', fields = '', endpoint = '';

  if (type === 'product') {
    title = isEdit ? 'Ubah produk' : 'Tambah produk';
    endpoint = 'products';
    fields = `<label class="field full-row">Nama produk<input name="name" required value="${esc(item?.name || '')}"></label><label class="field">Kategori<select name="category">${['Sayuran', 'Buah', 'Umbi-umbian', 'Biji-bijian', 'Lainnya'].map(x => `<option value="${x}" ${item?.category === x ? 'selected' : ''}>${x}</option>`).join('')}</select></label><label class="field">Tanggal input<input name="date" type="date" max="${today}" value="${item?.date || today}" required></label><label class="field">Harga jual per kg<input name="pricePerKg" type="number" min="1" step="1" required value="${item?.pricePerKg ?? ''}"></label><label class="field">Batas minimum stok (kg)<input name="minStock" type="number" min="0" step="0.1" value="${item?.minStock ?? 5}" required></label>`;
  } else if (type === 'harvest') {
    title = isEdit ? 'Ubah data panen' : 'Catat hasil panen';
    endpoint = 'harvests';
    fields = `<label class="field full-row">Produk<select name="productId" required>${productOptions}</select></label><label class="field">Tanggal panen<input name="date" type="date" max="${today}" value="${item?.date || today}" required></label><label class="field">Jumlah (kg)<input name="quantityKg" type="number" min="0.01" step="0.01" value="${item?.quantityKg ?? ''}" required></label><label class="field full-row">Catatan (opsional)<textarea name="note">${esc(item?.note || '')}</textarea></label>`;
  } else if (type === 'sale') {
    title = isEdit ? 'Ubah transaksi' : 'Transaksi penjualan';
    endpoint = 'sales';
    fields = `<label class="field full-row">Produk<select name="productId" required>${productOptions}</select></label><label class="field">Tanggal transaksi<input name="date" type="date" max="${today}" value="${item?.date || today}" required></label><label class="field">Jumlah terjual (kg)<input name="quantityKg" type="number" min="0.01" step="0.01" value="${item?.quantityKg ?? ''}" required></label><p class="subtext full-row">Untuk transaksi baru atau ganti produk, harga memakai harga jual produk saat ini; jika mengubah transaksi pada produk yang sama, harga historis transaksi tetap dipertahankan.</p>`;
  } else if (type === 'cost') {
    title = isEdit ? 'Ubah biaya' : 'Tambah biaya usaha';
    endpoint = 'costs';
    fields = `<label class="field">Tanggal<input name="date" type="date" max="${today}" value="${item?.date || today}" required></label><label class="field">Kategori<select name="category" required>${['Produksi', 'Operasional'].map(x => `<option value="${x}" ${item?.category === x ? 'selected' : ''}>${x}</option>`).join('')}</select></label><label class="field full-row">Kebutuhan<input name="need" placeholder="Contoh: Pupuk kompos, bibit cabai, upah panen" value="${esc(item?.need || '')}" required></label><label class="field full-row">Nominal (Rp)<input name="amount" type="number" min="1" step="1" value="${item?.amount ?? ''}" required></label><label class="field full-row">Keterangan (opsional)<textarea name="note">${esc(item?.note || '')}</textarea></label>`;
  }

  $('#modalRoot').innerHTML = `<div class="modal-backdrop"><div class="modal" role="dialog" aria-modal="true" aria-label="${esc(title)}"><header class="modal-head"><h2>${title}</h2><button class="close-modal" type="button" aria-label="Tutup modal">×</button></header><form id="dataForm"><div class="form-grid">${fields}</div><div class="modal-actions"><button type="button" class="btn secondary close-action">Batal</button><button type="submit" class="btn primary">${isEdit ? 'Simpan perubahan' : 'Simpan data'}</button></div></form></div></div>`;

  const close = () => { $('#modalRoot').innerHTML = ''; };
  $('.close-modal').onclick = close;
  $('.close-action').onclick = close;
  $('.modal-backdrop').addEventListener('click', e => { if (e.target.classList.contains('modal-backdrop')) close(); });

  $('#dataForm').onsubmit = async e => {
    e.preventDefault();
    const data = Object.fromEntries(new FormData(e.currentTarget));
    for (const k of ['productId', 'quantityKg', 'pricePerKg', 'minStock', 'amount']) {
      if (data[k] !== undefined) data[k] = Number(data[k]);
    }
    try {
      await api(`/${endpoint}${isEdit ? '/' + item.id : ''}`, { method: isEdit ? 'PUT' : 'POST', body: JSON.stringify(data) });
      close();
      toast(isEdit ? 'Perubahan berhasil disimpan.' : 'Data berhasil ditambahkan.');
      await loadPage();
    } catch (err) {
      toast(err.message);
    }
  };
}

const endpointMap = { product: 'products', harvest: 'harvests', sale: 'sales', cost: 'costs' };

async function remove(type, id) {
  if (!confirm('Yakin ingin menghapus data ini?')) return;
  try {
    await api(`/${endpointMap[type]}/${id}`, { method: 'DELETE' });
    toast('Data berhasil dihapus.');
    await loadPage();
  } catch (e) {
    toast(e.message);
  }
}

document.addEventListener('click', async e => {
  const add = e.target.closest('[data-add]');
  if (add) {
    if (add.dataset.add !== 'product') {
      try {
        state.products = await api('/products');
      } catch (err) {
        toast(err.message);
        return;
      }
      if (!state.products.length) {
        toast('Tambahkan produk terlebih dahulu.');
        return;
      }
    }
    openModal(add.dataset.add);
    return;
  }

  const edit = e.target.closest('[data-edit]');
  if (edit) {
    const type = edit.dataset.edit;
    const url = endpointMap[type];
    try {
      const list = await api('/' + url);
      const item = list.find(x => Number(x.id) === Number(edit.dataset.id));
      if (type !== 'product') state.products = await api('/products');
      openModal(type, item);
    } catch (err) {
      toast(err.message);
    }
    return;
  }

  const del = e.target.closest('[data-delete]');
  if (del) remove(del.dataset.delete, Number(del.dataset.id));
});

document.addEventListener('input', e => {
  if (e.target.id === 'searchInput') {
    state.search = e.target.value;
    render();
    const input = $('#searchInput');
    input.focus();
    input.setSelectionRange(input.value.length, input.value.length);
  }
});

document.addEventListener('change', e => {
  if (e.target.id === 'categoryFilter') {
    state.filter = e.target.value;
    render();
  }
  if (e.target.id === 'monthFilter' && e.target.value) {
    state.month = e.target.value;
    loadPage();
  }
  if (e.target.id === 'yearFilter' && e.target.value) {
    const year = Number(e.target.value);
    if (Number.isInteger(year) && year >= 1 && year <= 9999) {
      state.year = year;
      loadPage();
    } else {
      e.target.value = state.year;
      toast('Masukkan tahun antara 1 sampai 9999.');
    }
  }
});

(async () => {
  try {
    const u = await api('/session');
    const userObj = u.user || u;
    showApp(userObj);
    if (userObj.role !== 'admin') await navigate('dashboard');
  } catch {
    showLogin();
  }
})();