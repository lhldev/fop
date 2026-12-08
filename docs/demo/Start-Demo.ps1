param([int]$Port = 8090)
$ErrorActionPreference = 'Stop'
$projectRoot = (Resolve-Path (Join-Path $PSScriptRoot '../..')).Path
Set-Location $projectRoot
$demoRoot = Join-Path $projectRoot 'build/campus-demo'
$classes = Join-Path $demoRoot 'classes'
$records = Join-Path $demoRoot 'data'
New-Item -ItemType Directory -Force $classes,$records | Out-Null
# Each launch starts an empty demo ledger: only build/campus-demo/data is wiped, never your own data/.
if (Test-Path $records) { try { Remove-Item -Recurse -Force $records -ErrorAction Stop } catch { throw "Could not clear $records. Stop the demo server that is still running (Ctrl+C in its window), then run Start-Demo.ps1 again." } }
New-Item -ItemType Directory -Force $records | Out-Null
$javaSources = (Get-ChildItem src/main/java -Recurse -Filter *.java).FullName
& javac -encoding UTF-8 -d $classes $javaSources
if ($LASTEXITCODE -ne 0) { throw 'Compilation failed.' }
Write-Host "DEMO (simulated): http://127.0.0.1:$Port - open Demos and load a persona. Real data is untouched."
$env:FOP_DATA_DIR = $records
$env:FOP_KNOWLEDGE_DIR = Join-Path $projectRoot 'knowledge'
$env:PI_CODING_AGENT_DIR = Join-Path $projectRoot 'pi-config'
$env:FOP_API_BASE_URL = "http://127.0.0.1:$Port"
& java '-Dfile.encoding=UTF-8' "-Dfop.port=$Port" -cp "$classes;$(Join-Path $projectRoot 'src/main/resources')" my.um.fop.Main
