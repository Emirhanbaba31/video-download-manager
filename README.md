# VDM // Video Download Manager

`yt-dlp`, `ffmpeg` ve `aria2c` tabanlı, kendi penceresinde çalışan yerel video/ses indirme yöneticisi.

## Kurulum (kullanıcı)
Release'teki `VDM-Setup-x.y.z.exe` dosyasını çalıştırın. ffmpeg ve aria2c installer'ın içinde gelir.

## Geliştirme
- Windows + Python 3.12, `pip install yt-dlp pywebview`
- `ffmpeg` ve (isteğe bağlı) `aria2c` PATH'te olmalı
- Çalıştırma: `python server.py` (veya `start.bat`)
- Test: uygulama açıkken `python selfcheck.py`

## Derleme (exe + installer)
1. `pip install pyinstaller`, Inno Setup 6 kurulu olmalı
2. `bin\` klasörüne `ffmpeg.exe`, `ffprobe.exe`, `aria2c.exe` kopyalayın (repoda yok)
3. `.\build.ps1` → `dist\VDM\` ve `installer_out\VDM-Setup-*.exe`

## Özellikler
- Video (çözünürlük, MP4/MKV/WEBM) veya sadece ses (MP3/M4A/OPUS), oynatma listeleri
- aria2c ile 16 bağlantılı hızlı indirme, HLS/DASH için 8 paralel parça
- Kuyruk, iptal/tekrar, geçmiş, ayarlar (`settings.json`, `history.json` exe'nin yanında)
