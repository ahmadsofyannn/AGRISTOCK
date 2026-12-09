# AgriStock — Scala 3

Aplikasi web manajemen usaha tani untuk satu role, yaitu **Owner**. Dibangun menggunakan Scala 3, Cask, uPickle, HTML, CSS, dan JavaScript.

## Menjalankan aplikasi
1. Ekstrak ZIP.
2. Buka folder hasil ekstraksi di VS Code.
3. Pastikan Java (JDK 17 atau lebih baru) dan sbt sudah terpasang.
4. Buka terminal pada folder yang berisi `build.sbt`.
5. Jalankan `sbt run`.
6. Buka `http://localhost:8080`.

## Akun Owner demo
- Username: `owner`
- Password: `agristock123`

## Modul dan fitur
- **Ringkasan usaha:** enam metrik (jumlah jenis produk, total persediaan, hasil panen, total terjual, pendapatan, dan pendapatan bersih) dengan filter bulan dan tahun. Tersedia grafik pendapatan bulanan sepanjang tahun terpilih. Persediaan dihitung sebagai sisa stok hingga akhir bulan; metrik aktivitas dihitung dari bulan terpilih.
- **Produk:** CRUD produk, kategori, harga jual, batas minimum stok, dan status stok otomatis.
- **Panen:** CRUD pencatatan panen, validasi jumlah dan tanggal, stok bertambah otomatis, serta pencarian berdasarkan tanggal atau produk.
- **Penjualan:** CRUD transaksi tanpa data pelanggan maupun metode pembayaran. Harga mengikuti harga jual produk dan stok divalidasi sebelum transaksi disimpan.
- **Biaya usaha:** CRUD biaya. Kolom kebutuhan diisi bebas oleh Owner, kategori hanya `Produksi` atau `Operasional`, dan pencarian dapat menggunakan kebutuhan, kategori, atau tanggal.
- **Pergerakan stok:** riwayat stok masuk dari panen dan stok keluar dari penjualan, dengan pencarian berdasarkan produk, aktivitas, atau tanggal.
- **Laporan:** ringkasan panen, penjualan, stok, pendapatan, biaya, dan selisih. Tidak menyediakan unduhan CSV.

## Penerapan Pemrograman Fungsional Scala 3
- **Pure Function:** validasi produk, validasi jumlah, perhitungan stok, perhitungan pendapatan, dan perhitungan biaya berada pada service dan menghasilkan keluaran berdasarkan input.
- **Immutability:** model `Product`, `Harvest`, `Sale`, dan `Cost` menggunakan `case class` dengan field immutable (`val` secara default).
- **First-Class Function dan Higher-Order Function:** `ReportService.selectProducts` menerima fungsi `predicate: Product => Boolean` sebagai parameter. Fungsi ini benar-benar dipakai pada endpoint `/api/products` dengan lambda untuk memilih produk yang stoknya berada pada atau di bawah batas minimum. Hasil seleksi menentukan properti `lowStock` yang dikirim ke frontend dan digunakan untuk menampilkan status “Stok rendah” atau “Stok aman”.
- **Lambda Expression dan operasi koleksi:** digunakan pada operasi `map`, `filter`, `flatMap`, dan pengolahan koleksi lainnya.
- **Function Chaining:** rangkaian operasi koleksi seperti `filter(...).map(...).sum` digunakan untuk mengolah stok dan laporan.
- **Function Composition:** `ReportService.revenueForPeriod` menggabungkan fungsi pemilihan transaksi berdasarkan periode dan fungsi perhitungan pendapatan menggunakan `andThen`. Fungsi ini dipakai pada ringkasan bulanan dan grafik tahunan.
- **Rekursi:** `ReportService.revenue` menggunakan rekursi tail-recursive untuk menjumlahkan `totalPrice` seluruh transaksi. Fungsi ini dipakai oleh laporan pendapatan, sehingga perhitungan tetap berdasarkan harga historis yang tersimpan pada setiap transaksi.

## Penyimpanan data
Semua data disimpan pada object `Store` menggunakan koleksi List/Set di memori aplikasi. Tidak ada koneksi database dan tidak ada penyimpanan file permanen. Ketika proses `sbt run` dihentikan lalu dijalankan kembali, data transaksi dan sesi akan kosong kembali.

## Aturan perhitungan
- Stok tersedia = total panen - total penjualan.
- Status stok rendah jika stok tersedia kurang dari atau sama dengan batas minimum produk (default 5 kg).
- Total transaksi penjualan = jumlah terjual × harga jual produk saat transaksi dibuat.
- Pendapatan bersih ringkasan bulanan = pendapatan penjualan bulan terpilih - seluruh biaya yang dicatat pada bulan terpilih.
- Angka pendapatan bersih merupakan ringkasan sederhana, bukan perhitungan akuntansi persediaan.

## Struktur proyek
```
AgriStock/
├── build.sbt
├── project/build.properties
└── src/main/
    ├── resources/
    │   ├── index.html
    │   ├── app.css
    │   └── app.js
    └── scala/
        ├── Main.scala
        ├── Models.scala
        └── Services.scala
```

Catatan: Google Fonts digunakan untuk tipografi jika perangkat terhubung ke internet. Aplikasi dan seluruh fitur tetap berjalan tanpa database.


### Revisi tampilan dan filter tahun
- Filter tahun pada Ringkasan Usaha menggunakan input angka, sehingga dapat memilih tahun apa pun dari 1 sampai 9999, bukan daftar tahun tetap.
- Tampilan diperbarui dengan gradasi hijau, teal, biru, dan aksen hangat yang konsisten pada ringkasan, kartu metrik, grafik, tabel, tombol, dan halaman login.
