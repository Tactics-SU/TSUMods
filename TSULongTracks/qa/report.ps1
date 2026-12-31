$ErrorActionPreference = 'Stop'
Set-Location (Split-Path $PSScriptRoot)
$latest = Get-ChildItem build/test-*/profiles.csv | Sort-Object LastWriteTime -Descending | Select-Object -First 1
if (!$latest) { throw 'Run GameTest first' }
$dir = New-Item -ItemType Directory -Force build/qa-0.6.2
Copy-Item $latest.FullName, (Join-Path $latest.DirectoryName 'grades.csv') $dir
$data = (Select-String -Path $latest.FullName -SimpleMatch ',smart,').Line -join "`n"
(Get-Content -Raw qa/profile.html).Replace('__DATA__',$data) | Set-Content -Encoding utf8 (Join-Path $dir 'profile.html')
