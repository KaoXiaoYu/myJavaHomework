<#
.SYNOPSIS
  Repeatable "from zero" acceptance for OpenLIMS (RuoYi + OpenLIMS jar).

.DESCRIPTION
  Rebuilds a disposable MySQL database named openlims_from_zero_acceptance
  (or an allowed _acceptance suffix), imports the stock RuoYi/quartz SQL and
  the two upgrade SQL files, boots a SEPARATE backend instance on a
  non-production port against that database, waits for health + seed data,
  asserts DB/API state, optionally creates one TEST-ZERO consumable through
  the real HTTP API, and then stops its own JVM and drops the disposable DB.

  It never stops the main services (8080 backend, 5174 Vite, 3306 MySQL), never
  writes the main database, and never prints credentials or tokens.
  DB credentials are read at runtime from config/openlims-private.yml (gitignored).
  Only the public RuoYi demo login (admin / admin123, already public in the
  stock RuoYi SQL / existing e2e scripts) is referenced in this file.

  Requiring Windows PowerShell 5.1+ (run with powershell.exe or pwsh).
  Run from anywhere: paths are resolved relative to the repository root.

.PARAMETER Database
  Disposable target DB. Default openlims_from_zero_acceptance. Only
  ^openlims_from_zero_acceptance(?:_[a-z0-9][a-z0-9_]{0,30})?$ is accepted.

.PARAMETER Port
  Port for the temporary backend. Default 18080. Reserved main/aux ports are rejected.

.PARAMETER KeepDatabase
  Do not drop the disposable database at the end (debugging/evidence only).

.PARAMETER KeepRunning
  Do not stop the temporary backend and keep the database (implies KeepDatabase).
  The instance is left on the selected port; stop it manually via its PID (pid.txt).

.PARAMETER StartupTimeoutSec
  Max seconds to wait for health UP + seed readiness. Default 90.

.PARAMETER HealthPollIntervalMs
  Poll interval. Default 1000.

.PARAMETER MaxLogBytes
  Abort if backend logs grow beyond this many bytes during startup/wait. Default 64 MiB.

.PARAMETER JarPath
  Backend jar. Default ruoyi-admin/target/ruoyi-admin.jar (never rebuilt here).

.PARAMETER EvidenceRoot
  Evidence root directory. Default .codex-run/acceptance/from-zero.

.EXAMPLE
  powershell.exe -NoProfile -ExecutionPolicy Bypass -File .\scripts\ruoyi-openlims-acceptance\from-zero.ps1

.EXAMPLE
  powershell.exe -NoProfile -ExecutionPolicy Bypass -File .\scripts\ruoyi-openlims-acceptance\from-zero.ps1 -Database openlims_from_zero_acceptance_second -Port 18081

.NOTES
  Exit codes: 0 = PASS, 1 = acceptance failure, 2 = invalid invocation / setup error.
  Real LLM calls are NOT made here (no /chat, no model test endpoint).
  A separate real-model smoke test lives in scripts/ruoyi-openlims-acceptance/real-ai-smoke.mjs
  and is not invoked by this script.
#>
[CmdletBinding()]
param(
    [string]$Database = 'openlims_from_zero_acceptance',
    [int]$Port = 18080,
    [switch]$KeepDatabase,
    [switch]$KeepRunning,
    [int]$StartupTimeoutSec = 90,
    [int]$HealthPollIntervalMs = 1000,
    [int]$MaxLogBytes = 67108864,
    [string]$JarPath = '',
    [string]$EvidenceRoot = ''
)

Set-StrictMode -Version 2.0
$ErrorActionPreference = 'Stop'
try { [Console]::OutputEncoding = [System.Text.Encoding]::UTF8 } catch { }
Add-Type -AssemblyName System.Net.Http

# ---------------------------------------------------------------------------
# Script-scope state
# ---------------------------------------------------------------------------
$script:Failures = New-Object System.Collections.ArrayList
$script:Checks = New-Object System.Collections.ArrayList
$script:Steps = New-Object System.Collections.ArrayList
$script:Evidence = [ordered]@{}
$script:Cleanup = [ordered]@{}
$script:DbTouched = $false
$script:JavaProc = $null
$script:JavaPid = $null
$script:RunDir = $null
$script:RunId = $null
$script:SqlLogDir = $null
$script:StdoutPath = $null
$script:StderrPath = $null
$script:LogSample = @{ stdout = ''; stderr = '' }
$script:FatalMessage = $null
$script:MainBefore = $null
$script:MainAfter = $null
$script:PhaseDetail = ''
$script:KeepDb = ([bool]$KeepDatabase -or [bool]$KeepRunning)
$script:KeepRun = [bool]$KeepRunning
$script:ListenPort = $Port
$script:DbName = $Database
$script:StartupTimeoutSec = $StartupTimeoutSec
$script:HealthPollIntervalMs = $HealthPollIntervalMs
$script:MaxLogBytes = $MaxLogBytes
$script:ProfileDirArg = ''
$script:LogbackArg = ''
$script:JdbcUrl = ''
$script:Marker = ''
$script:RuoYiAdminUser = 'admin'
$script:RuoYiAdminPassword = 'admin123'
$script:SharedLogDir = 'E:\home\ruoyi\logs'
$script:HttpClient = $null
$script:MySqlExe = $null
$script:JavaExe = $null
$script:MainDbName = ''
$script:DbUser = $null
$script:DbPass = $null
$script:RepoRoot = $null
$script:JarPath = $null
$script:EvidenceRoot = $null
$script:Timestamp = $null
$script:ExpectedVersions = @()
$script:LaunchSw = $null
$script:LaunchStartedAt = $null

# ---------------------------------------------------------------------------
# Helpers
# ---------------------------------------------------------------------------
function Shorten {
    param([string]$Text, [int]$Max = 300)
    if ($null -eq $Text) { return '' }
    $t = ($Text -replace '\s+', ' ').Trim()
    if ($t.Length -le $Max) { return $t }
    return $t.Substring(0, $Max) + '...'
}

function Write-Utf8Text {
    param([string]$Path, [string]$Text)
    $enc = New-Object System.Text.UTF8Encoding($false)
    [System.IO.File]::WriteAllText($Path, $Text, $enc)
}

function Add-Step {
    param([string]$Name, [string]$Status, [double]$DurationMs, [string]$Detail = '')
    [void]$script:Steps.Add([ordered]@{
        step = $script:Steps.Count + 1
        name = $Name
        status = $Status
        durationMs = [Math]::Round($DurationMs, 0)
        detail = (Shorten $Detail 400)
    })
}

function Add-Check {
    param([string]$Name, [bool]$Ok, [string]$Detail = '')
    [void]$script:Checks.Add([ordered]@{
        name = $Name
        ok = $Ok
        detail = (Shorten $Detail 500)
    })
    if (-not $Ok) { [void]$script:Failures.Add(($Name + ' :: ' + (Shorten $Detail 300))) }
    if ($Ok) {
        Write-Host ("  [PASS] {0}{1}" -f $Name, $(if ($Detail) { ' - ' + (Shorten $Detail 180) } else { '' }))
    } else {
        Write-Host ("  [FAIL] {0} - {1}" -f $Name, (Shorten $Detail 400))
    }
}

function Invoke-Phase {
    param([string]$Name, [scriptblock]$Body)
    $script:PhaseDetail = ''
    $sw = New-Object System.Diagnostics.Stopwatch
    $sw.Start()
    $status = 'passed'
    try {
        & $Body
    } catch {
        $status = 'failed'
        $msg = $_.Exception.Message
        if ($script:PhaseDetail) { $script:PhaseDetail = $script:PhaseDetail + ' | ' + $msg } else { $script:PhaseDetail = $msg }
        throw
    } finally {
        $sw.Stop()
        Add-Step -Name $Name -Status $status -DurationMs $sw.Elapsed.TotalMilliseconds -Detail $script:PhaseDetail
    }
}

function Get-Prop {
    param($Object, [string]$Name, $Default = $null)
    if ($null -eq $Object) { return $Default }
    $prop = $Object.PSObject.Properties[$Name]
    if ($null -eq $prop) { return $Default }
    return $prop.Value
}

function Quote-NativeArg {
    param([string]$Arg)
    if ($Arg -match '[\s"]') { return '"' + ($Arg -replace '"', '\"') + '"' }
    return $Arg
}

function Test-PortListening {
    param([int]$TargetPort)
    $listeners = [System.Net.NetworkInformation.IPGlobalProperties]::GetIPGlobalProperties().GetActiveTcpListeners()
    foreach ($ep in $listeners) {
        if ($ep.Port -eq $TargetPort) { return $true }
    }
    return $false
}

function Read-LogText {
    param([string]$Path)
    if (-not $Path) { return '' }
    if (-not (Test-Path -LiteralPath $Path)) { return '' }
    $fs = $null
    $sr = $null
    try {
        $fs = New-Object System.IO.FileStream($Path, [System.IO.FileMode]::Open, [System.IO.FileAccess]::Read, [System.IO.FileShare]::ReadWrite)
        $sr = New-Object System.IO.StreamReader($fs, [System.Text.Encoding]::UTF8, $true)
        return $sr.ReadToEnd()
    } catch {
        return ''
    } finally {
        if ($sr) { $sr.Dispose() }
        if ($fs) { $fs.Dispose() }
    }
}

function Find-MySqlClient {
    $cmd = Get-Command mysql.exe -ErrorAction SilentlyContinue
    if ($cmd) { return $cmd.Source }
    $candidates = @(
        'C:\Program Files\MySQL\MySQL Server 8.0\bin\mysql.exe',
        'C:\Program Files\MySQL\MySQL Server 8.4\bin\mysql.exe',
        'C:\Program Files\MySQL\MySQL Server 9.0\bin\mysql.exe',
        'C:\xampp\mysql\bin\mysql.exe',
        'D:\xampp\mysql\bin\mysql.exe'
    )
    foreach ($p in $candidates) { if (Test-Path -LiteralPath $p) { return $p } }
    return $null
}

function Find-JavaExe {
    if ($env:JAVA_HOME) {
        $candidate = Join-Path $env:JAVA_HOME 'bin\java.exe'
        if (Test-Path -LiteralPath $candidate) { return $candidate }
    }
    $cmd = Get-Command java.exe -ErrorAction SilentlyContinue
    if ($cmd) { return $cmd.Source }
    return $null
}

function Read-PrivateDbConfig {
    param([string]$Path)
    if (-not (Test-Path -LiteralPath $Path)) {
        throw 'Missing config/openlims-private.yml (copy config/openlims-private.example.yml and fill local DB credentials; never commit it).'
    }
    $text = [System.IO.File]::ReadAllText($Path, [System.Text.Encoding]::UTF8)
    $lines = $text -split "`r?`n"
    $dbStart = -1
    $dbIndent = 0
    for ($i = 0; $i -lt $lines.Count; $i++) {
        if ($lines[$i] -match '^(\s+)database:\s*(#.*)?$') { $dbStart = $i; $dbIndent = $Matches[1].Length; break }
    }
    if ($dbStart -lt 0) { throw 'Could not find the openlims.database block in config/openlims-private.yml.' }
    $map = @{}
    for ($j = $dbStart + 1; $j -lt $lines.Count; $j++) {
        $ln = $lines[$j]
        if ($ln -match '^\s*$' -or $ln -match '^\s*#') { continue }
        if ($ln -notmatch '^(\s+)(.*)$') { break }
        $indent = $Matches[1].Length
        $kvText = $Matches[2]
        if ($indent -le $dbIndent) { break }
        if ($kvText -match '^([A-Za-z0-9_-]+):\s*(.*)$') {
            $k = $Matches[1]
            $v = $Matches[2].Trim()
            if ($v -match '^"(.*)"\s*(#.*)?$') { $v = $Matches[1] }
            elseif ($v -match "^'(.*)'\s*(#.*)?$") { $v = $Matches[1] }
            elseif ($v -match '^(.*?)\s+#.*$') { $v = $Matches[1].Trim() }
            $map[$k] = $v
        }
    }
    foreach ($need in @('url', 'username', 'password')) {
        if (-not $map.ContainsKey($need) -or -not $map[$need]) { throw "config/openlims-private.yml openlims.database.$need is missing or empty." }
    }
    $m = [regex]::Match($map['url'], '^jdbc:mysql://[^/]+/([^?]+)')
    if (-not $m.Success) { throw 'Could not parse the database name from openlims.database.url in config/openlims-private.yml.' }
    $mainDb = $m.Groups[1].Value
    if ($mainDb -notmatch '^[A-Za-z0-9_]+$') { throw 'Parsed main database name contains unexpected characters.' }
    return [ordered]@{
        Username = $map['username']
        Password = $map['password']
        Url = $map['url']
        MainDb = $mainDb
    }
}

function Invoke-MySql {
    param([string]$Sql, [string]$Tag, [string]$Database = '')
    if ($Sql -match "[\r\n]") { throw "SQL passed to mysql -e must be single line ($Tag)" }
    if ($Tag -notmatch '^[a-z0-9_-]+$') { throw "Invalid SQL tag: $Tag" }
    $outPath = Join-Path $script:SqlLogDir ($Tag + '.out.txt')
    $errPath = Join-Path $script:SqlLogDir ($Tag + '.err.txt')
    $argList = @('-h', '127.0.0.1', '-P', '3306', '-u', $script:DbUser, '--default-character-set=utf8mb4', '-N', '-B')
    if ($Database) { $argList += @('--database=' + $Database) }
    $argList += @('-e', $Sql)
    $argLine = ($argList | ForEach-Object { Quote-NativeArg $_ }) -join ' '
    $oldPwd = $env:MYSQL_PWD
    $env:MYSQL_PWD = $script:DbPass
    try {
        $p = Start-Process -FilePath $script:MySqlExe -ArgumentList $argLine -NoNewWindow -PassThru -Wait -RedirectStandardOutput $outPath -RedirectStandardError $errPath
    } finally {
        if ($null -eq $oldPwd) { Remove-Item Env:MYSQL_PWD -ErrorAction SilentlyContinue } else { $env:MYSQL_PWD = $oldPwd }
    }
    $stdout = ''
    $stderr = ''
    if (Test-Path -LiteralPath $outPath) { $stdout = [System.IO.File]::ReadAllText($outPath, [System.Text.Encoding]::UTF8) }
    if (Test-Path -LiteralPath $errPath) { $stderr = [System.IO.File]::ReadAllText($errPath, [System.Text.Encoding]::UTF8) }
    return [pscustomobject]@{
        ExitCode = $p.ExitCode
        StdOut = $stdout.Trim()
        StdErr = $stderr.Trim()
        Tag = $Tag
        OutFile = $outPath
        ErrFile = $errPath
    }
}

function Invoke-MySqlChecked {
    param([string]$Sql, [string]$Tag, [string]$Database = '')
    $r = Invoke-MySql -Sql $Sql -Tag $Tag -Database $Database
    if ($r.ExitCode -ne 0) {
        throw "MySQL command '$Tag' failed (exit $($r.ExitCode)): $(Shorten ($r.StdErr + ' ' + $r.StdOut) 500)"
    }
    return $r
}

