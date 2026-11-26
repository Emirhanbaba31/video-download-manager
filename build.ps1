# Builds dist\VDM (onedir) and installer_out\VDM-Setup-*.exe
# Needs: pip install pyinstaller pywebview yt-dlp ; bin\ with ffmpeg.exe, ffprobe.exe, aria2c.exe ; Inno Setup 6
Set-Location $PSScriptRoot
$work = Join-Path $env:TEMP "vdm-build"
$static = (Resolve-Path static).Path
$bin = (Resolve-Path bin).Path
$icon = (Resolve-Path assets\vdm.ico).Path
python -m PyInstaller server.py --name VDM --onedir --noconsole --noconfirm --icon $icon `
  --add-data "$static;static" --add-binary "$bin\*.exe;bin" `
  --workpath $work --specpath $work --distpath dist --log-level WARN 2>$null
if ($LASTEXITCODE -ne 0) { throw "PyInstaller failed" }
$iscc = @("$env:LOCALAPPDATA\Programs\Inno Setup 6\ISCC.exe", "${env:ProgramFiles(x86)}\Inno Setup 6\ISCC.exe") | Where-Object { Test-Path $_ } | Select-Object -First 1
& $iscc /Q installer.iss
