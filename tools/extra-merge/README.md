# Extra Merge Toolkit

Audit tiga commit Git sebelum mempertimbangkan sinkronisasi. Gunakan base resmi untuk menjaga Original-first, prioritaskan risiko kontrak bersama dan Android, lalu review tiap perubahan Extra berdasarkan fitur dan titik integrasi.

## Jalankan lokal

Butuh Python 3.10+ dan Git 2.38+ dengan `merge-tree --write-tree`. Gunakan checkout lokal atau repositori bare dengan riwayat dan objek lengkap. Ambil commit yang dibutuhkan terlebih dahulu melalui Git. Toolkit menerima ID lengkap dari commit langsung, termasuk ID hasil peel sebuah tag annotated. Base harus merupakan *merge base* aktual tunggal. Konflik atau riwayat sebelumnya yang membuat base ambigu memerlukan audit manual.

```sh
python3 tools/extra-merge/merge_toolkit.py \
  --repo /path/to/checkout \
  --base "$BASE_COMMIT" --upstream "$UPSTREAM_COMMIT" --extra "$EXTRA_COMMIT" \
  --out /path/outside/checkout/extra-merge-audit
```

Keluaran harus berupa direktori baru. Opsi `--features /path/to/features.json` memakai katalog lokal lain. `--max-rows` mengatur detail prioritas dalam laporan Markdown dari 0 hingga 40. Keluaran normal termasuk audit yang menemukan konflik; exit 2 berarti input atau audit gagal. Audit memakai database objek sementara dengan akses baca ke objek asli. Tool tidak mengubah refs, commit, index atau working tree sumber. Tidak ada checkout, fetch, eksekusi merge driver dari konfigurasi sumber, atau application build dalam CLI.

## Tinjau laporan dan manifest

- `report.md` memuat pin lengkap, hitungan, prioritas risiko dan gate pengujian. Gunakan `audit.json` untuk detail yang diringkas.
- `audit.json` versi skema 2 memuat `pins`, `counts`, `merge_simulation`, `diff_check`, `changes`, `feature_patch_manifest`, dan `verification`. Masing-masing entri perubahan menyimpan status Git, path lama/baru, mode dan object ID, serta perubahan terkait di sisi lain. Entri rename dihitung sekali per sisi. Overlap dihitung per entri upstream yang beririsan path dengan Extra. Konflik dihitung dari path unik hasil simulasi Git. Ketiganya mengukur hal yang berbeda.
- Setiap item `feature_patch_manifest` menyimpan pin audit, invariants, pemeriksaan terarah, dependency, risiko, langkah rollback, dan indeks berbasis nol ke `changes` untuk tiap sisi. Entri dapat dimiliki beberapa fitur. Gunakan `matches` untuk melihat path fitur dan titik integrasinya. Review tiga arah terhadap object ID yang tercatat sebelum menyiapkan patch fitur. Status setiap usulan masih pending. Simpan keputusan equivalence, adaptasi, penundaan, dan persetujuan pemilik di catatan review.
- `diff_check` memeriksa base terhadap masing-masing input dan terhadap hasil simulasi bila bersih secara tekstual. Gunakan diagnostik terstruktur di `diff_check_details` untuk meninjau whitespace pada pasangan yang diperiksa.
- Laporan mendeteksi rename melalui skor kemiripan Git, penghapusan, overlap dua sisi, konflik Git, gitlink dan perubahan pada manifest, lockfile, konfigurasi build, atribut merge, serta workflow. Ketergantungan fungsi/API, migrasi data, build variants dan perilaku runtime perlu review manusia. Perubahan dependency ditandai berdasar file dan mode, tanpa menyimpulkan pengaruh transitif Gradle. Hasil simulasi dapat berbeda bila integrasi nyata memakai Git atau kebijakan merge yang berbeda.

Untuk melihat entri satu fitur saja, misalnya Calendar

```sh
jq --arg feature calendar '
  . as $audit | .feature_patch_manifest[$feature] |
  {pins, invariants, targeted_checks,
   paths: [.changes.extra[] as $id | $audit.changes[$id]]}
' /path/outside/checkout/extra-merge-audit/audit.json
```

### Skema katalog fitur

Objek JSON berisi `schema_version: 1` dan array `features`. Setiap fitur memakai `id` slug unik, `protected` boolean, dan array string `paths`, `hooks`, `invariants`, `targeted_checks`, `depends_on`. `paths` mencakup file fitur, `hooks` mencakup titik integrasi pada fitur lain atau upstream. Pola pencocokan memakai `fnmatchcase` pada path Git lengkap, sehingga `*` dapat melewati slash. Nama pada `depends_on` harus menunjuk fitur lain yang terdaftar. Perubahan pada dependency memasukkan pengujian fitur pemakai ke rekomendasi secara transitif.

`features.json` menyediakan pemetaan awal untuk Nuvio. Tinjau dan perluas pola terhadap pin aplikasi aktual sebelum adopsi. Hasil pencocokan menunjukkan kandidat ownership, termasuk perubahan upstream yang menyentuh path yang sama. Item Extra yang belum cocok tetap terlihat di audit. Diff dari base juga dapat berisi penghapusan, penundaan upstream, tes atau konfigurasi; cocokkan riwayat perubahan sebelum menyatakan suatu item sebagai custom.

## GitHub Actions