function Invoke-SqlFileImport {
    param([string]$Tag, [string]$FilePath)
    $outPath = Join-Path $script:SqlLogDir ($Tag + '.out.txt')
    $errPath = Join-Path $script:SqlLogDir ($Tag + '.err.txt')
    $argList = @('-h', '127.0.0.1', '-P', '3306', '-u', $script:DbUser, '--default-character-set=utf8mb4', ('--database=' + $script:DbName))
    $argLine = ($argList | ForEach-Object { Quote-NativeArg $_ }) -join ' '
    $oldPwd = $env:MYSQL_PWD
    $env:MYSQL_PWD = $script:DbPass
    $sw = New-Object System.Diagnostics.Stopwatch
    $sw.Start()
    try {
        $p = Start-Process -FilePath $script:MySqlExe -ArgumentList $argLine -NoNewWindow -PassThru -Wait -RedirectStandardInput $FilePath -RedirectStandardOutput $outPath -RedirectStandardError $errPath
    } finally {
        $sw.Stop()
        if ($null -eq $oldPwd) { Remove-Item Env:MYSQL_PWD -ErrorAction SilentlyContinue } else { $env:MYSQL_PWD = $oldPwd }
    }
    $stdout = ''
    $stderr = ''
    if (Test-Path -LiteralPath $outPath) { $stdout = [System.IO.File]::ReadAllText($outPath, [System.Text.Encoding]::UTF8) }
    if (Test-Path -LiteralPath $errPath) { $stderr = [System.IO.File]::ReadAllText($errPath, [System.Text.Encoding]::UTF8) }
    $errorLines = New-Object System.Collections.ArrayList
    $warningCount = 0
    foreach ($ln in ($stderr -split "`r?`n")) {
        if ($ln -match '^(ERROR|mysql: \[ERROR\])') { [void]$errorLines.Add((Shorten $ln 300)) }
        elseif ($ln -match '^(Warning|mysql: \[Warning\])') { $warningCount++ }
    }
    return [pscustomobject]@{
        ExitCode = $p.ExitCode
        ElapsedMs = [Math]::Round($sw.Elapsed.TotalMilliseconds, 0)
        ErrorLines = @($errorLines)
        WarningCount = $warningCount
        StdOutTail = (Shorten $stdout 300)
        StdErrTail = (Shorten $stderr 400)
    }
}

function Invoke-JsonRequest {
    param([string]$Method, [string]$Url, [string]$Token = '', $Body = $null, [int]$TimeoutMs = 30000)
    $req = $null
    $resp = $null
    $cts = $null
    $sw = New-Object System.Diagnostics.Stopwatch
    $sw.Start()
    try {
        $req = [System.Net.Http.HttpRequestMessage]::new([System.Net.Http.HttpMethod]::new($Method.ToUpperInvariant()), $Url)
        if ($Token) { $req.Headers.Authorization = [System.Net.Http.Headers.AuthenticationHeaderValue]::new('Bearer', $Token) }
        if ($null -ne $Body) {
            $json = $Body | ConvertTo-Json -Depth 10 -Compress
            $req.Content = [System.Net.Http.StringContent]::new($json, [System.Text.Encoding]::UTF8, 'application/json')
        }
        $cts = New-Object System.Threading.CancellationTokenSource
        $cts.CancelAfter($TimeoutMs)
        $resp = $script:HttpClient.SendAsync($req, $cts.Token).GetAwaiter().GetResult()
        $text = $resp.Content.ReadAsStringAsync().GetAwaiter().GetResult()
        $jsonObj = $null
        try { $jsonObj = $text | ConvertFrom-Json } catch { }
        return [pscustomobject]@{ Ok = $true; Status = [int]$resp.StatusCode; Text = $text; Json = $jsonObj; ElapsedMs = [Math]::Round($sw.Elapsed.TotalMilliseconds, 1); Error = '' }
    } catch {
        return [pscustomobject]@{ Ok = $false; Status = 0; Text = ''; Json = $null; ElapsedMs = [Math]::Round($sw.Elapsed.TotalMilliseconds, 1); Error = $_.Exception.Message }
    } finally {
        $sw.Stop()
        if ($resp) { $resp.Dispose() }
        if ($req) { $req.Dispose() }
        if ($cts) { $cts.Dispose() }
    }
}

function Get-RouterEntries {
    param($Nodes)
    $acc = New-Object System.Collections.ArrayList
    foreach ($n in @($Nodes)) {
        if ($null -eq $n) { continue }
        $propNames = @($n.PSObject.Properties.Name)
        $title = ''
        if ($propNames -contains 'meta') {
            $meta = $n.meta
            if ($null -ne $meta) { $title = [string](Get-Prop $meta 'title' '') }
        }
        $name = ''; if ($propNames -contains 'name') { $name = [string]$n.name }
        $path = ''; if ($propNames -contains 'path') { $path = [string]$n.path }
        $comp = ''; if ($propNames -contains 'component') { $comp = [string]$n.component }
        [void]$acc.Add([pscustomobject]@{ name = $name; path = $path; component = $comp; title = $title })
        if (($propNames -contains 'children') -and $n.children) {
            foreach ($c in @(Get-RouterEntries -Nodes $n.children)) { [void]$acc.Add($c) }
        }
    }
    return $acc.ToArray()
}

function Get-MainSnapshot {
    param([string]$Prefix)
    $main = $script:MainDbName
    $countSql = "SELECT CONCAT_WS('|', (SELECT COUNT(*) FROM $main.accounts), (SELECT COUNT(*) FROM $main.lab_equipments), (SELECT COUNT(*) FROM $main.lab_consumables), (SELECT COUNT(*) FROM $main.ai_kb_documents), (SELECT COUNT(*) FROM $main.ai_knowledge_bases), (SELECT COUNT(*) FROM $main.ai_skills), (SELECT COUNT(*) FROM $main.ai_model_configs))"
    $r1 = Invoke-MySql -Sql $countSql -Tag ($Prefix + '-counts')
    if ($r1.ExitCode -ne 0) { throw "Read-only snapshot of main DB failed ($Prefix counts): $(Shorten ($r1.StdErr + ' ' + $r1.StdOut) 400)" }
    $p = $r1.StdOut.Trim() -split '\|'
    if ($p.Count -ne 7) { throw "Unexpected main DB snapshot shape ($Prefix counts): $(Shorten $r1.StdOut 200)" }
    $counts = [ordered]@{
        accounts = [int]$p[0]
        lab_equipments = [int]$p[1]
        lab_consumables = [int]$p[2]
        ai_kb_documents = [int]$p[3]
        ai_knowledge_bases = [int]$p[4]
        ai_skills = [int]$p[5]
        ai_model_configs = [int]$p[6]
    }
    $flySql = "SELECT CONCAT_WS('|', COUNT(*), COALESCE(MAX(installed_rank),0), COALESCE(MAX(installed_on),'')) FROM $main.flyway_schema_history"
    $r2 = Invoke-MySql -Sql $flySql -Tag ($Prefix + '-flyway')
    if ($r2.ExitCode -ne 0) { throw "Read-only flyway snapshot of main DB failed ($Prefix): $(Shorten ($r2.StdErr + ' ' + $r2.StdOut) 400)" }
    $f = $r2.StdOut.Trim() -split '\|'
    if ($f.Count -ne 3) { throw "Unexpected main DB flyway snapshot shape ($Prefix): $(Shorten $r2.StdOut 200)" }
    $markerSql = "SELECT COUNT(*) FROM $main.lab_consumables WHERE name='$($script:Marker)'"
    $r3 = Invoke-MySql -Sql $markerSql -Tag ($Prefix + '-marker')
    if ($r3.ExitCode -ne 0) { throw "Read-only marker snapshot of main DB failed ($Prefix): $(Shorten ($r3.StdErr + ' ' + $r3.StdOut) 400)" }
    return [pscustomobject]@{
        capturedAt = (Get-Date).ToString('o')
        counts = $counts
        flyway = [ordered]@{ rows = [int]$f[0]; maxRank = [int]$f[1]; maxInstalledOn = $f[2] }
        markerRows = [int]$r3.StdOut.Trim()
    }
}

function Get-DbReadinessCounts {
    $sql = "SELECT CONCAT_WS('|', (SELECT COUNT(*) FROM accounts), (SELECT COUNT(*) FROM lab_equipments), (SELECT COUNT(*) FROM lab_consumables), (SELECT COUNT(*) FROM ai_kb_documents), (SELECT COUNT(*) FROM ai_knowledge_bases), (SELECT COUNT(*) FROM ai_skills), (SELECT COUNT(*) FROM ai_model_configs), (SELECT COUNT(*) FROM flyway_schema_history))"
    $r = Invoke-MySql -Database $script:DbName -Sql $sql -Tag 'poll-seed-counts'
    if ($r.ExitCode -ne 0) { return $null }
    $p = $r.StdOut.Trim() -split '\|'
    if ($p.Count -ne 8) { return $null }
    return [pscustomobject]@{
        accounts = [int]$p[0]; equipment = [int]$p[1]; consumables = [int]$p[2]; docs = [int]$p[3]
        kb = [int]$p[4]; skills = [int]$p[5]; models = [int]$p[6]; flyway = [int]$p[7]
    }
}

function Get-LogFacts {
    $out = ''
    $err = ''
    if ($script:StdoutPath) { $out = Read-LogText $script:StdoutPath }
    if ($script:StderrPath) { $err = Read-LogText $script:StderrPath }
    $combined = $out + "`n" + $err
    $allErrorLines = New-Object System.Collections.ArrayList
    $unexpectedErrorLines = New-Object System.Collections.ArrayList
    $benignErrorLines = New-Object System.Collections.ArrayList
    $benignCount = 0
    $unexpectedCount = 0
    # Known benign noise: RuoYi's JWT filter logs ERROR when it inspects an OpenLIMS access token carried in the
    # shared Authorization header (the two components use different signing keys). The request still succeeds via
    # OpenLIMS's own authentication, so these lines are counted separately and never hide any other ERROR/FATAL.
    $benignPattern = '\] ERROR c\.r\.f\.web\.service\.TokenService - .*JWT signature does not match locally computed signature'
    foreach ($m in [regex]::Matches($out, '(?m)^\d{4}-\d{2}-\d{2} \d{2}:\d{2}:\d{2}\.\d{3} \[[^\]]*\] (ERROR|FATAL) .*$')) {
        $line = Shorten $m.Value 300
        [void]$allErrorLines.Add($line)
        if ($m.Value -match $benignPattern) {
            $benignCount = $benignCount + 1
            if ($benignErrorLines.Count -lt 8) { [void]$benignErrorLines.Add($line) }
        } else {
            $unexpectedCount = $unexpectedCount + 1
            if ($unexpectedErrorLines.Count -lt 8) { [void]$unexpectedErrorLines.Add($line) }
        }
    }
    $fatalPatterns = @(
        'APPLICATION FAILED TO START', 'OutOfMemoryError', 'BeanCreationException', 'FlywayException',
        'Communications link failure', 'Logging system failed to initialize', 'Could not resolve placeholder',
        'Error creating bean', 'Failed to configure a DataSource', 'Web server failed to start'
    )
    $fatalHits = @()
    foreach ($pat in $fatalPatterns) { if ($combined -match [regex]::Escape($pat)) { $fatalHits += $pat } }
    $dateLines = ([regex]::Matches($out, '(?m)^\d{4}-\d{2}-\d{2} \d{2}:\d{2}:\d{2}\.\d{3} ')).Count
    $facts = [ordered]@{
        stdoutPath = $script:StdoutPath
        stderrPath = $script:StderrPath
        stdoutBytes = [System.Text.Encoding]::UTF8.GetByteCount($out)
        stderrBytes = [System.Text.Encoding]::UTF8.GetByteCount($err)
        timestampedLineCount = $dateLines
        errorOrFatalLineCount = $allErrorLines.Count
        unexpectedErrorOrFatalLineCount = $unexpectedCount
        knownBenignTokenServiceSignatureCount = $benignCount
        errorLines = @($unexpectedErrorLines)
        knownBenignErrorLines = @($benignErrorLines)
        benignPatternNote = 'Known benign: RuoYi TokenService ERROR "JWT signature does not match locally computed signature" emitted when its JWT filter inspects an OpenLIMS access token in the shared Authorization header on /api/v1/**; those requests still return HTTP 200 via OpenLIMS auth. Non-benign ERROR/FATAL lines still fail the run.'
        fatalMarkers = @($fatalHits)
        pidInLog = ''
        startedLine = ''
        startedSeconds = $null
        flywayDatabaseLine = ''
        flywayDatabase = ''
        activeProfile = ''
        stdoutTail = $(if ($out.Length -gt 1800) { $out.Substring($out.Length - 1800) } else { $out })
        stderrTail = $(if ($err.Length -gt 1000) { $err.Substring($err.Length - 1000) } else { $err })
    }
    $mPid = [regex]::Match($out, 'with PID (\d+)')
    if ($mPid.Success) { $facts['pidInLog'] = $mPid.Groups[1].Value }
    $mStarted = [regex]::Match($out, 'Started RuoYiApplication in ([\d.]+) seconds')
    if ($mStarted.Success) { $facts['startedLine'] = (Shorten $mStarted.Value 200); $facts['startedSeconds'] = [double]$mStarted.Groups[1].Value }
    $mDb = [regex]::Match($out, 'Database: jdbc:mysql://[^/\s]+/([^?\s]+)')
    if ($mDb.Success) { $facts['flywayDatabaseLine'] = (Shorten $mDb.Value 250); $facts['flywayDatabase'] = $mDb.Groups[1].Value }
    $mActive = [regex]::Match($out, 'The following \d+ profile(?:s)? (?:is|are) active: "([^"]+)"')
    if ($mActive.Success) { $facts['activeProfile'] = $mActive.Groups[1].Value }
    return $facts
}

function Stop-OwnJava {
    $res = [ordered]@{
        attempted = $false
        stopped = $false
        pid = $script:JavaPid
        port = $script:ListenPort
        verifiedByCmdline = $false
        portFreeAfter = $false
        note = ''
    }
    $proc = $script:JavaProc
    if ($null -eq $proc -and $script:JavaPid) { $proc = Get-Process -Id $script:JavaPid -ErrorAction SilentlyContinue }
    if ($null -eq $proc) {
        $res['stopped'] = $true
        $res['portFreeAfter'] = (-not (Test-PortListening $script:ListenPort))
        $res['note'] = 'no temporary Java instance was started'
        return $res
    }
    try { $proc.Refresh() } catch { }
    if ($proc.HasExited) {
        $res['stopped'] = $true
        $res['portFreeAfter'] = (-not (Test-PortListening $script:ListenPort))
        $res['note'] = 'process had already exited'
        return $res
    }
    $res['attempted'] = $true
    $procId = $proc.Id
    $info = $null
    try { $info = Get-CimInstance Win32_Process -Filter ("ProcessId = " + $procId) -ErrorAction SilentlyContinue } catch { }
    $cmd = ''
    if ($info) { $cmd = [string]$info.CommandLine }
    $markerPort = '--server.port=' + $script:ListenPort
    $okCmd = ($cmd -and $cmd.Contains($markerPort) -and $cmd.Contains('ruoyi-admin.jar') -and $cmd.Contains($script:DbName))
    if (-not $okCmd) {
        $res['note'] = 'refusing to kill: PID command line did not match our jar/port/database markers'
        $res['cmdlineSample'] = (Shorten $cmd 200)
        return $res
    }
    $res['verifiedByCmdline'] = $true
    try { Stop-Process -Id $procId -Force -ErrorAction Stop } catch { $res['note'] = 'Stop-Process: ' + $_.Exception.Message }
    $deadline = (Get-Date).AddSeconds(12)
    while ((Get-Date) -lt $deadline) {
        try { $proc.Refresh() } catch { }
        if ($proc.HasExited -and -not (Test-PortListening $script:ListenPort)) { break }
        Start-Sleep -Milliseconds 300
    }
    try { $proc.Refresh() } catch { }
    if (-not $proc.HasExited) {
        try {
            $tk = Start-Process -FilePath 'taskkill.exe' -ArgumentList ("/PID " + $procId + " /T /F") -WindowStyle Hidden -PassThru -Wait
            Start-Sleep -Milliseconds 800
        } catch { }
        try { $proc.Refresh() } catch { }
    }
    # A terminated process can linger in the process table while a Process handle
    # (including our own $proc) is still open, so Get-Process alone is not a liveness
    # test; check HasExited on the freshly opened process object.
    $alive = $false
    $lingering = $null
    try { $lingering = Get-Process -Id $procId -ErrorAction SilentlyContinue } catch { }
    if ($null -ne $lingering) {
        try { $lingering.Refresh(); if (-not $lingering.HasExited) { $alive = $true } } catch { $alive = $false }
        try { $lingering.Dispose() } catch { }
    }
    $res['stillInProcessTable'] = ($null -ne $lingering)
    $res['stopped'] = (-not $alive)
    $pfDeadline = (Get-Date).AddSeconds(5)
    while ((Get-Date) -lt $pfDeadline) {
        if (-not (Test-PortListening $script:ListenPort)) { break }
        Start-Sleep -Milliseconds 250
    }
    $res['portFreeAfter'] = (-not (Test-PortListening $script:ListenPort))
    if ($res['stopped']) { try { $proc.Dispose() } catch { } }
    return $res
}

