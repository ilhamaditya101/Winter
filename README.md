# WinterPlugin (Paper 1.20.1)

## Build lewat GitHub
1. Buat repo baru, upload semua isi zip. Folder `.github` harus ada di root repo.
2. Buka tab **Actions**, tunggu workflow **Build** selesai (build pertama beberapa menit).
3. Download artifact **WinterPlugin**, ekstrak, taruh jar di `plugins/`, restart server.

## Command (permission `winter.admin`, default OP)
- `/winter on` : rain/thunder jadi salju
- `/winter off` : kembali normal (infinite ikut mati)
- `/winter infinite on` : turun terus sampai dimatikan (jadi salju hanya kalau winter on)
- `/winter infinite off`

## Cara kerja
Biome diganti menjadi `snowy_plains` hanya di sisi client, jadi world tidak berubah.
Warna rumput/daun tampak pucat selama winter aktif.

## Salju di tanah dan es
Salju menumpuk dan air permukaan membeku saat winter aktif dan cuaca sedang turun. `/winter off` mencairkannya
(chunk yang jauh cair saat dimuat lagi). Atur di bagian `snow` pada config.yml.
