#requires -Version 7.3
# Native Windows T09, from a clean checkout after the uber task.
$ErrorActionPreference = 'Stop'
$PSNativeCommandArgumentPassing = 'Standard'
$PSNativeCommandUseErrorActionPreference = $false
$priorOptions = $env:JAVA_TOOL_OPTIONS
$priorDirectory = Get-Location
$repo = (Resolve-Path -LiteralPath (Join-Path $PSScriptRoot '..')).Path
$base = [System.IO.Path]::Combine($repo, '.tools', 'tmp')
$leaf = "install-$([guid]::NewGuid().ToString('N'))"
$scratch = Join-Path $base $leaf
$testHome = Join-Path $scratch 'private home'
$install = Join-Path $testHome '.agent-toolkit'
$project = Join-Path $scratch 'project & 中'
$junction = Join-Path $project 'boundary'
$outside = Join-Path $scratch 'outside'
$launcher = Join-Path $install 'bin/toolkit.ps1'
# Resolve the same executable a direct invocation would use, even with multiple JDKs on PATH.
$pwsh = Get-Command pwsh -CommandType Application | Select-Object -First 1 -ExpandProperty Source
$java = Get-Command java -CommandType Application | Select-Object -First 1 -ExpandProperty Source

function Read-ToolkitProcess([string]$Executable, [string[]]$Arguments, [int]$Expected, [bool]$NoGit = $false) {
    $request = [System.Diagnostics.ProcessStartInfo]::new()
    $request.FileName = $Executable
    $request.WorkingDirectory = $project
    $request.UseShellExecute = $false
    $request.RedirectStandardOutput = $true
    if ($NoGit) { $request.Environment['PATH'] = $scratch }
    foreach ($value in $Arguments) { $request.ArgumentList.Add($value) }
    $process = [System.Diagnostics.Process]::Start($request)
    $stream = [System.IO.MemoryStream]::new()
    try {
        $process.StandardOutput.BaseStream.CopyTo($stream)
        $process.WaitForExit()
        if ($process.ExitCode -ne $Expected) {
            throw "$Executable exited $($process.ExitCode), expected $Expected for $Arguments"
        }
        $bytes = $stream.ToArray()
        $text = [System.Text.UTF8Encoding]::new($false, $true).GetString($bytes)
        if ($text -cnotmatch '\A[^\r\n]+\n\z') { throw 'Expected a single JSON object with one LF.' }
        if (($text | ConvertFrom-Json).schema -ne 1) { throw 'Unexpected result schema.' }
        return $text
    } finally {
        $stream.Dispose()
        $process.Dispose()
    }
}

function Compare-ToolkitResult([int]$Expected, [string[]]$Arguments) {
    $scriptText = Read-ToolkitProcess $pwsh (@('-NoProfile', '-File', $launcher) + $Arguments) $Expected
    # Java's Windows launcher may narrow arguments to the local code page.
    # Only the direct JAR side needs an explicit transport for CJK input.
    $jarArguments = @('-jar', $jar) + $Arguments
    if ($Arguments -match '[\u4e00-\u9fff]') {
        $encoded = @(foreach ($argument in $Arguments) {
            [Convert]::ToBase64String([Text.Encoding]::UTF8.GetBytes($argument))
        })
        $jarArguments = @('-Dagent.toolkit.argv64=true', '-jar', $jar) + $encoded
    }
    $jarText = Read-ToolkitProcess $java $jarArguments $Expected
    if (-not [string]::Equals($scriptText, $jarText, [StringComparison]::Ordinal)) {
        throw "Different JSON from launcher and JAR for $Arguments"
    }
    Write-Host "Matching UTF-8 output for exit $Expected and arguments $Arguments"
    return $scriptText
}

