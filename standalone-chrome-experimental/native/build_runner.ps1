# Restored from hsoliwal/ChromeLLM scripts/build_runner.ps1 at 17a27eaeee (removed by PR #19);
# paths now point at this experimental native folder. Builds ONLY the runner from source here: it
# downloads, copies or bundles no Chrome library, model or other Google binary. The output stays
# out of Git (*.exe is ignored).
param(
  [string]$Zig = "zig"
)

$ErrorActionPreference = "Stop"

$root = $PSScriptRoot
$src = Join-Path $root "ChromeMLBareRunner.cpp"
$outDir = Join-Path $root "build"
New-Item -ItemType Directory -Force $outDir | Out-Null
$out = Join-Path $outDir "ChromeMLBareRunner.exe"

& $Zig c++ `
  -target x86_64-windows-gnu `
  -std=c++17 `
  -O2 `
  -municode `
  "-I$($root)" `
  $src `
  -o $out `
  -lole32 `
  -lwindowscodecs `
  -lpsapi
if ($LASTEXITCODE -ne 0) { throw "zig c++ failed with exit code $LASTEXITCODE" }

Write-Host "Built $out"
Write-Host ("SHA-256 " + (Get-FileHash -Algorithm SHA256 $out).Hash.ToLowerInvariant())
