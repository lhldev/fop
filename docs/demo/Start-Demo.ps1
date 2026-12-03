param([int]$Port = 8090)
$ErrorActionPreference = 'Stop'
$projectRoot = (Resolve-Path (Join-Path $PSScriptRoot '../..')).Path
Set-Location $projectRoot
$demoRoot = Join-Path $projectRoot 'build/campus-demo'
$classes = Join-Path $demoRoot 'classes'
$records = Join-Path $demoRoot 'data'
New-Item -ItemType Directory -Force $classes,$records | Out-Null
# This explicitly resets only the labelled demonstration fixture.
$utf8 = [Text.UTF8Encoding]::new($false)
[IO.File]::WriteAllText((Join-Path $records 'accounts.txt'), "STUDENT_EWALLET|demo-wallet|Demo student wallet|100.00|`n", $utf8)
[IO.File]::WriteAllText((Join-Path $records 'transactions.txt'), '', $utf8)
[IO.File]::WriteAllText((Join-Path $records 'budgets.txt'), "BUDGET|demo-food|Food|50.00|80|$(Get-Date -Format yyyy-MM)`n", $utf8)
$javaSources = (Get-ChildItem src/main/java -Recurse -Filter *.java).FullName
& javac -encoding UTF-8 -d $classes $javaSources
if ($LASTEXITCODE -ne 0) { throw 'Compilation failed.' }
Write-Host "DEMO LEDGER (simulated): http://127.0.0.1:$Port — wallet RM100, Food budget RM50. Real data is untouched."
$env:FOP_DATA_DIR = $records
$env:FOP_KNOWLEDGE_DIR = Join-Path $projectRoot 'knowledge'
$env:PI_CODING_AGENT_DIR = Join-Path $projectRoot 'pi-config'
& java '-Dfile.encoding=UTF-8' "-Dfop.port=$Port" -cp "$classes;$(Join-Path $projectRoot 'src/main/resources')" my.um.fop.Main