function Remove-AcceptanceDatabase {
    $res = [ordered]@{
        attempted = $false
        dropped = $false
        existsAfter = $null
        note = ''
    }
    if (-not $script:DbTouched) {
        $res['note'] = 'not touched by this run'
        if ($script:MySqlExe) {
            $q = Invoke-MySql -Sql ("SELECT COUNT(*) FROM information_schema.SCHEMATA WHERE SCHEMA_NAME='" + $script:DbName + "'") -Tag 'cleanup-db-exists'
            if ($q.ExitCode -eq 0) { $res['existsAfter'] = ($q.StdOut.Trim() -ne '0') }
        }
        return $res
    }
    $res['attempted'] = $true
    if ($script:DbName -notmatch '^openlims_from_zero_acceptance(?:_[a-z0-9][a-z0-9_]{0,30})?$') {
        $res['note'] = 'refusing to drop non-whitelisted database'
        return $res
    }
    $r = Invoke-MySql -Sql ("DROP DATABASE IF EXISTS " + $script:DbName) -Tag 'cleanup-drop-db'
    if ($r.ExitCode -ne 0) {
        $res['note'] = (Shorten ($r.StdErr + ' ' + $r.StdOut) 300)
        return $res
    }
    $q = Invoke-MySql -Sql ("SELECT COUNT(*) FROM information_schema.SCHEMATA WHERE SCHEMA_NAME='" + $script:DbName + "'") -Tag 'cleanup-db-check'
    if ($q.ExitCode -eq 0) {
        $res['existsAfter'] = ($q.StdOut.Trim() -ne '0')
        $res['dropped'] = (-not $res['existsAfter'])
    } else {
        $res['note'] = (Shorten $q.StdErr 300)
    }
    return $res
}