try {
    Set-Location -LiteralPath $repo
    foreach ($path in @($testHome, $project, $outside)) {
        [void][System.IO.Directory]::CreateDirectory($path)
    }
    $revision = (git rev-parse --verify HEAD).Trim()
    $jar = Join-Path $install "releases/$revision/toolkit.jar"
    $env:JAVA_TOOL_OPTIONS = "$priorOptions -Duser.home=`"$testHome`""
    $preview = clojure -Srepro -T:install run | Out-String
    if ($LASTEXITCODE -ne 0 -or $preview -notmatch 'Plan ID ([a-f0-9]{64})') { throw 'No install preview.' }
    $plan = $Matches[1]
    if (($preview -split '\r?\n') -cnotcontains "Installation root $install" -or (Test-Path -LiteralPath $install)) {
        throw 'Installation must preview only in the isolated user home.'
    }
    clojure -Srepro -T:install run :apply true :approve ('"' + $plan + '"')
    if ($LASTEXITCODE -ne 0) { throw 'Installation failed.' }
    $again = clojure -Srepro -T:install run | Out-String
    if ($LASTEXITCODE -ne 0 -or -not $again.Contains('No changes.')) { throw 'Second install would change files.' }

    $sidType = [System.Security.Principal.SecurityIdentifier]
    $owner = (Get-Acl -LiteralPath $testHome).GetOwner($sidType)
    $managed = @($install) + @(Get-ChildItem -LiteralPath $install -Recurse -Force | ForEach-Object FullName)
    foreach ($item in $managed) {
        $acl = Get-Acl -LiteralPath $item
        $grants = @($acl.GetAccessRules($true, $true, $sidType) | Where-Object { $_.AccessControlType -eq 'Allow' })
        if ($acl.GetOwner($sidType) -ne $owner -or $grants.Count -eq 0 -or
            ($grants | Where-Object { $_.IdentityReference -ne $owner })) {
            throw "Expected an owner-only ACL for $item"
        }
    }

    Set-Location -LiteralPath $project
    git init -q
    if ($LASTEXITCODE -ne 0) { throw 'Fixture setup failed.' }
    [System.IO.File]::WriteAllText((Join-Path $project '--Café & 50% guide.md'), "# Café`n")
    $unicodeName = '--Café & 中文 % guide.md'
    [System.IO.File]::WriteAllText((Join-Path $project $unicodeName), "[wrong](absent.md)`n")
    [System.IO.File]::WriteAllText((Join-Path $project 'broken.md'), "[wrong](missing.md)`n")
    [System.IO.File]::WriteAllBytes((Join-Path $project 'invalid.md'), [byte[]]@(255))
    [void](Compare-ToolkitResult 0 @('check-links','--json','--','--Café & 50% guide.md'))
    $unicode = Compare-ToolkitResult 1 @('check-links','--json','--',$unicodeName) | ConvertFrom-Json
    if ($unicode.data.findings[0].code -ne 'LINK_MISSING' -or
        -not [string]::Equals($unicode.data.findings[0].path, $unicodeName, [StringComparison]::Ordinal)) {
        throw 'Unicode filename did not survive the launcher and JSON round trip.'
    }
    [void](Compare-ToolkitResult 1 @('check-links','--json','broken.md'))
    [void](Compare-ToolkitResult 2 @('search','--json',''))
    [void](Compare-ToolkitResult 3 @('check-links','--json','--ci','--base','empty','--head',('0' * 40)))
    [void](Compare-ToolkitResult 4 @('decisions','init','--json','--apply'))
    [void](Compare-ToolkitResult 5 @('check-links','--json','invalid.md'))

    $withoutGit = Read-ToolkitProcess $java @('-jar', $jar, 'check-links', '--json', 'broken.md') 3 $true | ConvertFrom-Json
    if ($withoutGit.error.code -ne 'GIT_UNAVAILABLE') { throw 'Missing Git was not reported.' }

    [System.IO.File]::WriteAllText((Join-Path $outside 'secret.md'), "# Outside`n")
    [void](New-Item -ItemType Junction -Path $junction -Target $outside)
    [System.IO.File]::WriteAllText((Join-Path $project 'jump.md'), "[unsafe](boundary/secret.md)`n")
    $report = Compare-ToolkitResult 1 @('check-links','--json','jump.md') | ConvertFrom-Json
    if ($report.data.findings[0].code -ne 'LINK_UNSAFE') { throw 'A junction must be a boundary.' }
    [System.IO.File]::WriteAllText((Join-Path $project '.agent-toolkit.edn'), '{:schema 1 :unknown #inst "2020-01-01"}')
    [void](Compare-ToolkitResult 0 @('list','--json'))
    [void](Compare-ToolkitResult 2 @('check-links','--json','broken.md'))
    Set-Location -LiteralPath $repo
    $pointer = Join-Path $install 'active.edn'
    $before = (Get-FileHash -LiteralPath $pointer -Algorithm SHA256).Hash
    [System.IO.File]::AppendAllText((Join-Path $install 'SKILLS.md'), "edited`n")
    $refused = $false
    try {
        $null = clojure -Srepro -T:install run 2>&1
        $refused = $LASTEXITCODE -ne 0
    } catch { $refused = $true }
    if (-not $refused -or (Get-FileHash -LiteralPath $pointer -Algorithm SHA256).Hash -ne $before) {
        throw 'Edited installation was accepted or its activation pointer changed.'
    }
    Write-Host 'Native Windows installation and launch checks passed.'
} finally {
    $env:JAVA_TOOL_OPTIONS = $priorOptions
    Set-Location -LiteralPath $priorDirectory
    if (Test-Path -LiteralPath $junction) {
        if ((Get-Item -LiteralPath $junction).LinkType -ne 'Junction') { throw 'Unexpected fixture boundary.' }
        [System.IO.Directory]::Delete($junction)
    }
    if (Test-Path -LiteralPath $scratch) {
        $resolved = (Resolve-Path -LiteralPath $scratch).Path
        if ($resolved -ne [System.IO.Path]::GetFullPath($scratch) -or
            (Split-Path -Parent $resolved) -ne $base -or
            (Split-Path -Leaf $resolved) -ne $leaf -or
            ((Get-Item -LiteralPath $resolved).Attributes -band [System.IO.FileAttributes]::ReparsePoint)) {
            throw 'Unexpected fixture location. Inspect manually.'
        }
        Remove-Item -Recurse -Force -LiteralPath $resolved
    }
}