`.github/workflows/extra-merge-toolkit.yml` adalah rancangan untuk ditinjau dan diadopsi dengan persetujuan terpisah. Setelah dipasang, jalankan manual dari default branch repo aplikasi dengan lima SHA publik dan dua tag resmi, atau gunakan branch tooling terisolasi seperti di bawah. Workflow memakai `contents: read`, checkout revisi toolkit dari event tepercaya, lalu fetch commit yang dianalisis ke repositori bare terpisah tanpa submodule. Kode dari commit input tidak dijalankan. Outputnya artefak JSON/Markdown dengan retensi tujuh hari. Workflow tidak terhubung ke job Android, signing, atau rilis.

Laporan memuat nama path dan object ID yang dapat terlihat oleh pembaca artefak. Pakai workflow ini untuk data repo publik; simpan katalog internal dan audit privat di luar repo dan artefak publik. Manifest dan laporan tidak menyertakan isi blob atau potongan diff.

## Pengujian dan efisiensi

```sh
PYTHONDONTWRITEBYTECODE=1 python3 -m unittest discover -s tools/extra-merge/tests -v
```

Pakai daftar uji terarah yang dideduplikasi untuk iterasi, lalu gabungkan kelompok kecil yang sudah direview secara independen. Periksa ulang bila pin, dependensi atau scope berubah. Konflik, perubahan protected, konfigurasi build/distribusi, dan pemetaan yang belum pasti menjadi alasan untuk mempertimbangkan regresi lengkap lebih awal. Full Android host, Android debug packaging dan gate kandidat/perangkat tetap berlaku pada milestone masing-masing. Audit Git hanya mengumpulkan bukti statis; ia tidak mengeksekusi tes dan tidak memberi status lulus aplikasi. Ukur jumlah eksekusi CI dan durasi terhadap merger terdahulu sebelum menyimpulkan penghematan.

## V2 — pemeriksaan kandidat dan disposition

Tambahkan dua pin berikut pada perintah audit lokal untuk mengaktifkan pemeriksaan persis terhadap kandidat.

```sh
  --integration "$INTEGRATION_COMMIT" --candidate "$CANDIDATE_COMMIT"
```

Keduanya wajib diberikan bersama. Base harus merupakan ancestor integration, dan integration harus merupakan ancestor kandidat. Tetap gunakan `--extra` untuk pin Extra **sebelum** perubahan upstream yang diaudit. Ini menjaga pembanding tiga arah tetap valid sekalipun kandidat sudah mengandung commit upstream.

`audit.json` V2 mempertahankan ringkasan `diff_check` dan menambah `diff_check_details` dengan objek `from`, `to`, `status`, `exit_code` dan `diagnostics`. Setiap diagnostik hanya membawa path, baris, kategori allowlist dan exit code. Format Git yang tidak dikenali dapat menghasilkan kategori generik dengan lokasi kosong. Status `execution_status: completed` dan exit 0 berarti laporan berhasil dibuat, termasuk bila `candidate_diff_gate: fail`. Jika pasangan pin opsional dihilangkan, gate berstatus `not-requested`. Workflow mengunggah laporan sebelum memeriksa status gate kandidat. Gate ini mencakup `git diff --check`; penilaian konflik, disposition, Android dan approval tetap terpisah.

Manifest kandidat menilai mode dan object ID per path, termasuk path asal dan tujuan rename. Path pada `upstream-delta` memakai `exact` bila kandidat sama dengan upstream, termasuk penghapusan. `retained` berarti kandidat sama dengan integration. `adapted` berarti kandidat berbeda dari keduanya. Kesetaraan ini bersifat struktural. `outside-upstream-delta` membedakan perubahan di luar delta tersebut dan memerlukan review ownership. Penunjuk `disposition_indices` menghubungkan manifest fitur ke baris yang relevan. Semua baris diawali status `unreviewed`.

Gunakan `--deferred-ledger path.json` untuk memasukkan keputusan sebelumnya. File memakai `schema_version: 1`, `pins` berisi tepat `base`, `upstream`, `integration`, serta array `entries`. Setiap entri berisi path Git dan tiga ID ringkas `reason`, `approval_ref`, `test_ref`. Entri valid untuk path upstream yang masih retained memperoleh status `deferred`. Entri yang sudah tidak cocok tetap tercatat dengan `ledger_status: needs-review`. Tinjau ulang pin dan keputusan sebelum membawa ledger ke interval upstream baru; simpan ledger di lokasi yang sesuai dengan visibilitas datanya.

### Menjalankan dari checkpoint terisolasi setelah persetujuan

Workflow dapat dipasang pada branch tooling terpisah bernama `checkpoint/toolkit-audit-*`. Salin `examples/checkpoint-pins.example.json` menjadi `tools/extra-merge/checkpoint-pins.json` pada branch tersebut dan tinjau pin publiknya. Commit pada branch tooling tersebut dengan marker `[extra-toolkit-audit]` dapat memicu job audit. Gunakan `checkpoint-deferred.json` opsional dalam direktori yang sama untuk ledger **publik**. Checkout selalu berasal dari revisi tooling yang memicu workflow. Commit kandidat hanya difetch dan diperiksa sebagai data. Workflow memverifikasi kedua tag dari repo upstream resmi, mencocokkan SHA hasil peel, dan mencatat provenance publik bersama laporan. Aturan trigger workflow lain di repo perlu diperiksa sebelum penggunaan branch ini.