# ---------------------------------------------------------------------------
# Main
# ---------------------------------------------------------------------------
$exitCode = 2
try {
    # ---- 1. parameter validation (pure, no side effects) -------------------
    if ($Database -cnotmatch '^openlims_from_zero_acceptance(?:_[a-z0-9][a-z0-9_]{0,30})?$') {
        throw "Refusing database '$Database'. Only openlims_from_zero_acceptance or openlims_from_zero_acceptance_<suffix> (lowercase letters/digits/underscore, suffix starts alnum) is allowed. Main DBs and system DBs are rejected."
    }
    if ($Port -lt 1024 -or $Port -gt 65535) { throw "Invalid -Port $Port (must be 1024..65535)." }
    $reservedPorts = @(8080, 5174, 3306, 33060, 5173, 4173, 5109, 9222, 9229, 8081)
    if ($reservedPorts -contains $Port) { throw "Refusing reserved port $Port (main backend 8080 / Vite 5174 / MySQL 3306 and other shared services are off limits)." }
    if ($StartupTimeoutSec -lt 10 -or $StartupTimeoutSec -gt 600) { throw "-StartupTimeoutSec must be 10..600." }
    if ($HealthPollIntervalMs -lt 100 -or $HealthPollIntervalMs -gt 10000) { throw "-HealthPollIntervalMs must be 100..10000." }
    if ($MaxLogBytes -lt 1048576) { throw "-MaxLogBytes must be >= 1048576." }

    $script:RepoRoot = (Resolve-Path -LiteralPath (Join-Path $PSScriptRoot '..\..')).Path
    if (-not $JarPath) { $JarPath = Join-Path $script:RepoRoot 'ruoyi-admin\target\ruoyi-admin.jar' }
    elseif (-not [System.IO.Path]::IsPathRooted($JarPath)) { $JarPath = Join-Path $script:RepoRoot $JarPath }
    $script:JarPath = [System.IO.Path]::GetFullPath($JarPath)
    if (-not $EvidenceRoot) { $EvidenceRoot = Join-Path $script:RepoRoot '.codex-run\acceptance\from-zero' }
    elseif (-not [System.IO.Path]::IsPathRooted($EvidenceRoot)) { $EvidenceRoot = Join-Path $script:RepoRoot $EvidenceRoot }
    $script:EvidenceRoot = [System.IO.Path]::GetFullPath($EvidenceRoot)

    if (-not (Test-Path -LiteralPath $script:JarPath -PathType Leaf)) { throw "Backend jar not found: $($script:JarPath) (this script never builds; build the jar separately or pass -JarPath)." }
    if (Test-PortListening $Port) { throw "Port $Port is already listening; refusing to start the temporary instance. Free the port or pass another -Port." }

    $script:Timestamp = Get-Date -Format 'yyyyMMdd-HHmmss'
    $script:Marker = 'TEST-ZERO-' + $script:Timestamp + '-' + ([guid]::NewGuid().ToString('N').Substring(0, 4)).ToUpperInvariant()

    # ---- 2. run directory ---------------------------------------------------
    if (-not (Test-Path -LiteralPath $script:EvidenceRoot)) { [void](New-Item -ItemType Directory -Path $script:EvidenceRoot -Force) }
    $runName = 'run-' + $script:Timestamp
    $candidate = Join-Path $script:EvidenceRoot $runName
    $n = 2
    while (Test-Path -LiteralPath $candidate) { $candidate = Join-Path $script:EvidenceRoot ($runName + '-' + $n); $n++ }
    $script:RunDir = $candidate
    [void](New-Item -ItemType Directory -Path $script:RunDir -Force)
    $script:SqlLogDir = Join-Path $script:RunDir 'logs\sql'
    [void](New-Item -ItemType Directory -Path $script:SqlLogDir -Force)
    [void](New-Item -ItemType Directory -Path (Join-Path $script:RunDir 'upload') -Force)
    $script:StdoutPath = Join-Path $script:RunDir 'logs\backend-console.out.log'
    $script:StderrPath = Join-Path $script:RunDir 'logs\backend-console.err.log'
    $script:RunStartedAt = Get-Date
    $script:RunId = $runName
    $script:Evidence['runId'] = $runName
    $script:Evidence['environment'] = [ordered]@{
        computerName = $env:COMPUTERNAME
        userName = $env:USERNAME
        powershellVersion = $PSVersionTable.PSVersion.ToString()
        os = [System.Environment]::OSVersion.VersionString
        repoRoot = $script:RepoRoot
        jarPath = $script:JarPath
        jarSha256 = (Get-FileHash -LiteralPath $script:JarPath -Algorithm SHA256).Hash
        jarLastWriteTime = (Get-Item -LiteralPath $script:JarPath).LastWriteTime.ToString('o')
        jarBytes = (Get-Item -LiteralPath $script:JarPath).Length
    }

    Write-Host '============================================================'
    Write-Host ' OpenLIMS from-zero acceptance'
    Write-Host ("  run dir : {0}" -f $script:RunDir)
    Write-Host ("  db      : {0}   port: {1}" -f $script:DbName, $script:ListenPort)
    Write-Host ("  keep db : {0}   keep running: {1}" -f $script:KeepDb, $script:KeepRun)
    Write-Host '============================================================'

    # ---- 3. phases ----------------------------------------------------------
    try {
        Invoke-Phase 'preflight' {
            $script:MySqlExe = Find-MySqlClient
            if (-not $script:MySqlExe) { throw 'mysql.exe not found on PATH or common install dirs.' }
            $javaExe = Find-JavaExe
            if (-not $javaExe) { throw 'java.exe not found (set JAVA_HOME or PATH; expected D:\JDK24).' }
            $script:JavaExe = $javaExe
            $verOut = Join-Path $script:RunDir 'logs\java-version.txt'
            $verErr = Join-Path $script:RunDir 'logs\java-version.err.txt'
            $vp = Start-Process -FilePath $javaExe -ArgumentList '-version' -WindowStyle Hidden -PassThru -Wait -RedirectStandardOutput $verOut -RedirectStandardError $verErr
            $verText = ''
            if (Test-Path -LiteralPath $verOut) { $verText += [System.IO.File]::ReadAllText($verOut, [System.Text.Encoding]::UTF8) }
            if (Test-Path -LiteralPath $verErr) { $verText += [System.IO.File]::ReadAllText($verErr, [System.Text.Encoding]::UTF8) }
            $firstVerLine = (@($verText -split "`r?`n" | Where-Object { $_.Trim() } ) | Select-Object -First 1)
            $script:Evidence['environment']['javaExe'] = $javaExe
            $script:Evidence['environment']['javaVersion'] = (Shorten $firstVerLine 160)
            $script:Evidence['environment']['mysqlExe'] = $script:MySqlExe

            $cfg = Read-PrivateDbConfig -Path (Join-Path $script:RepoRoot 'config\openlims-private.yml')
            $script:DbUser = $cfg['Username']
            $script:DbPass = $cfg['Password']
            $script:MainDbName = $cfg['MainDb']
            $cfg = $null
            if ($script:DbName -eq $script:MainDbName) { throw "Refusing to target the main database ($($script:MainDbName))." }
            if ($script:MainDbName -notmatch '^[A-Za-z0-9_]+$') { throw 'Unexpected main DB name characters.' }
            if ($script:MainDbName -match '^openlims_from_zero_acceptance') { throw "Main DB name '$($script:MainDbName)' looks like an acceptance DB; refusing to proceed." }
            $script:Evidence['environment']['mainDatabaseName'] = $script:MainDbName
            $script:Evidence['environment']['dbCredentialsSource'] = 'config/openlims-private.yml (openlims.database; parsed at runtime, never recorded)'

            # read-only main DB baseline
            $script:MainBefore = Get-MainSnapshot -Prefix 'main-before'

            # expected Flyway versions from migration files
            $migDir = Join-Path $script:RepoRoot 'ruoyi-openlims\src\main\resources\db\migration'
            if (-not (Test-Path -LiteralPath $migDir)) { throw "Migration directory not found: ruoyi-openlims/src/main/resources/db/migration" }
            $expectedVersions = New-Object System.Collections.ArrayList
            foreach ($f in (Get-ChildItem -LiteralPath $migDir -Filter 'V*__*.sql' -File)) {
                if ($f.Name -match '^V(\d+(?:_\d+)*)__') { [void]$expectedVersions.Add(($Matches[1] -replace '_', '.')) }
            }
            $script:ExpectedVersions = @($expectedVersions | Sort-Object)
            if ($script:ExpectedVersions.Count -lt 1) { throw 'No Flyway migration files found.' }

            # resolve logback/profile args now that run dir exists
            $repoPrefix = $script:RepoRoot.TrimEnd('\') + '\'
            if ($script:RunDir.StartsWith($repoPrefix, [System.StringComparison]::OrdinalIgnoreCase)) {
                $rel = './' + ($script:RunDir.Substring($repoPrefix.Length).Replace('\', '/'))
                $script:ProfileDirArg = $rel
                $script:LogbackArg = 'file:' + $rel + '/logback-console.xml'
            } else {
                $absFwd = $script:RunDir.Replace('\', '/')
                $script:ProfileDirArg = $absFwd
                $script:LogbackArg = 'file:///' + $absFwd + '/logback-console.xml'
            }
            $logbackXml = @'
<?xml version="1.0" encoding="UTF-8"?>
<configuration>
  <appender name="CONSOLE" class="ch.qos.logback.core.ConsoleAppender">
    <encoder>
      <pattern>%d{yyyy-MM-dd HH:mm:ss.SSS} [%thread] %-5level %logger{36} - %msg%n</pattern>
      <charset>UTF-8</charset>
    </encoder>
  </appender>
  <root level="INFO">
    <appender-ref ref="CONSOLE" />
  </root>
</configuration>
'@
            Write-Utf8Text -Path (Join-Path $script:RunDir 'logback-console.xml') -Text ($logbackXml + "`n")

            $script:JdbcUrl = "jdbc:mysql://127.0.0.1:3306/$($script:DbName)?useUnicode=true&characterEncoding=utf8&zeroDateTimeBehavior=convertToNull&useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=Asia/Shanghai"

            $script:HttpClient = New-Object System.Net.Http.HttpClient
            $script:HttpClient.Timeout = [System.TimeSpan]::FromSeconds(60)

            $script:Evidence['preflight'] = [ordered]@{
                mysqlClientFound = $true
                javaFound = $true
                privateConfigFound = $true
                portFreeBefore = $true
                expectedVersionedMigrations = @($script:ExpectedVersions)
                expectedVersionedCount = $script:ExpectedVersions.Count
                expectedFlywayTotalRows = $script:ExpectedVersions.Count + 1
                targetDatabase = $script:DbName
                targetPort = $script:ListenPort
                mainDatabase = $script:MainDbName
                markerName = $script:Marker
            }
            $script:PhaseDetail = "java=$(Shorten $firstVerLine 60); expectedFlyway=$($script:ExpectedVersions.Count + 1) rows; port $($script:ListenPort) free"

            Write-Host ("[preflight] java: {0}" -f (Shorten $firstVerLine 100))
            Write-Host ("[preflight] migrations expected: {0} versioned + 1 baseline = {1} rows" -f $script:ExpectedVersions.Count, ($script:ExpectedVersions.Count + 1))
            Write-Host ("[preflight] main DB baseline: eq={0} cons={1} docs={2} flywayRows={3} maxRank={4}" -f $script:MainBefore.counts.lab_equipments, $script:MainBefore.counts.lab_consumables, $script:MainBefore.counts.ai_kb_documents, $script:MainBefore.flyway.rows, $script:MainBefore.flyway.maxRank)
        }

        Invoke-Phase 'db-reset' {
            $db = $script:DbName
            $ex = Invoke-MySqlChecked -Sql ("SELECT COUNT(*) FROM information_schema.SCHEMATA WHERE SCHEMA_NAME='" + $db + "'") -Tag 'db-exists-before'
            $existedBefore = ($ex.StdOut.Trim() -ne '0')
            $script:DbTouched = $true
            if ($existedBefore) {
                [void](Invoke-MySqlChecked -Sql ("DROP DATABASE IF EXISTS " + $db) -Tag 'db-drop-before-reset')
            }
            $chk = Invoke-MySql -Sql ("SELECT COUNT(*) FROM information_schema.SCHEMATA WHERE SCHEMA_NAME='" + $db + "'") -Tag 'db-exists-after-drop'
            if ($chk.ExitCode -ne 0 -or $chk.StdOut.Trim() -ne '0') { throw "Acceptance database '$db' still exists after DROP (or check failed): $(Shorten ($chk.StdErr + ' ' + $chk.StdOut) 300)" }
            [void](Invoke-MySqlChecked -Sql ("CREATE DATABASE " + $db + " CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci") -Tag 'db-create')
            $info = Invoke-MySqlChecked -Sql ("SELECT CONCAT(DEFAULT_CHARACTER_SET_NAME,'|',DEFAULT_COLLATION_NAME) FROM information_schema.SCHEMATA WHERE SCHEMA_NAME='" + $db + "'") -Tag 'db-charset-check'
            $parts = $info.StdOut.Trim() -split '\|'
            $charset = ''; $collation = ''
            if ($parts.Count -ge 2) { $charset = $parts[0]; $collation = $parts[1] }
            $script:Evidence['databaseReset'] = [ordered]@{
                database = $db
                existedBefore = $existedBefore
                droppedBeforeCreate = $existedBefore
                charset = $charset
                collation = $collation
                resetAt = (Get-Date).ToString('o')
            }
            $script:PhaseDetail = "existedBefore=$existedBefore; charset=$charset; collation=$collation"
            Add-Check 'DB reset: disposable database created with utf8mb4' ($charset -eq 'utf8mb4' -and $collation -eq 'utf8mb4_unicode_ci') "existedBefore=$existedBefore charset=$charset collation=$collation"
            Write-Host ("[db-reset] database '{0}' recreated (existedBefore={1}, {2}/{3})" -f $db, $existedBefore, $charset, $collation)
        }

        Invoke-Phase 'sql-import' {
            $db = $script:DbName
            $imports = @(
                [ordered]@{ tag = 'import-1-ry'; file = 'sql\ry_20261117.sql'; label = 'RuoYi system tables (ry_20261117.sql)' },
                [ordered]@{ tag = 'import-2-quartz'; file = 'sql\quartz.sql'; label = 'Quartz tables (quartz.sql)' },
                [ordered]@{ tag = 'import-3-unified-login'; file = 'sql\upgrade\20261225_openlims_unified_login.sql'; label = 'OpenLIMS unified-login upgrade (roles/accounts)' },
                [ordered]@{ tag = 'import-4-ruoyi-menus'; file = 'sql\upgrade\20261225_openlims_ruoyi_menus.sql'; label = 'OpenLIMS RuoYi menus + role grants' }
            )
            $records = New-Object System.Collections.ArrayList
            foreach ($imp in $imports) {
                $full = Join-Path $script:RepoRoot $imp['file']
                if (-not (Test-Path -LiteralPath $full -PathType Leaf)) { throw ("SQL file missing: " + $imp['file']) }
                $hash = (Get-FileHash -LiteralPath $full -Algorithm SHA256).Hash
                $bytes = (Get-Item -LiteralPath $full).Length
                $res = Invoke-SqlFileImport -Tag $imp['tag'] -FilePath $full
                $ok = ($res.ExitCode -eq 0 -and $res.ErrorLines.Count -eq 0)
                [void]$records.Add([ordered]@{
                    label = $imp['label']
                    file = $imp['file'].Replace('\', '/')
                    sha256 = $hash
                    bytes = $bytes
                    exitCode = $res.ExitCode
                    elapsedMs = $res.ElapsedMs
                    errorLineCount = $res.ErrorLines.Count
                    errors = @($res.ErrorLines)
                    warningCount = $res.WarningCount
                    stdoutTail = $res.StdOutTail
                    ok = $ok
                })
                Add-Check ("SQL import OK: " + $imp['file']) $ok ("exit=$($res.ExitCode); errors=$($res.ErrorLines.Count); warnings=$($res.WarningCount); elapsedMs=$($res.ElapsedMs); sha256=$($hash.Substring(0,12))...")
                if (-not $ok) { throw ("SQL import failed: " + $imp['file'] + " -> " + (Shorten ($res.ErrorLines -join ' | ') 400)) }
                Write-Host ("[sql-import] {0} OK ({1} ms, {2} bytes, sha256 {3}...)" -f $imp['file'], $res.ElapsedMs, $bytes, $hash.Substring(0, 12))
            }
            $script:Evidence['sqlImport'] = [ordered]@{ order = @('sql/ry_20261117.sql', 'sql/quartz.sql', 'sql/upgrade/20261225_openlims_unified_login.sql', 'sql/upgrade/20261225_openlims_ruoyi_menus.sql'); files = @($records); originalFilesModified = $false }
            $script:PhaseDetail = "4 SQL files imported in order, all exit 0, no ERROR lines; originals untouched"
        }

        Invoke-Phase 'captcha-config' {
            $db = $script:DbName
            $u = Invoke-MySqlChecked -Database $db -Sql "UPDATE sys_config SET config_value='false' WHERE config_key='sys.account.captchaEnabled'; SELECT ROW_COUNT();" -Tag 'captcha-disable-update'
            $affected = -1
            $lines = @($u.StdOut -split "`r?`n" | Where-Object { $_.Trim() })
            if ($lines.Count -ge 1) { $affected = [int]$lines[-1] }
            $v = Invoke-MySqlChecked -Database $db -Sql "SELECT CONCAT_WS('|', COUNT(*), COALESCE(MAX(config_value),'')) FROM sys_config WHERE config_key='sys.account.captchaEnabled'" -Tag 'captcha-disable-verify'
            $vp = $v.StdOut.Trim() -split '\|'
            $val = ''; $cnt = 0
            if ($vp.Count -ge 2) { $cnt = [int]$vp[0]; $val = $vp[1] }
            $script:Evidence['captchaOverride'] = [ordered]@{
                table = 'sys_config'; configKey = 'sys.account.captchaEnabled'; configValue = $val; rowsMatching = $cnt; affectedRows = $affected
                note = 'Acceptance DB only; stock SQL file left untouched; only used to allow the RuoYi admin login without a captcha image.'
            }
            $script:PhaseDetail = "sys.account.captchaEnabled=$val; matchedRows=$cnt; affectedRows=$affected"
            Add-Check 'Captcha disabled in acceptance DB only (1 config row, value false)' ($val -eq 'false' -and $cnt -eq 1 -and $affected -eq 1) "value=$val rows=$cnt affected=$affected"
            Write-Host ("[captcha-config] sys.account.captchaEnabled=$val (rows=$cnt, affected=$affected; acceptance DB only)")
        }

        Invoke-Phase 'start-instance' {
            $javaArgs = @(
                '-jar', $script:JarPath,
                '--spring.profiles.active=mysql',
                ('--server.port=' + $script:ListenPort),
                ('--openlims.database.url=' + $script:JdbcUrl),
                ('--ruoyi.profile=' + $script:ProfileDirArg),
                ('--logging.config=' + $script:LogbackArg),
                '--spring.devtools.restart.enabled=false'
            )
            $argLine = ($javaArgs | ForEach-Object { Quote-NativeArg $_ }) -join ' '
            $oldOpenlimsUrl = $env:OPENLIMS_DATABASE_URL
            $oldSpringJson = $env:SPRING_APPLICATION_JSON
            $env:OPENLIMS_DATABASE_URL = $script:JdbcUrl
            $env:SPRING_APPLICATION_JSON = '{"openlims":{"database":{"url":"' + $script:JdbcUrl + '"}}}'
            try {
                $proc = Start-Process -FilePath $script:JavaExe -ArgumentList $argLine -WorkingDirectory $script:RepoRoot -WindowStyle Hidden -PassThru -RedirectStandardOutput $script:StdoutPath -RedirectStandardError $script:StderrPath
            } finally {
                if ($null -eq $oldOpenlimsUrl) { Remove-Item Env:OPENLIMS_DATABASE_URL -ErrorAction SilentlyContinue } else { $env:OPENLIMS_DATABASE_URL = $oldOpenlimsUrl }
                if ($null -eq $oldSpringJson) { Remove-Item Env:SPRING_APPLICATION_JSON -ErrorAction SilentlyContinue } else { $env:SPRING_APPLICATION_JSON = $oldSpringJson }
            }
            $script:JavaProc = $proc
            $script:JavaPid = $proc.Id
            $script:LaunchSw = New-Object System.Diagnostics.Stopwatch
            $script:LaunchSw.Start()
            $script:LaunchStartedAt = Get-Date
            Write-Utf8Text -Path (Join-Path $script:RunDir 'pid.txt') -Text ($script:JavaPid.ToString() + "`n")
            $instance = [ordered]@{
                pid = $script:JavaPid
                port = $script:ListenPort
                database = $script:DbName
                mainDatabase = $script:MainDbName
                startedAt = $script:LaunchStartedAt.ToString('o')
                javaExe = $script:JavaExe
                jarPath = $script:JarPath
                jdbcUrl = $script:JdbcUrl
                workingDirectory = $script:RepoRoot
                profileDirectory = $script:ProfileDirArg
                loggingConfig = $script:LogbackArg
                openlimsDatabaseUrlOverride = @('--openlims.database.url', 'OPENLIMS_DATABASE_URL', 'SPRING_APPLICATION_JSON')
                stdoutLog = $script:StdoutPath
                stderrLog = $script:StderrPath
                markerName = $script:Marker
                note = 'Temporary acceptance instance. Credentials are not present in this file; DB user/password are loaded from config/openlims-private.yml by the backend.'
            }
            Write-Utf8Text -Path (Join-Path $script:RunDir 'instance.json') -Text (($instance | ConvertTo-Json -Depth 8) + "`n")
            $script:Evidence['instance'] = $instance
            $script:PhaseDetail = "pid=$($script:JavaPid); port=$($script:ListenPort); db=$($script:DbName); stdout=logs/backend-console.out.log"
            Write-Host ("[start-instance] started java pid={0} on port {1} against {2}" -f $script:JavaPid, $script:ListenPort, $script:DbName)
        }

        Invoke-Phase 'wait-ready' {
            $apiBase = 'http://127.0.0.1:' + $script:ListenPort
            $sw = New-Object System.Diagnostics.Stopwatch
            $sw.Start()
            $healthUpMs = $null
            $startedLogMs = $null
            $seedReadyMs = $null
            $healthAttempts = 0
            $lastHealthNote = 'not attempted'
            $readyCounts = $null
            $startedLogSeconds = $null
            while ($sw.Elapsed.TotalSeconds -lt $script:StartupTimeoutSec) {
                if ($script:JavaProc.HasExited) {
                    $tail = Read-LogText $script:StdoutPath
                    throw ("Backend process exited early (exit code " + $script:JavaProc.ExitCode + "). stdout tail: " + (Shorten $tail 900))
                }
                $out = Read-LogText $script:StdoutPath
                $err = Read-LogText $script:StderrPath
                $script:LogSample = @{ stdout = $out; stderr = $err }
                if (($out.Length + $err.Length) -gt $script:MaxLogBytes) {
                    throw ("Backend logs grew beyond MaxLogBytes=" + $script:MaxLogBytes + " while waiting; aborting. tail: " + (Shorten $out 600))
                }
                if ($out -match 'APPLICATION FAILED TO START') {
                    throw ("Spring Boot reported APPLICATION FAILED TO START. stdout tail: " + (Shorten $out 1200))
                }
                if ($null -eq $startedLogMs -and $out -match 'Started RuoYiApplication in ([\d.]+) seconds') {
                    $startedLogMs = [Math]::Round($sw.Elapsed.TotalMilliseconds, 0)
                    $startedLogSeconds = [double]$Matches[1]
                }
                if ($null -eq $healthUpMs) {
                    $healthAttempts++
                    $h = Invoke-JsonRequest -Method GET -Url ($apiBase + '/actuator/health') -TimeoutMs 5000
                    if ($h.Ok -and $h.Status -eq 200) {
                        $hStatus = [string](Get-Prop $h.Json 'status')
                        $lastHealthNote = 'HTTP 200 status=' + $hStatus
                        if ($hStatus -eq 'UP') { $healthUpMs = [Math]::Round($sw.Elapsed.TotalMilliseconds, 0) }
                    } else {
                        $lastHealthNote = "ok=$($h.Ok) http=$($h.Status) err=$(Shorten $h.Error 100)"
                    }
                }
                if ($null -ne $healthUpMs -and $null -ne $startedLogMs) {
                    $ready = Get-DbReadinessCounts
                    $readyCounts = $ready
                    if ($null -ne $ready -and $ready.flyway -eq ($script:ExpectedVersions.Count + 1) -and $ready.accounts -ge 3 -and $ready.equipment -ge 8 -and $ready.consumables -ge 8 -and $ready.docs -ge 12 -and $ready.kb -ge 1 -and $ready.skills -ge 3 -and $ready.models -ge 3) {
                        $seedReadyMs = [Math]::Round($sw.Elapsed.TotalMilliseconds, 0)
                        break
                    }
                }
                Start-Sleep -Milliseconds $script:HealthPollIntervalMs
            }
            if ($null -eq $healthUpMs -or $null -eq $seedReadyMs -or $null -eq $startedLogMs) {
                $outNow = Read-LogText $script:StdoutPath
                $countsJson = if ($null -ne $readyCounts) { $readyCounts | ConvertTo-Json -Compress } else { 'null' }
                throw ("Backend did not become ready within " + $script:StartupTimeoutSec + "s (healthUpMs=$healthUpMs; startedLogMs=$startedLogMs; seedReadyMs=$seedReadyMs; healthAttempts=$healthAttempts; lastHealth=$lastHealthNote; counts=$countsJson). stdout tail: " + (Shorten $outNow 1000))
            }
            $sw.Stop()
            $script:LaunchSw.Stop()
            $script:Evidence['timings'] = [ordered]@{
                launchStartedAt = $script:LaunchStartedAt.ToString('o')
                launchToHealthUpMs = $healthUpMs
                launchToStartedLogMs = $startedLogMs
                launchToSeedReadyMs = $seedReadyMs
                launchToReadyMs = $seedReadyMs
                startupTimeoutSec = $script:StartupTimeoutSec
                healthPollIntervalMs = $script:HealthPollIntervalMs
                healthAttempts = $healthAttempts
                lastHealthNote = $lastHealthNote
                startedLogReportedSeconds = $startedLogSeconds
                readyCountsAtBreak = $readyCounts
                note = 'Durations are measured from Start-Process return (launch) to first observation; health is polled every HealthPollIntervalMs.'
            }
            Write-Host ("[wait-ready] health UP after {0} ms ({1} attempts); 'Started RuoYiApplication' logged after {2} ms; seed ready after {3} ms" -f $healthUpMs, $healthAttempts, $startedLogMs, $seedReadyMs)

            # confirm the listening socket belongs to our java PID
            $conns = @(Get-NetTCPConnection -LocalPort $script:ListenPort -State Listen -ErrorAction SilentlyContinue)
            $owners = @($conns | ForEach-Object { [int]$_.OwningProcess } | Sort-Object -Unique)
            $ownerOk = ($owners.Count -ge 1 -and @($owners | Where-Object { $_ -ne $script:JavaPid }).Count -eq 0)
            Add-Check ("Port " + $script:ListenPort + " listener owner is the started java PID") $ownerOk ("owners=" + ($owners -join ',') + "; expected=" + $script:JavaPid)
            $script:Evidence['listener'] = [ordered]@{ port = $script:ListenPort; owners = @($owners); expectedPid = $script:JavaPid; ok = $ownerOk }
            Add-Check 'Health endpoint reported status UP' ($lastHealthNote -eq 'HTTP 200 status=UP') $lastHealthNote
            Add-Check 'Spring log shows RuoYiApplication started' ($null -ne $startedLogSeconds) ("reportedSeconds=" + $startedLogSeconds)
            Add-Check ("Startup completed within " + $script:StartupTimeoutSec + "s") ([bool]($seedReadyMs -lt ($script:StartupTimeoutSec * 1000))) ("seedReadyMs=" + $seedReadyMs)
            $script:PhaseDetail = "healthUpMs=$healthUpMs; startedLogMs=$startedLogMs; seedReadyMs=$seedReadyMs; pid=$($script:JavaPid) owns port"
        }

        Invoke-Phase 'database-assertions' {
            $failBefore = $script:Failures.Count
            $db = $script:DbName
            $apiBase = 'http://127.0.0.1:' + $script:ListenPort

            # --- Flyway history ---
            $fr = Invoke-MySqlChecked -Database $db -Sql "SELECT CONCAT_WS('|', installed_rank, IFNULL(version,''), description, success, installed_on) FROM flyway_schema_history ORDER BY installed_rank" -Tag 'flyway-history'
            $flyRows = New-Object System.Collections.ArrayList
            foreach ($ln in @($fr.StdOut -split "`r?`n" | Where-Object { $_.Trim() })) {
                $p = $ln -split '\|', 5
                if ($p.Count -lt 5) { continue }
                [void]$flyRows.Add([ordered]@{ rank = [int]$p[0]; version = $p[1]; description = $p[2]; success = ($p[3] -eq '1'); installedOn = $p[4] })
            }
            $expectedTotal = $script:ExpectedVersions.Count + 1
            # rank 1 is the Flyway baseline row (version "0"); everything after it is a versioned migration
            $versioned = @($flyRows | Where-Object { $_.rank -ne 1 })
            $appliedVersions = @($versioned | ForEach-Object { $_.version } | Sort-Object)
            $missing = @($script:ExpectedVersions | Where-Object { $appliedVersions -notcontains $_ })
            $unexpected = @($appliedVersions | Where-Object { $script:ExpectedVersions -notcontains $_ })
            $allSuccess = ($flyRows.Count -gt 0 -and @($flyRows | Where-Object { -not $_.success }).Count -eq 0)
            $ranksOk = $true
            for ($i = 0; $i -lt $flyRows.Count; $i++) { if ($flyRows[$i].rank -ne ($i + 1)) { $ranksOk = $false; break } }
            $baselineOk = ($flyRows.Count -ge 1 -and $flyRows[0].rank -eq 1 -and $flyRows[0].version -eq '0' -and $flyRows[0].success)
            $script:Evidence['flyway'] = [ordered]@{
                totalRows = $flyRows.Count
                baselineRow = $(if ($flyRows.Count -ge 1) { $flyRows[0] } else { $null })
                versionedRowCount = $versioned.Count
                appliedVersionedVersions = @($appliedVersions)
                expectedVersionedVersions = @($script:ExpectedVersions)
                missingVersions = @($missing)
                unexpectedVersions = @($unexpected)
                allSuccess = $allSuccess
                ranksContiguous = $ranksOk
                rows = @($flyRows)
            }
            Add-Check ("Flyway history has " + $expectedTotal + " rows (baseline 0 + V1..V25 + V7.x)") ($flyRows.Count -eq $expectedTotal) ("actual=" + $flyRows.Count + "; expected=" + $expectedTotal + "; versioned=" + $versioned.Count)
            Add-Check 'Flyway first row is baseline version 0' $baselineOk $(if ($flyRows.Count -ge 1) { "rank=$($flyRows[0].rank) version=$($flyRows[0].version) description=$($flyRows[0].description) success=$($flyRows[0].success)" } else { 'no rows' })
            Add-Check 'Flyway applied version set matches migration files on disk' ($missing.Count -eq 0 -and $unexpected.Count -eq 0 -and $versioned.Count -eq $script:ExpectedVersions.Count) ("missing=[" + ($missing -join ',') + "] unexpected=[" + ($unexpected -join ',') + "]")
            Add-Check 'Flyway all rows successful and ranks contiguous 1..N' ($allSuccess -and $ranksOk) ("allSuccess=$allSuccess ranksContiguous=$ranksOk")

            # --- menus + grants ---
            $mr = Invoke-MySqlChecked -Database $db -Sql "SELECT CONCAT_WS('|', menu_id, menu_name, parent_id, IFNULL(path,''), IFNULL(component,''), IFNULL(perms,'')) FROM sys_menu WHERE menu_id BETWEEN 2000 AND 2003 ORDER BY menu_id" -Tag 'menus-2000-2003'
            $menus = New-Object System.Collections.ArrayList
            foreach ($ln in @($mr.StdOut -split "`r?`n" | Where-Object { $_.Trim() })) {
                $p = $ln -split '\|', 6
                if ($p.Count -lt 6) { continue }
                [void]$menus.Add([ordered]@{ menuId = [int]$p[0]; title = $p[1]; parentId = [int]$p[2]; path = $p[3]; component = $p[4]; perms = $p[5] })
            }
            $expectedMenus = @(
                [ordered]@{ menuId = 2000; parentId = 0; path = 'openlims'; component = '' },
                [ordered]@{ menuId = 2001; parentId = 2000; path = 'equipment'; component = 'openlims/equipment/index' },
                [ordered]@{ menuId = 2002; parentId = 2000; path = 'assistant'; component = 'openlims/ai/assistant/index' },
                [ordered]@{ menuId = 2003; parentId = 2000; path = 'platform'; component = 'openlims/ai/platform/index' }
            )
            $menuShapeOk = ($menus.Count -eq 4)
            if ($menuShapeOk) {
                for ($i = 0; $i -lt 4; $i++) {
                    $m = $menus[$i]; $e = $expectedMenus[$i]
                    if ($m.menuId -ne $e.menuId -or $m.parentId -ne $e.parentId -or $m.path -ne $e.path -or $m.component -ne $e.component) { $menuShapeOk = $false }
                }
            }
            $noDuplicateTitles = (@($menus | ForEach-Object { $_.title } | Sort-Object -Unique).Count -eq $menus.Count)
            $rm = Invoke-MySqlChecked -Database $db -Sql "SELECT CONCAT_WS('|', role_id, COUNT(*), GROUP_CONCAT(menu_id ORDER BY menu_id)) FROM sys_role_menu WHERE menu_id BETWEEN 2000 AND 2003 GROUP BY role_id ORDER BY role_id" -Tag 'role-menu-grants'
            $grants = [ordered]@{}
            foreach ($ln in @($rm.StdOut -split "`r?`n" | Where-Object { $_.Trim() })) {
                $p = $ln -split '\|', 3
                if ($p.Count -lt 3) { continue }
                $grants[$p[0]] = [ordered]@{ count = [int]$p[1]; menuIds = @($p[2] -split ',' | ForEach-Object { [int]$_ }) }
            }
            $grantsOk = ($grants.Contains('100') -and $grants['100'].count -eq 4 -and $grants.Contains('101') -and $grants['101'].count -eq 4 -and $grants.Contains('102') -and $grants['102'].count -eq 3 -and $grants['102'].menuIds -notcontains 2003)
            $script:Evidence['menus'] = [ordered]@{ rows = @($menus); shapeOk = $menuShapeOk; distinctTitles = $noDuplicateTitles; roleMenuGrants = $grants; grantsOk = $grantsOk }
            Add-Check 'OpenLIMS menu rows 2000-2003 exist with expected parent/path/component' $menuShapeOk ("count=" + $menus.Count + "; rows=" + (($menus | ForEach-Object { "$($_.menuId):$($_.title)[$($_.component)]" }) -join ', '))
            Add-Check 'RuoYi role grants: teacher=4, core=4, member=3 (no platform for member)' $grantsOk ("grants=" + (($grants.Keys | ForEach-Object { "$_=$($grants[$_].count)" }) -join ', '))

            # --- seed counts ---
            $seedSql = "SELECT CONCAT_WS('|', (SELECT COUNT(*) FROM accounts), (SELECT COUNT(*) FROM accounts WHERE username='teacher' AND role='TEACHER'), (SELECT COUNT(*) FROM accounts WHERE username='core' AND role='CORE_STUDENT'), (SELECT COUNT(*) FROM accounts WHERE username='member' AND role='MEMBER'), (SELECT COUNT(*) FROM lab_equipments), (SELECT COUNT(*) FROM lab_consumables), (SELECT COUNT(*) FROM ai_knowledge_bases), (SELECT COUNT(*) FROM ai_kb_documents), (SELECT COUNT(*) FROM ai_kb_documents WHERE enabled=1), (SELECT COUNT(*) FROM ai_kb_segments), (SELECT COUNT(*) FROM ai_skills), (SELECT COUNT(*) FROM ai_model_configs))"
            $sr = Invoke-MySqlChecked -Database $db -Sql $seedSql -Tag 'seed-counts'
            $sp = $sr.StdOut.Trim() -split '\|'
            $seed = [ordered]@{
                accounts = [int]$sp[0]; accountTeacher = [int]$sp[1]; accountCore = [int]$sp[2]; accountMember = [int]$sp[3]
                equipments = [int]$sp[4]; consumables = [int]$sp[5]; knowledgeBases = [int]$sp[6]
                kbDocuments = [int]$sp[7]; kbDocumentsEnabled = [int]$sp[8]; kbSegments = [int]$sp[9]; skills = [int]$sp[10]; models = [int]$sp[11]
            }
            $script:Evidence['seedCounts'] = $seed
            $seedOk = ($seed.accounts -eq 3 -and $seed.accountTeacher -eq 1 -and $seed.accountCore -eq 1 -and $seed.accountMember -eq 1 -and $seed.equipments -eq 8 -and $seed.consumables -eq 8 -and $seed.knowledgeBases -eq 1 -and $seed.kbDocuments -eq 12 -and $seed.kbDocumentsEnabled -eq 12 -and $seed.kbSegments -ge 12 -and $seed.skills -eq 3 -and $seed.models -eq 3)
            Add-Check 'Seed data complete: 3 accounts (teacher/core/member), 8 equipments, 8 consumables, 1 KB, 12 enabled docs, >=12 segments, 3 skills, 3 models' $seedOk ("accounts=$($seed.accounts); equipments=$($seed.equipments); consumables=$($seed.consumables); kb=$($seed.knowledgeBases); docs=$($seed.kbDocuments)/enabled=$($seed.kbDocumentsEnabled); segments=$($seed.kbSegments); skills=$($seed.skills); models=$($seed.models)")
            Add-Check 'Default KB has exactly 12 documents, all enabled' ($seed.kbDocuments -eq 12 -and $seed.kbDocumentsEnabled -eq 12) ("docs=$($seed.kbDocuments); enabled=$($seed.kbDocumentsEnabled)")
            if ($script:Failures.Count -gt $failBefore) { throw ("database assertions failed: " + ($script:Failures.Count - $failBefore) + " check(s)") }
            $script:PhaseDetail = "flyway=$($flyRows.Count) rows (baseline 0 + $($versioned.Count) versioned, all success); menus=4; grants=100:4/101:4/102:3; accounts=3; equipments=8; consumables=8; KB=1; docs=12; segments=$($seed.kbSegments); skills=3; models=3"
        }

        Invoke-Phase 'api-assertions' {
            $failBefore = $script:Failures.Count
            $db = $script:DbName
            $apiBase = 'http://127.0.0.1:' + $script:ListenPort
            $api = [ordered]@{ baseUrl = $apiBase }
            $script:Evidence['api'] = $api

            # --- RuoYi admin login ---
            $loginBody = [ordered]@{ username = $script:RuoYiAdminUser; password = $script:RuoYiAdminPassword; code = ''; uuid = '' }
            $rl = Invoke-JsonRequest -Method POST -Url ($apiBase + '/login') -Body $loginBody -TimeoutMs 20000
            $ruoyiToken = ''
            $rlCode = Get-Prop $rl.Json 'code'
            if ($rl.Ok -and $rl.Status -eq 200 -and $ruoyiToken -eq '') { $ruoyiToken = [string](Get-Prop $rl.Json 'token' '') }
            $loginOk = ($rl.Ok -and $rl.Status -eq 200 -and "$rlCode" -eq '200' -and $ruoyiToken -ne '')
            $api['ruoyiLogin'] = [ordered]@{ endpoint = 'POST /login'; httpStatus = $rl.Status; code = $rlCode; tokenPresent = ($ruoyiToken -ne ''); elapsedMs = $rl.ElapsedMs; ok = $loginOk; msg = (Shorten ([string](Get-Prop $rl.Json 'msg' '')) 120) }
            Add-Check 'RuoYi admin login (public demo admin) returned HTTP 200 + token' $loginOk ("http=$($rl.Status); code=$rlCode; tokenPresent=$($ruoyiToken -ne ''); elapsedMs=$($rl.ElapsedMs)")
            if (-not $loginOk) { throw ("RuoYi login failed: http=$($rl.Status); ok=$($rl.Ok); code=$rlCode; msg=$(Shorten ([string](Get-Prop $rl.Json 'msg' '')) 160); err=$(Shorten ([string]$rl.Error) 160)") }

            # --- exchange RuoYi token for OpenLIMS access token ---
            $ex = Invoke-JsonRequest -Method POST -Url ($apiBase + '/api/v1/auth/ruoyi-exchange') -Token $ruoyiToken -TimeoutMs 20000
            $exData = Get-Prop $ex.Json 'data'
            $accessToken = [string](Get-Prop $exData 'accessToken' '')
            $acct = Get-Prop $exData 'account'
            $acctUser = [string](Get-Prop $acct 'username' '')
            $acctRole = [string](Get-Prop $acct 'role' '')
            # This endpoint returns a bare {"data":{...}} envelope (no top-level code field); accept an absent code,
            # but if a code field is present it must be 200.
            $exCodeRaw = Get-Prop $ex.Json 'code'
            $exCodeOk = ($null -eq $exCodeRaw -or "$exCodeRaw" -eq '200')
            $exCodeShown = if ($null -eq $exCodeRaw) { 'absent' } else { [string]$exCodeRaw }
            $exOk = ($ex.Ok -and $ex.Status -eq 200 -and $exCodeOk -and $accessToken -ne '' -and $acctUser -eq 'teacher' -and $acctRole -eq 'TEACHER')
            $api['ruoyiExchange'] = [ordered]@{ endpoint = 'POST /api/v1/auth/ruoyi-exchange'; httpStatus = $ex.Status; code = $exCodeShown; accessTokenPresent = ($accessToken -ne ''); accountUsername = $acctUser; accountRole = $acctRole; elapsedMs = $ex.ElapsedMs; ok = $exOk }
            Add-Check 'RuoYi admin exchanged for OpenLIMS teacher token (no new admin account, accounts stays 3)' $exOk ("http=$($ex.Status); account=$acctUser/$acctRole; tokenPresent=$($accessToken -ne ''); code=$exCodeShown")
            # Never include the raw exchange/login response in errors or evidence: it carries accessToken.
            if (-not $exOk) { throw ("RuoYi exchange failed: http=$($ex.Status); ok=$($ex.Ok); code=$exCodeShown; account=$acctUser/$acctRole; tokenPresent=$($accessToken -ne ''); msg=$(Shorten ([string](Get-Prop $ex.Json 'msg' '')) 160); err=$(Shorten ([string]$ex.Error) 160)") }
            $authHeaderNote = 'Authorization: Bearer <OpenLIMS access token> (memory only; never recorded)'

            # --- /getRouters ---
            $rr = Invoke-JsonRequest -Method GET -Url ($apiBase + '/getRouters') -Token $ruoyiToken -TimeoutMs 20000
            $routerData = Get-Prop $rr.Json 'data'
            $flat = @()
            if ($null -ne $routerData) { $flat = @(Get-RouterEntries -Nodes $routerData) }
            $titles = @($flat | ForEach-Object { $_.title })
            $dbTitles = @($script:Evidence['menus']['rows'] | ForEach-Object { $_.title })
            $missingTitles = @($dbTitles | Where-Object { $titles -notcontains $_ })
            $openlimsEntries = @($flat | Where-Object { $dbTitles -contains $_.title -or $_.component -like 'openlims/*' } | ForEach-Object { [ordered]@{ title = $_.title; path = $_.path; component = $_.component } })
            $expectedComponents = @('openlims/equipment/index', 'openlims/ai/assistant/index', 'openlims/ai/platform/index')
            $missingComponents = @($expectedComponents | Where-Object { @($flat | ForEach-Object { $_.component }) -notcontains $_ })
            $routerOk = ($rr.Ok -and $rr.Status -eq 200 -and "$(Get-Prop $rr.Json 'code')" -eq '200' -and $flat.Count -gt 0 -and $missingTitles.Count -eq 0 -and $missingComponents.Count -eq 0)
            $api['getRouters'] = [ordered]@{ endpoint = 'GET /getRouters'; httpStatus = $rr.Status; code = (Get-Prop $rr.Json 'code'); routerCount = $flat.Count; openLimsEntries = $openlimsEntries; missingDbMenuTitles = @($missingTitles); missingExpectedComponents = @($missingComponents); ok = $routerOk }
            Add-Check 'GET /getRouters (RuoYi token) exposes all 4 OpenLIMS menu titles + equipment/assistant/platform components' $routerOk ("routers=$($flat.Count); openLims=" + (($openlimsEntries | ForEach-Object { $_.title + ' -> ' + $_.path + ' [' + $_.component + ']' }) -join '; '))

            # --- equipment list ---
            $eq = Invoke-JsonRequest -Method GET -Url ($apiBase + '/api/v1/equipment') -Token $accessToken -TimeoutMs 20000
            $eqData = @(Get-Prop $eq.Json 'data')
            $eqCount = $eqData.Count
            # OpenLIMS /api/v1/** endpoints return a bare {"data": ...} envelope with no top-level "code" field.
            # Accept an absent code; if a code field is ever present it must be 200.
            $eqOk = ($eq.Ok -and $eq.Status -eq 200 -and ($null -eq (Get-Prop $eq.Json 'code') -or "$(Get-Prop $eq.Json 'code')" -eq '200') -and $eqCount -eq 8)
            $api['equipment'] = [ordered]@{ endpoint = 'GET /api/v1/equipment'; httpStatus = $eq.Status; code = 'absent (bare data envelope)'; count = $eqCount; elapsedMs = $eq.ElapsedMs; ok = $eqOk }
            Add-Check 'GET /api/v1/equipment (OpenLIMS token) returns 8 seeded equipments' $eqOk ("http=$($eq.Status); count=$eqCount; elapsedMs=$($eq.ElapsedMs)")
            if (-not $eqOk -and -not $eq.Ok) { $api['equipment']['error'] = (Shorten $eq.Error 150) }

            # --- consumables before ---
            $cs = Invoke-JsonRequest -Method GET -Url ($apiBase + '/api/v1/equipment/consumables') -Token $accessToken -TimeoutMs 20000
            $csData = @(Get-Prop $cs.Json 'data')
            $codesBefore = @($csData | ForEach-Object { [string](Get-Prop $_ 'itemCode' '') })
            $csOk = ($cs.Ok -and $cs.Status -eq 200 -and ($null -eq (Get-Prop $cs.Json 'code') -or "$(Get-Prop $cs.Json 'code')" -eq '200') -and $csData.Count -eq 8)
            $api['consumablesBefore'] = [ordered]@{ endpoint = 'GET /api/v1/equipment/consumables'; httpStatus = $cs.Status; code = 'absent (bare data envelope)'; count = $csData.Count; itemCodes = @($codesBefore); elapsedMs = $cs.ElapsedMs; ok = $csOk }
            Add-Check 'GET /api/v1/equipment/consumables returns 8 seeded consumables before creation' $csOk ("http=$($cs.Status); count=$($csData.Count)")

            # --- AI models (sanitized; no real model calls) ---
            $am = Invoke-JsonRequest -Method GET -Url ($apiBase + '/api/v1/ai/models') -Token $accessToken -TimeoutMs 20000
            $amData = @(Get-Prop $am.Json 'data')
            $sanitizedModels = New-Object System.Collections.ArrayList
            foreach ($m in $amData) {
                $isDef = Get-Prop $m 'isDefault'
                if ($null -eq $isDef) { $isDef = Get-Prop $m 'default' }
                [void]$sanitizedModels.Add([ordered]@{
                    name = [string](Get-Prop $m 'name' '')
                    provider = [string](Get-Prop $m 'provider' '')
                    modelType = [string](Get-Prop $m 'modelType' '')
                    modelName = [string](Get-Prop $m 'modelName' '')
                    baseUrl = [string](Get-Prop $m 'baseUrl' '')
                    enabled = [bool](Get-Prop $m 'enabled' $false)
                    apiKeyConfigured = [bool](Get-Prop $m 'apiKeyConfigured' $false)
                    isDefault = [bool]$isDef
                })
            }
            $amOk = ($am.Ok -and $am.Status -eq 200 -and ($null -eq (Get-Prop $am.Json 'code') -or "$(Get-Prop $am.Json 'code')" -eq '200') -and $sanitizedModels.Count -eq 3)
            $ds = @($sanitizedModels | Where-Object { $_.provider -match '(?i)deepseek' -or $_.modelName -match '(?i)deepseek' -or $_.name -match '(?i)deepseek' })
            $dsRow = $null
            if ($ds.Count -ge 1) { $dsRow = $ds[0] }
            $dsOk = ($null -ne $dsRow -and $dsRow.enabled -and $dsRow.apiKeyConfigured -and $dsRow.isDefault)
            $api['aiModels'] = [ordered]@{
                endpoint = 'GET /api/v1/ai/models'; method = 'GET'; httpStatus = $am.Status; code = 'absent (bare data envelope)'; count = $sanitizedModels.Count
                models = @($sanitizedModels); deepseek = $dsRow; deepseekConfiguredDefaultEnabled = $dsOk; elapsedMs = $am.ElapsedMs; ok = $amOk
                note = 'Sanitized projection only: maskedApiKey / envKeyName deliberately omitted. No chat/stream or /test call was made.'
            }
            Add-Check 'GET /api/v1/ai/models returns 3 models (sanitized projection)' $amOk ("http=$($am.Status); count=$($sanitizedModels.Count)")
            Add-Check 'DeepSeek LLM is enabled + apiKeyConfigured=true + default in fresh instance' $dsOk $(if ($null -ne $dsRow) { "name=$($dsRow.name); provider=$($dsRow.provider); model=$($dsRow.modelName); enabled=$($dsRow.enabled); apiKeyConfigured=$($dsRow.apiKeyConfigured); isDefault=$($dsRow.isDefault)" } else { 'no deepseek model row returned' })

            # --- AI skills + KB (read-only) ---
            $sk = Invoke-JsonRequest -Method GET -Url ($apiBase + '/api/v1/ai/skills') -Token $accessToken -TimeoutMs 20000
            $skData = @(Get-Prop $sk.Json 'data')
            $skNames = @($skData | ForEach-Object { [string](Get-Prop $_ 'displayTitle' (Get-Prop $_ 'skillName' '')) })
            $skOk = ($sk.Ok -and $sk.Status -eq 200 -and ($null -eq (Get-Prop $sk.Json 'code') -or "$(Get-Prop $sk.Json 'code')" -eq '200') -and $skData.Count -eq 3)
            $api['aiSkills'] = [ordered]@{ endpoint = 'GET /api/v1/ai/skills'; httpStatus = $sk.Status; code = 'absent (bare data envelope)'; count = $skData.Count; displayTitles = @($skNames); elapsedMs = $sk.ElapsedMs; ok = $skOk }
            Add-Check 'GET /api/v1/ai/skills returns 3 seeded skills' $skOk ("http=$($sk.Status); count=$($skData.Count); titles=" + ($skNames -join ', '))

            $kb = Invoke-JsonRequest -Method GET -Url ($apiBase + '/api/v1/ai/knowledge-bases') -Token $accessToken -TimeoutMs 20000
            $kbData = @(Get-Prop $kb.Json 'data')
            $kbRows = @($kbData | ForEach-Object { [ordered]@{ name = [string](Get-Prop $_ 'name' ''); documentCount = [int](Get-Prop $_ 'documentCount' 0); enabledDocumentCount = [int](Get-Prop $_ 'enabledDocumentCount' 0); segmentCount = [int](Get-Prop $_ 'segmentCount' 0) } })
            $kbOk = ($kb.Ok -and $kb.Status -eq 200 -and ($null -eq (Get-Prop $kb.Json 'code') -or "$(Get-Prop $kb.Json 'code')" -eq '200') -and $kbRows.Count -eq 1 -and $kbRows[0].documentCount -eq 12 -and $kbRows[0].enabledDocumentCount -eq 12 -and $kbRows[0].segmentCount -ge 12)
            $api['aiKnowledgeBases'] = [ordered]@{ endpoint = 'GET /api/v1/ai/knowledge-bases'; httpStatus = $kb.Status; code = 'absent (bare data envelope)'; count = $kbRows.Count; knowledgeBases = @($kbRows); elapsedMs = $kb.ElapsedMs; ok = $kbOk }
            Add-Check 'GET /api/v1/ai/knowledge-bases returns 1 default KB with 12 docs / 12 enabled / >=12 segments' $kbOk $(if ($kbRows.Count -ge 1) { "name=$($kbRows[0].name); docs=$($kbRows[0].documentCount); enabled=$($kbRows[0].enabledDocumentCount); segments=$($kbRows[0].segmentCount)" } else { 'no KB rows' })

            # --- POST consumable with empty itemCode -> auto code + DB verification ---
            $createBody = [ordered]@{
                itemCode = ''
                name = $script:Marker
                specification = 'from-zero acceptance'
                category = 'acceptance'
                unit = 'piece'
                quantity = 2
                safetyStock = 1
                location = 'acceptance-temp'
                notes = 'Created via POST /api/v1/admin/equipment/consumables by scripts/ruoyi-openlims-acceptance/from-zero.ps1. Lives only in the disposable acceptance DB and is dropped afterwards.'
            }
            $cr = Invoke-JsonRequest -Method POST -Url ($apiBase + '/api/v1/admin/equipment/consumables') -Token $accessToken -Body $createBody -TimeoutMs 20000
            $crData = Get-Prop $cr.Json 'data'
            $generatedCode = [string](Get-Prop $crData 'itemCode' '')
            $createdId = [string](Get-Prop $crData 'id' '')
            $createdName = [string](Get-Prop $crData 'name' '')
            $codeOk = ($generatedCode -match '^CON-\d{8}-[0-9A-F]{6}$')
            $createOk = ($cr.Ok -and ($cr.Status -eq 200 -or $cr.Status -eq 201) -and ($null -eq (Get-Prop $cr.Json 'code') -or "$(Get-Prop $cr.Json 'code')" -eq '200') -and $codeOk -and $createdName -eq $script:Marker)
            $api['consumableCreate'] = [ordered]@{
                endpoint = 'POST /api/v1/admin/equipment/consumables'; httpStatus = $cr.Status; code = 'absent (bare data envelope)'; requestedItemCode = ''; generatedItemCode = $generatedCode
                autoCodeMatchesPattern = $codeOk; name = $createdName; quantity = (Get-Prop $crData 'quantity' $null); safetyStock = (Get-Prop $crData 'safetyStock' $null)
                itemId = $createdId; elapsedMs = $cr.ElapsedMs; ok = $createOk
            }
            Add-Check 'POST consumable with empty itemCode (OpenLIMS teacher token) succeeds and auto-generates CON-yyyyMMdd-XXXXXX code' $createOk ("http=$($cr.Status); code=absent; itemCode=$generatedCode; name=$createdName; elapsedMs=$($cr.ElapsedMs)")
            if (-not $createOk -and $cr.Text) { $api['consumableCreate']['responseSummary'] = (Shorten $cr.Text 300) }

            if ($createOk) {
                $safeMarker = $script:Marker
                $safeCode = $generatedCode
                $row = Invoke-MySqlChecked -Database $db -Sql ("SELECT CONCAT_WS('|', item_code, name, quantity, safety_stock, category, location, unit) FROM lab_consumables WHERE name='" + $safeMarker + "'") -Tag 'verify-created-consumable'
                $rows = @($row.StdOut -split "`r?`n" | Where-Object { $_.Trim() })
                $dbRowOk = $false
                $dbParts = @()
                if ($rows.Count -eq 1) {
                    $dbParts = $rows[0] -split '\|'
                    if ($dbParts.Count -ge 7 -and $dbParts[0] -eq $safeCode -and $dbParts[1] -eq $safeMarker -and $dbParts[2] -eq '2' -and $dbParts[3] -eq '1' -and $dbParts[4] -eq 'acceptance' -and $dbParts[5] -eq 'acceptance-temp' -and $dbParts[6] -eq 'piece') { $dbRowOk = $true }
                }
                Add-Check 'DB lab_consumables: exactly 1 TEST-ZERO row matching API item_code/name/quantity/safetyStock/category/location/unit' $dbRowOk ("rows=$($rows.Count); data=" + ($dbParts -join '|'))
                $logRow = Invoke-MySqlChecked -Database $db -Sql ("SELECT CONCAT_WS('|', log_type, delta_quantity, balance_after, IFNULL(reason,'')) FROM consumable_stock_logs WHERE consumable_id=(SELECT id FROM lab_consumables WHERE item_code='" + $safeCode + "') ORDER BY created_at") -Tag 'verify-stock-log'
                $lrows = @($logRow.StdOut -split "`r?`n" | Where-Object { $_.Trim() })
                $logParts = @()
                $stockOk = $false
                if ($lrows.Count -eq 1) {
                    $logParts = $lrows[0] -split '\|'
                    if ($logParts.Count -ge 3 -and $logParts[0] -eq 'INBOUND' -and $logParts[1] -eq '2' -and $logParts[2] -eq '2') { $stockOk = $true }
                }
                Add-Check 'DB consumable_stock_logs: 1 INBOUND log, delta=+2, balance_after=2 linked by binary consumable_id' $stockOk ("rows=$($lrows.Count); data=" + ($logParts -join '|'))
                $api['consumableDbVerification'] = [ordered]@{
                    lab_consumables = [ordered]@{ rows = $rows.Count; itemCode = $(if ($dbParts.Count -ge 1) { $dbParts[0] } else { '' }); name = $(if ($dbParts.Count -ge 2) { $dbParts[1] } else { '' }); quantity = $(if ($dbParts.Count -ge 3) { $dbParts[2] } else { '' }); safetyStock = $(if ($dbParts.Count -ge 4) { $dbParts[3] } else { '' }); category = $(if ($dbParts.Count -ge 5) { $dbParts[4] } else { '' }); location = $(if ($dbParts.Count -ge 6) { $dbParts[5] } else { '' }); unit = $(if ($dbParts.Count -ge 7) { $dbParts[6] } else { '' }); ok = $dbRowOk }
                    consumable_stock_logs = [ordered]@{ rows = $lrows.Count; logType = $(if ($logParts.Count -ge 1) { $logParts[0] } else { '' }); deltaQuantity = $(if ($logParts.Count -ge 2) { $logParts[1] } else { '' }); balanceAfter = $(if ($logParts.Count -ge 3) { $logParts[2] } else { '' }); reason = $(if ($logParts.Count -ge 4) { $logParts[3] } else { '' }); ok = $stockOk }
                }
            } else {
                Add-Check 'DB lab_consumables verification skipped because API create failed' $false 'create did not succeed'
            }

            # --- consumables after + equipment unchanged ---
            $cs2 = Invoke-JsonRequest -Method GET -Url ($apiBase + '/api/v1/equipment/consumables') -Token $accessToken -TimeoutMs 20000
            $cs2Data = @(Get-Prop $cs2.Json 'data')
            $codesAfter = @($cs2Data | ForEach-Object { [string](Get-Prop $_ 'itemCode' '') })
            $namesAfter = @($cs2Data | ForEach-Object { [string](Get-Prop $_ 'name' '') })
            $cs2Ok = ($cs2.Ok -and $cs2.Status -eq 200 -and $cs2Data.Count -eq 9 -and ($codesAfter -contains $generatedCode) -and ($namesAfter -contains $script:Marker))
            $api['consumablesAfter'] = [ordered]@{ endpoint = 'GET /api/v1/equipment/consumables'; httpStatus = $cs2.Status; count = $cs2Data.Count; containsGeneratedCode = ($codesAfter -contains $generatedCode); containsMarkerName = ($namesAfter -contains $script:Marker); elapsedMs = $cs2.ElapsedMs; ok = $cs2Ok }
            Add-Check 'GET consumables after creation returns 9 rows including generated code + TEST-ZERO marker' $cs2Ok ("count=$($cs2Data.Count); containsCode=$($codesAfter -contains $generatedCode); containsName=$($namesAfter -contains $script:Marker)")
            $eq2 = Invoke-JsonRequest -Method GET -Url ($apiBase + '/api/v1/equipment') -Token $accessToken -TimeoutMs 20000
            $eq2Data = @(Get-Prop $eq2.Json 'data')
            $eq2Ok = ($eq2.Ok -and $eq2.Status -eq 200 -and $eq2Data.Count -eq 8)
            $api['equipmentAfter'] = [ordered]@{ endpoint = 'GET /api/v1/equipment'; httpStatus = $eq2.Status; count = $eq2Data.Count; ok = $eq2Ok }
            Add-Check 'GET equipments after creation is unchanged at 8 (no accidental equipment rows)' $eq2Ok ("count=$($eq2Data.Count)")

            # accounts table must still have exactly 3 rows after exchange
            $ac = Invoke-MySqlChecked -Database $db -Sql "SELECT CONCAT(COUNT(*),'|',SUM(CASE WHEN username='admin' THEN 1 ELSE 0 END)) FROM accounts" -Tag 'accounts-after-exchange'
            $acp = $ac.StdOut.Trim() -split '\|'
            $acOk = ($acp.Count -ge 2 -and $acp[0] -eq '3' -and $acp[1] -eq '0')
            $api['accountsAfterExchange'] = [ordered]@{ rows = $(if ($acp.Count -ge 1) { $acp[0] } else { '' }); rowsNamedAdmin = $(if ($acp.Count -ge 2) { $acp[1] } else { '' }); ok = $acOk }
            Add-Check 'accounts table: still 3 rows and no account named admin (RuoYi admin mapped to teacher)' $acOk ("rows=$($acp -join '|')")

            $api['authHeaderNote'] = $authHeaderNote
            $api['envelopeNote'] = 'Observed: RuoYi endpoints (/login, /getRouters) return {code:200,...}; OpenLIMS /api/v1/** endpoints return a bare {"data": ...} envelope with no top-level code field. Checks accept an absent code and, if a code is ever present, require 200.'
            $api['tokenHandling'] = 'RuoYi token and OpenLIMS access token exist only in script memory (not written to evidence). No request was sent to port 8080.'
            if ($script:Failures.Count -gt $failBefore) { throw ("API assertions failed: " + ($script:Failures.Count - $failBefore) + " check(s)") }
            $script:PhaseDetail = "RuoYi login + exchange OK (teacher/TEACHER); routers expose 4 OpenLIMS menus; equipment=8; consumables 8->9 (auto code $generatedCode); stock log INBOUND +2; models=3 (DeepSeek configured+default+enabled); skills=3; KB docs=12; no real model call"
        }
    } catch {
        if (-not $script:FatalMessage) { $script:FatalMessage = $_.Exception.Message }
    } finally {
        # ---- cleanup: stop own JVM, drop own DB, release handles ---------------
        $cleanupSw = New-Object System.Diagnostics.Stopwatch
        $cleanupSw.Start()
        $cleanupStatus = 'passed'
        $script:PhaseDetail = ''
        $failBeforeCleanup = $script:Failures.Count
        try {
            if (-not $script:KeepRun) {
                $stop = Stop-OwnJava
                $script:Cleanup['java'] = $stop
                $stoppedOk = ([bool]$stop['stopped'] -and [bool]$stop['portFreeAfter'])
                Add-Check 'Cleanup: temporary Java instance stopped (PID + command line verified)' ($stoppedOk) ("pid=$($stop['pid']); attempted=$($stop['attempted']); verifiedByCmdline=$($stop['verifiedByCmdline']); portFree=$($stop['portFreeAfter']); note=$($stop['note'])")
                if (-not $stoppedOk) { throw ("temporary Java instance could not be fully stopped: " + ($stop['note'])) }
            } else {
                $script:Cleanup['java'] = [ordered]@{ kept = $true; pid = $script:JavaPid; port = $script:ListenPort; note = 'Left running by -KeepRunning. Stop manually and delete the disposable DB.' }
                Write-Host ("[cleanup] -KeepRunning: left pid {0} on port {1} running" -f $script:JavaPid, $script:ListenPort)
            }
        } catch {
            $cleanupStatus = 'failed'
            $m = $_.Exception.Message
            if (-not $script:FatalMessage) { $script:FatalMessage = $m }
            if ($script:PhaseDetail) { $script:PhaseDetail += ' | ' + $m } else { $script:PhaseDetail = $m }
        }
        try {
            if (-not $script:KeepDb) {
                $drop = Remove-AcceptanceDatabase
                $script:Cleanup['database'] = $drop
                if ($drop['attempted']) {
                    $dropOk = ([bool]$drop['dropped'] -and $drop['existsAfter'] -eq $false)
                    Add-Check ("Cleanup: disposable database " + $script:DbName + " dropped") $dropOk ("attempted=$($drop['attempted']); dropped=$($drop['dropped']); existsAfter=$($drop['existsAfter']); note=$($drop['note'])")
                    if (-not $dropOk) { throw ("disposable database could not be dropped: " + $drop['note']) }
                } else {
                    $script:Cleanup['database']['note'] = 'database was not touched; nothing to drop'
                }
            } else {
                $script:Cleanup['database'] = [ordered]@{ kept = $true; database = $script:DbName; note = 'Kept by request (-KeepDatabase / -KeepRunning). Drop manually after inspection.' }
                Write-Host ("[cleanup] DB kept by request: {0}" -f $script:DbName)
            }
        } catch {
            $cleanupStatus = 'failed'
            $m = $_.Exception.Message
            if (-not $script:FatalMessage) { $script:FatalMessage = $m }
            if ($script:PhaseDetail) { $script:PhaseDetail += ' | ' + $m } else { $script:PhaseDetail = $m }
        }
        # final log facts while log files are final
        if ($script:JavaPid) {
            try {
                $facts = Get-LogFacts
                $sharedPath = Join-Path $script:SharedLogDir 'sys-info.log'
                $sharedExists = Test-Path -LiteralPath $sharedPath
                $sharedHasPid = $null
                if ($sharedExists) { $sharedText = Read-LogText $sharedPath; $sharedHasPid = $sharedText.Contains('with PID ' + $script:JavaPid) }
                $facts['sharedInfoLog'] = $sharedPath
                $facts['sharedInfoLogExists'] = $sharedExists
                $facts['sharedInfoLogHasOurPid'] = $sharedHasPid
                $script:Evidence['logs'] = $facts
            } catch {
                $cleanupStatus = 'failed'
                if (-not $script:FatalMessage) { $script:FatalMessage = $_.Exception.Message }
            }
        }
        # release our HttpClient
        if ($script:HttpClient) { try { $script:HttpClient.Dispose() } catch { } }
        if ($script:JavaProc) { try { $script:JavaProc.Dispose() } catch { } }
        $cleanupSw.Stop()
        Add-Step -Name 'cleanup' -Status $cleanupStatus -DurationMs $cleanupSw.Elapsed.TotalMilliseconds -Detail $script:PhaseDetail
    }

    # ---- 4. main DB protection (after cleanup) --------------------------------
    try {
        Invoke-Phase 'main-db-protection' {
            if ($null -eq $script:MainBefore) { throw 'Main DB baseline snapshot was not captured (preflight failed); cannot compare.' }
            $after = Get-MainSnapshot -Prefix 'main-after'
            $script:MainAfter = $after
            $before = $script:MainBefore
            $flyUnchanged = ($before.flyway.rows -eq $after.flyway.rows -and $before.flyway.maxRank -eq $after.flyway.maxRank -and $before.flyway.maxInstalledOn -eq $after.flyway.maxInstalledOn)
            $markerInMain = ($after.markerRows -ne 0)
            $main8080 = Test-PortListening 8080
            $mainDbDifferent = ($script:DbName -ne $script:MainDbName)
            $changedCounts = [ordered]@{}
            foreach ($k in @($before.counts.Keys)) {
                if ($before.counts[$k] -ne $after.counts[$k]) { $changedCounts[$k] = [ordered]@{ before = $before.counts[$k]; after = $after.counts[$k] } }
            }
            $script:Evidence['mainDbProtection'] = [ordered]@{
                mainDatabase = $script:MainDbName
                before = $before
                after = $after
                flywayUnchanged = $flyUnchanged
                markerRowsInMainBefore = $before.markerRows
                markerRowsInMainAfter = $after.markerRows
                markerInMain = $markerInMain
                targetDatabaseDiffersFromMain = $mainDbDifferent
                main8080ListeningAfter = $main8080
                otherCountChangesDuringRun = $changedCounts
                note = 'Read-only snapshots. Strict assertions: main Flyway history unchanged, zero TEST-ZERO marker rows in main DB, distinct target DB, main backend still listening on 8080. Other row counts may legitimately change if the main environment is being used concurrently (e.g. real-AI acceptance).'
            }
            Add-Check 'Main DB protection: main Flyway history unchanged (rows/max rank/max installed_on)' $flyUnchanged ("before rows=$($before.flyway.rows) maxRank=$($before.flyway.maxRank) maxInstalledOn=$($before.flyway.maxInstalledOn); after rows=$($after.flyway.rows) maxRank=$($after.flyway.maxRank) maxInstalledOn=$($after.flyway.maxInstalledOn)")
            Add-Check 'Main DB protection: zero TEST-ZERO marker rows in main lab_consumables' (-not $markerInMain) ("before=$($before.markerRows); after=$($after.markerRows); marker=$($script:Marker)")
            Add-Check 'Main DB protection: acceptance database is distinct from main database' $mainDbDifferent ("target=$($script:DbName); main=$($script:MainDbName)")
            Add-Check 'Main environment: backend on port 8080 still listening after cleanup' $main8080 ("listening=$main8080")
            if ($changedCounts.Count -gt 0) {
                Write-Host ("  [info] main DB row-count changes observed during run (not a script failure; likely concurrent main-env acceptance): " + (($changedCounts.Keys | ForEach-Object { "$_=$($changedCounts[$_].before)->$($changedCounts[$_].after)" }) -join ', '))
            }
            $script:PhaseDetail = "mainFlywayUnchanged=$flyUnchanged; markerRowsInMain=$($after.markerRows); main8080Listening=$main8080; changedCounts=$($changedCounts.Count)"
            if ($script:Failures.Count -gt 0) {
                # only throw if new failures came from this phase
                $newFails = @($script:Failures | Where-Object { $_ -like 'Main DB protection:*' -or $_ -like 'Main environment:*' })
                if ($newFails.Count -gt 0) { throw ("main DB protection checks failed: " + ($newFails -join ' ; ')) }
            }
        }
    } catch {
        if (-not $script:FatalMessage) { $script:FatalMessage = $_.Exception.Message }
    }

    # ---- 5. final log assertions (after cleanup, files final) ------------------
    if ($script:Evidence.Contains('logs')) {
        try {
            Invoke-Phase 'log-assertions' {
                $failBefore = $script:Failures.Count
                $facts = $script:Evidence['logs']
                $pidOk = ($facts['pidInLog'] -eq [string]$script:JavaPid)
                $dbOk = ($facts['flywayDatabase'] -eq $script:DbName)
                $profileOk = ($facts['activeProfile'] -eq 'mysql')
                $noErr = ($facts['unexpectedErrorOrFatalLineCount'] -eq 0 -and @($facts['fatalMarkers']).Count -eq 0)
                $logbackOk = ($facts['timestampedLineCount'] -gt 0)
                $sharedOk = ($facts['sharedInfoLogExists'] -eq $false -or $facts['sharedInfoLogHasOurPid'] -eq $false)
                Add-Check 'Log: pattern-formatted lines present (custom logback config honored, no default Spring pattern)' $logbackOk ("timestampedLines=$($facts['timestampedLineCount']); logbackArg=$($script:LogbackArg)")
                Add-Check 'Log: startup PID matches the temporary java PID' $pidOk ("pidInLog=$($facts['pidInLog']); javaPid=$($script:JavaPid)")
                Add-Check 'Log: Flyway connected to the disposable database (not main)' $dbOk ("flywayDatabase=$($facts['flywayDatabase']); expected=$($script:DbName); line=$($facts['flywayDatabaseLine'])")
                Add-Check 'Log: active Spring profile is mysql' $profileOk ("activeProfile=$($facts['activeProfile'])")
                Add-Check 'Log: zero unexpected ERROR/FATAL lines and no fatal markers (known benign RuoYi TokenService signature-mismatch lines counted separately)' $noErr ("unexpected=$($facts['unexpectedErrorOrFatalLineCount']); knownBenignTokenServiceSignature=$($facts['knownBenignTokenServiceSignatureCount']); totalErrorOrFatal=$($facts['errorOrFatalLineCount']); fatalMarkers=[" + (@($facts['fatalMarkers']) -join ',') + "]")
                Add-Check 'Log: shared main log dir E:\home\ruoyi\logs did not receive this instance (no PID marker)' $sharedOk ("exists=$($facts['sharedInfoLogExists']); hasOurPid=$($facts['sharedInfoLogHasOurPid'])")
                $script:PhaseDetail = "timestampedLines=$($facts['timestampedLineCount']); errorOrFatal=$($facts['errorOrFatalLineCount']); unexpected=$($facts['unexpectedErrorOrFatalLineCount']); knownBenignSignature=$($facts['knownBenignTokenServiceSignatureCount']); pidInLog=$($facts['pidInLog']); flywayDatabase=$($facts['flywayDatabase']); startedSeconds=$($facts['startedSeconds']); sharedLogHasOurPid=$($facts['sharedInfoLogHasOurPid'])"
                if ($script:Failures.Count -gt $failBefore) { throw ("log assertions failed: " + ($script:Failures.Count - $failBefore) + " check(s)") }
            }
        } catch {
            if (-not $script:FatalMessage) { $script:FatalMessage = $_.Exception.Message }
        }
    } else {
        Add-Step -Name 'log-assertions' -Status 'skipped' -DurationMs 0 -Detail 'temporary instance never started; no backend logs to inspect'
    }

    # ---- 6. write report.json / summary.txt / checks.tsv ------------------------
    $finishedAt = Get-Date
    $passed = ($script:Failures.Count -eq 0 -and $null -eq $script:FatalMessage)
    $report = [ordered]@{
        runId = $script:RunId
        result = $(if ($passed) { 'PASS' } else { 'FAIL' })
        startedAt = $script:RunStartedAt.ToString('o')
        finishedAt = $finishedAt.ToString('o')
        durationMs = [Math]::Round(($finishedAt - $script:RunStartedAt).TotalMilliseconds, 0)
        host = $env:COMPUTERNAME
        user = $env:USERNAME
        parameters = [ordered]@{
            database = $script:DbName
            port = $script:ListenPort
            keepDatabase = [bool]$script:KeepDb
            keepRunning = [bool]$script:KeepRun
            startupTimeoutSec = $script:StartupTimeoutSec
            healthPollIntervalMs = $script:HealthPollIntervalMs
            maxLogBytes = $script:MaxLogBytes
            jarPath = $script:JarPath
        }
        fatalMessage = $script:FatalMessage
        failures = @($script:Failures)
        steps = @($script:Steps)
        checks = @($script:Checks)
        evidence = $script:Evidence
        logs = [ordered]@{
            runDir = $script:RunDir
            stdout = $script:StdoutPath
            stderr = $script:StderrPath
            sql = $script:SqlLogDir
        }
        instance = [ordered]@{ pid = $script:JavaPid; port = $script:ListenPort; database = $script:DbName; pidFile = (Join-Path $script:RunDir 'pid.txt'); instanceFile = (Join-Path $script:RunDir 'instance.json') }
        cleanup = $script:Cleanup
        secretsPolicy = 'No DB password, API key, JWT/RuoYi token, cookie, or maskedApiKey is written to any evidence file. DB credentials are parsed from config/openlims-private.yml at runtime. Only the public stock RuoYi demo login (admin) is used.'
        howToRepeat = 'powershell.exe -NoProfile -ExecutionPolicy Bypass -File .\scripts\ruoyi-openlims-acceptance\from-zero.ps1'
        realModelNote = 'This script does NOT call any real LLM. Real-model acceptance is separate: node scripts/ruoyi-openlims-acceptance/real-ai-smoke.mjs (requires a running backend, default http://127.0.0.1:8080, and a configured DeepSeek key; see the acceptance README / that script).'
        knownObservations = @(
            ('RuoYi TokenService logs ERROR "JWT signature does not match locally computed signature" once per OpenLIMS-token API request (' + $(if ($script:Evidence.Contains('logs')) { [string]$script:Evidence['logs']['knownBenignTokenServiceSignatureCount'] } else { 'n/a' }) + ' line(s) in this run). Non-fatal: every affected request still returned HTTP 200 with expected data; the script counts these separately and fails on any other ERROR/FATAL. Cause: the RuoYi JWT filter inspects the same Authorization header before OpenLIMS authentication runs. Production code not modified; logged as a log-noise risk to the Lead.')
        )
    }
    $reportPath = Join-Path $script:RunDir 'report.json'
    Write-Utf8Text -Path $reportPath -Text (($report | ConvertTo-Json -Depth 20) + "`n")
    # checks.tsv
    $tsv = New-Object System.Text.StringBuilder
    [void]$tsv.AppendLine("status`tcheck`tdetail")
    foreach ($c in $script:Checks) {
        [void]$tsv.AppendLine((("PASS", "FAIL")[[int](-not $c['ok'])] + "`t" + ($c['name'] -replace "`t", ' ') + "`t" + ($c['detail'] -replace "`t", ' ')))
    }
    Write-Utf8Text -Path (Join-Path $script:RunDir 'checks.tsv') -Text $tsv.ToString()
    # logs/checks-summary.txt
    $logChecks = New-Object System.Text.StringBuilder
    $logChecks.AppendLine(("runId: " + $script:RunId))
    foreach ($c in $script:Checks) { $logChecks.AppendLine((("PASS", "FAIL")[[int](-not $c['ok'])] + "  " + $c['name'] + "  ::  " + ($c['detail'] -replace "`r?`n", ' '))) }
    Write-Utf8Text -Path (Join-Path $script:RunDir 'logs\checks-summary.txt') -Text $logChecks.ToString()

    # summary.txt (plain text, UTF-8)
    $sb = New-Object System.Text.StringBuilder
    $timings = $script:Evidence['timings']
    $flywayEv = $script:Evidence['flyway']
    $seedEv = $script:Evidence['seedCounts']
    $apiEv = $script:Evidence['api']
    [void]$sb.AppendLine('OpenLIMS from-zero acceptance summary')
    [void]$sb.AppendLine('=====================================')
    [void]$sb.AppendLine(("Result            : " + $report['result']))
    [void]$sb.AppendLine(("Run ID            : " + $script:RunId))
    [void]$sb.AppendLine(("Started / ended   : " + $script:RunStartedAt.ToString('yyyy-MM-dd HH:mm:ss') + "  ->  " + $finishedAt.ToString('yyyy-MM-dd HH:mm:ss') + "  (" + $report['durationMs'] + " ms total)"))
    [void]$sb.AppendLine(("Database / port   : " + $script:DbName + " / " + $script:ListenPort))
    [void]$sb.AppendLine(("Jar               : " + $script:JarPath))
    [void]$sb.AppendLine(("Temp instance PID : " + $script:JavaPid))
    [void]$sb.AppendLine('')
    [void]$sb.AppendLine('Startup timings (from launch; polled every ' + $script:HealthPollIntervalMs + ' ms)')
    if ($null -ne $timings) {
        [void]$sb.AppendLine(("  health UP                  : " + $timings['launchToHealthUpMs'] + " ms (" + $timings['healthAttempts'] + " attempts; " + $timings['lastHealthNote'] + ")"))
        [void]$sb.AppendLine(("  'Started RuoYiApplication' : " + $timings['launchToStartedLogMs'] + " ms (log reports " + $timings['startedLogReportedSeconds'] + " s)"))
        [void]$sb.AppendLine(("  health + seed data ready   : " + $timings['launchToSeedReadyMs'] + " ms"))
    }
    [void]$sb.AppendLine('')
    [void]$sb.AppendLine('Flyway (acceptance DB)')
    if ($null -ne $flywayEv) {
        [void]$sb.AppendLine(("  rows total        : " + $flywayEv['totalRows'] + "  (baseline row + " + $flywayEv['versionedRowCount'] + " versioned)"))
        [void]$sb.AppendLine(("  baseline row      : " + $(if ($null -ne $flywayEv['baselineRow']) { "rank=$($flywayEv['baselineRow']['rank']) version=$($flywayEv['baselineRow']['version']) success=$($flywayEv['baselineRow']['success'])" } else { 'n/a' })))
        [void]$sb.AppendLine(("  versioned applied : " + (@($flywayEv['appliedVersionedVersions']) -join ', ')))
        [void]$sb.AppendLine(("  missing/unexpected: " + (@($flywayEv['missingVersions']) -join ',') + " / " + (@($flywayEv['unexpectedVersions']) -join ',')))
        [void]$sb.AppendLine(("  all success       : " + $flywayEv['allSuccess'] + " ; ranks contiguous: " + $flywayEv['ranksContiguous']))
    }
    [void]$sb.AppendLine('')
    [void]$sb.AppendLine('Seed counts (fresh acceptance DB)')
    if ($null -ne $seedEv) {
        [void]$sb.AppendLine(("  accounts=" + $seedEv['accounts'] + " (teacher=" + $seedEv['accountTeacher'] + ", core=" + $seedEv['accountCore'] + ", member=" + $seedEv['accountMember'] + ")  equipments=" + $seedEv['equipments'] + "  consumables=" + $seedEv['consumables']))
        [void]$sb.AppendLine(("  knowledgeBases=" + $seedEv['knowledgeBases'] + "  kbDocuments=" + $seedEv['kbDocuments'] + " (enabled=" + $seedEv['kbDocumentsEnabled'] + ")  kbSegments=" + $seedEv['kbSegments'] + "  skills=" + $seedEv['skills'] + "  models=" + $seedEv['models']))
    }
    [void]$sb.AppendLine('')
    [void]$sb.AppendLine('API verification (HTTP against ' + ('http://127.0.0.1:' + $script:ListenPort) + ' only; no real model call)')
    if ($null -ne $apiEv) {
        if ($apiEv.Contains('ruoyiLogin')) { [void]$sb.AppendLine(("  POST /login                        -> HTTP " + $apiEv['ruoyiLogin']['httpStatus'] + ", code=" + $apiEv['ruoyiLogin']['code'] + ", tokenPresent=" + $apiEv['ruoyiLogin']['tokenPresent'])) }
        if ($apiEv.Contains('ruoyiExchange')) { [void]$sb.AppendLine(("  POST /api/v1/auth/ruoyi-exchange   -> HTTP " + $apiEv['ruoyiExchange']['httpStatus'] + ", account=" + $apiEv['ruoyiExchange']['accountUsername'] + "/" + $apiEv['ruoyiExchange']['accountRole'] + ", accessTokenPresent=" + $apiEv['ruoyiExchange']['accessTokenPresent'])) }
        if ($apiEv.Contains('getRouters')) {
            [void]$sb.AppendLine(("  GET  /getRouters                   -> HTTP " + $apiEv['getRouters']['httpStatus'] + ", routers=" + $apiEv['getRouters']['routerCount']))
            foreach ($e in @($apiEv['getRouters']['openLimsEntries'])) { [void]$sb.AppendLine(("       - " + $e['title'] + "  path=" + $e['path'] + "  component=" + $e['component'])) }
        }
        if ($apiEv.Contains('equipment')) { [void]$sb.AppendLine(("  GET  /api/v1/equipment             -> " + $apiEv['equipment']['count'] + " rows")) }
        if ($apiEv.Contains('consumablesBefore')) { [void]$sb.AppendLine(("  GET  /api/v1/equipment/consumables -> " + $apiEv['consumablesBefore']['count'] + " rows before creation")) }
        if ($apiEv.Contains('consumableCreate')) {
            $cc = $apiEv['consumableCreate']
            [void]$sb.AppendLine(("  POST /api/v1/admin/equipment/consumables -> HTTP " + $cc['httpStatus'] + ", auto itemCode=" + $cc['generatedItemCode'] + ", name=" + $cc['name']))
        }
        if ($apiEv.Contains('consumableDbVerification')) {
            $cv = $apiEv['consumableDbVerification']
            [void]$sb.AppendLine(("       DB lab_consumables      : 1 row, " + $cv['lab_consumables']['itemCode'] + " qty=" + $cv['lab_consumables']['quantity'] + " safetyStock=" + $cv['lab_consumables']['safetyStock'] + " category=" + $cv['lab_consumables']['category'] + " location=" + $cv['lab_consumables']['location']))
            [void]$sb.AppendLine(("       DB consumable_stock_logs: 1 row, " + $cv['consumable_stock_logs']['logType'] + " delta=" + $cv['consumable_stock_logs']['deltaQuantity'] + " balance=" + $cv['consumable_stock_logs']['balanceAfter'] + " reason=" + $cv['consumable_stock_logs']['reason']))
        }
        if ($apiEv.Contains('consumablesAfter')) { [void]$sb.AppendLine(("  GET  /api/v1/equipment/consumables -> " + $apiEv['consumablesAfter']['count'] + " rows after creation (contains generated code=" + $apiEv['consumablesAfter']['containsGeneratedCode'] + ")")) }
        if ($apiEv.Contains('aiModels')) {
            [void]$sb.AppendLine(("  GET  /api/v1/ai/models             -> " + $apiEv['aiModels']['count'] + " models; DeepSeek configured/default/enabled=" + $apiEv['aiModels']['deepseekConfiguredDefaultEnabled']))
            if ($null -ne $apiEv['aiModels']['deepseek']) { $d = $apiEv['aiModels']['deepseek']; [void]$sb.AppendLine(("       DeepSeek: name=" + $d['name'] + " provider=" + $d['provider'] + " model=" + $d['modelName'] + " enabled=" + $d['enabled'] + " apiKeyConfigured=" + $d['apiKeyConfigured'] + " isDefault=" + $d['isDefault'])) }
        }
        if ($apiEv.Contains('aiSkills')) { [void]$sb.AppendLine(("  GET  /api/v1/ai/skills             -> " + $apiEv['aiSkills']['count'] + " skills: " + (@($apiEv['aiSkills']['displayTitles']) -join ', '))) }
        if ($apiEv.Contains('aiKnowledgeBases')) { [void]$sb.AppendLine(("  GET  /api/v1/ai/knowledge-bases    -> " + $apiEv['aiKnowledgeBases']['count'] + " KB; docs=" + $apiEv['aiKnowledgeBases']['knowledgeBases'][0]['documentCount'] + " enabled=" + $apiEv['aiKnowledgeBases']['knowledgeBases'][0]['enabledDocumentCount'] + " segments=" + $apiEv['aiKnowledgeBases']['knowledgeBases'][0]['segmentCount'])) }
    }
    [void]$sb.AppendLine('')
    $mb = $script:Evidence['mainDbProtection']
    if ($null -ne $mb) {
        [void]$sb.AppendLine('Main DB protection (read-only snapshots)')
        [void]$sb.AppendLine(("  main database         : " + $mb['mainDatabase']))
        [void]$sb.AppendLine(("  flyway unchanged      : " + $mb['flywayUnchanged'] + " (before rows=" + $mb['before'].flyway.rows + " maxRank=" + $mb['before'].flyway.maxRank + "; after rows=" + $mb['after'].flyway.rows + " maxRank=" + $mb['after'].flyway.maxRank + ")"))
        [void]$sb.AppendLine(("  TEST-ZERO rows in main: before=" + $mb['markerRowsInMainBefore'] + " after=" + $mb['markerRowsInMainAfter']))
        [void]$sb.AppendLine(("  main 8080 listening   : " + $mb['main8080ListeningAfter']))
        if ($mb['otherCountChangesDuringRun'].Count -gt 0) { [void]$sb.AppendLine(("  concurrent main-env row-count changes (informational): " + (($mb['otherCountChangesDuringRun'].Keys | ForEach-Object { "$_=$($mb['otherCountChangesDuringRun'][$_]['before'])->$($mb['otherCountChangesDuringRun'][$_]['after'])" }) -join ', '))) }
        [void]$sb.AppendLine('')
    }
    [void]$sb.AppendLine('Cleanup')
    if ($script:Cleanup.Contains('java')) { $cj = $script:Cleanup['java']; [void]$sb.AppendLine(("  java : kept=" + [bool]($cj.Contains('kept') -and $cj['kept']) + " stopped=" + $cj['stopped'] + " portFreeAfter=" + $cj['portFreeAfter'] + " note=" + $cj['note'])) }
    if ($script:Cleanup.Contains('database')) { $cd = $script:Cleanup['database']; [void]$sb.AppendLine(("  db   : kept=" + [bool]($cd.Contains('kept') -and $cd['kept']) + " dropped=" + $cd['dropped'] + " existsAfter=" + $cd['existsAfter'] + " note=" + $cd['note'])) }
    [void]$sb.AppendLine('')
    [void]$sb.AppendLine('Logs / evidence')
    [void]$sb.AppendLine(("  run dir            : " + $script:RunDir))
    [void]$sb.AppendLine(("  backend stdout     : " + $script:StdoutPath))
    [void]$sb.AppendLine(("  backend stderr     : " + $script:StderrPath))
    [void]$sb.AppendLine(("  per-command SQL    : " + $script:SqlLogDir))
    if ($script:Evidence.Contains('logs')) {
        $lf = $script:Evidence['logs']
        [void]$sb.AppendLine(("  log facts          : timestampedLines=" + $lf['timestampedLineCount'] + " errorOrFatalLines=" + $lf['errorOrFatalLineCount'] + " (unexpected=" + $lf['unexpectedErrorOrFatalLineCount'] + ", knownBenignTokenServiceSignature=" + $lf['knownBenignTokenServiceSignatureCount'] + ") pidInLog=" + $lf['pidInLog'] + " flywayDb=" + $lf['flywayDatabase'] + " sharedLogHasOurPid=" + $lf['sharedInfoLogHasOurPid']))
    }
    [void]$sb.AppendLine('')
    $obsList = @()
    if ($script:Evidence.Contains('logs') -and $script:Evidence['logs']['knownBenignTokenServiceSignatureCount'] -gt 0) {
        $obsList += ("RuoYi TokenService ERROR 'JWT signature does not match locally computed signature' x " + $script:Evidence['logs']['knownBenignTokenServiceSignatureCount'] + " (one per OpenLIMS-token API call). Non-fatal: those calls returned HTTP 200 with expected data; NOT counted as failures. Cause: RuoYi JWT filter also inspects the Authorization header before OpenLIMS auth.")
    }
    if ($obsList.Count -gt 0) {
        [void]$sb.AppendLine('Known observations (non-failing)')
        foreach ($o in $obsList) { [void]$sb.AppendLine(("  - " + $o)) }
        [void]$sb.AppendLine('')
    }
    [void]$sb.AppendLine('Steps')
    foreach ($s in $script:Steps) { [void]$sb.AppendLine(("  [{0}] {1} ({2} ms) {3}" -f $s['status'].ToUpperInvariant(), $s['name'], $s['durationMs'], $s['detail'])) }
    [void]$sb.AppendLine('')
    [void]$sb.AppendLine('Checks')
    foreach ($c in $script:Checks) { [void]$sb.AppendLine(("  [{0}] {1} :: {2}" -f $(if ($c['ok']) { 'PASS' } else { 'FAIL' }), $c['name'], ($c['detail'] -replace "`r?`n", ' '))) }
    if ($script:Failures.Count -gt 0) {
        [void]$sb.AppendLine('')
        [void]$sb.AppendLine('Failures')
        foreach ($f in $script:Failures) { [void]$sb.AppendLine(("  - " + $f)) }
    }
    if ($script:FatalMessage) {
        [void]$sb.AppendLine('')
        [void]$sb.AppendLine(("FATAL: " + $script:FatalMessage))
    }
    [void]$sb.AppendLine('')
    [void]$sb.AppendLine(("Result: " + $report['result'] + "   (exit code " + $(if ($passed) { 0 } else { 1 }) + ")"))
    $summaryPath = Join-Path $script:RunDir 'summary.txt'
    Write-Utf8Text -Path $summaryPath -Text $sb.ToString()

    # console summary
    Write-Host ''
    Write-Host '============================================================'
    Write-Host (" RESULT: {0}   (checks: {1} passed, {2} failed)" -f $report['result'], @($script:Checks | Where-Object { $_['ok'] }).Count, @($script:Checks | Where-Object { -not $_['ok'] }).Count)
    if ($null -ne $timings) {
        Write-Host (" Startup: healthUP={0}ms  startedLog={1}ms  seedReady={2}ms" -f $timings['launchToHealthUpMs'], $timings['launchToStartedLogMs'], $timings['launchToSeedReadyMs'])
    }
    Write-Host (" Evidence: {0}" -f $script:RunDir)
    Write-Host (" Summary : {0}" -f $summaryPath)
    Write-Host '============================================================'
    if ($script:Failures.Count -gt 0) {
        Write-Host 'Failures:'
        foreach ($f in $script:Failures) { Write-Host ("  - " + (Shorten $f 400)) }
    }
    if ($script:FatalMessage) { Write-Host ("FATAL: " + $script:FatalMessage) }
    $exitCode = $(if ($passed) { 0 } else { 1 })
} catch {
    Write-Host ("[FATAL] " + $_.Exception.Message)
    $exitCode = 2
}
exit $exitCode
