# Extra Merge Toolkit — laporan audit

- base: `2acab9bcab6b0b929abb9ae9d89e8f68875a2980`
- upstream: `368040db071c4cd1ce619076c1555f75dfb62ae2`
- extra: `54021e093f9e58e147399fe43aaa2980ace0ee3e`
- integration: `0fe87c10658a3a8e7a3df999e49d9a2a77d79123`
- candidate: `b4f69f4c3c0b479cccc41986f1de6d409962778d`
- Perubahan upstream 1 entri / 1 path, Extra 1, overlap upstream 0.
- Eksekusi audit completed; gate diff integration → candidate fail.
- Konflik simulasi Git 0, entri Extra belum dipetakan 1, entri kandidat belum dipetakan 1.
- Git diff --check: upstream pass, Extra pass, simulasi pass.
- Review semantik dan tes Android masih diperlukan.

## Prioritas review

- Gate kandidat <code>+odd:folder/a\nb.txt</code> — trailing-whitespace, baris 1, exit 2
- extra <code>extra-change</code> — unmapped-extra
- candidate <code>+odd:folder/a\nb.txt</code> — unmapped-candidate
- 0 baris prioritas tambahan ada di audit.json.

## Manifest per fitur

- outside-upstream-delta: exact 0, adapted 1, retained 1, deferred 0.
- upstream-delta: exact 0, adapted 0, retained 1, deferred 0.
- Entri ledger yang perlu review ulang: 0.
- 0 fitur tambahan. Detail dan posisi integrasi ada di audit.json.

## Pengujian

- Review exact diff and protected invariants
- Full Android host tests before integration or candidate
- Android debug packaging at final integration validation
- Signed-candidate verification and device acceptance when authorized
- Pertimbangkan full Android lebih awal karena diff-check-failed, unmapped-candidate, unmapped-extra, unmapped-upstream.
- 0 pemeriksaan terarah unik tercantum di audit.json. Semua tes berstatus belum dijalankan.
