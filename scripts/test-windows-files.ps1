#requires -Version 7.3
# Exercise native filesystem behavior with a project's own built JAR.
$ErrorActionPreference = 'Stop'
$PSNativeCommandArgumentPassing = 'Standard'
$PSNativeCommandUseErrorActionPreference = $false
$start = Get-Location
$repo = (Resolve-Path -LiteralPath (Join-Path $PSScriptRoot '..')).Path
$jar = Join-Path $repo 'projects/toolkit/target/toolkit.jar'
$base = [IO.Path]::Combine($repo, '.tools', 'tmp')
$leaf = "native-$([Guid]::NewGuid().ToString('N'))"
$scratch = Join-Path $base $leaf
$project = Join-Path $scratch 'test project'
$private = Join-Path $scratch 'home'
$settings = Join-Path $project '.agent-toolkit.edn'

function Invoke-ToolkitFixture([int]$Expected, [string[]]$Arguments) {
    $out = & java "-Duser.home=$private" -jar $jar --json @Arguments
    if ($LASTEXITCODE -ne $Expected) {
        throw "Expected $Expected for $Arguments, received $LASTEXITCODE. $out"
    }
    return ($out | ConvertFrom-Json)
}

function Invoke-FixtureGit([string[]]$Arguments) {
    $result = & git -c user.name=Fixture -c user.email=fixture@example.invalid -c commit.gpgSign=false -c core.hooksPath=disabled @Arguments
    if ($LASTEXITCODE) { throw "Git failed for $Arguments" }
    return $result
}

try {
    [void][IO.Directory]::CreateDirectory($private)
    [void][IO.Directory]::CreateDirectory($project)
    Set-Location -LiteralPath $project
    Invoke-FixtureGit @('init','-q')
    [IO.File]::WriteAllText($settings, '{:schema 1}')
    $long = [IO.Directory]::CreateDirectory((Join-Path $project 'Long directory for alias check'))
    $short = (New-Object -ComObject Scripting.FileSystemObject).GetFolder($long.FullName).ShortName
    if ($short -and $short -cne $long.Name) {
        $denied = Invoke-ToolkitFixture 4 @('decisions','init','--dir',$short)
        if ($denied.error.code -ne 'UNSAFE_PATH') { throw '8.3 alias was not denied.' }
        Write-Output '8.3 alias refused.'
    } else { Write-Output '8.3 names unavailable on this volume.' }

    $before = Invoke-ToolkitFixture 0 @('decisions','init')
    $original = [IO.File]::GetAttributes($settings)
    try {
        [IO.File]::SetAttributes($settings, $original -bor [IO.FileAttributes]::ReadOnly)
        $denied = Invoke-ToolkitFixture 4 @('decisions','init','--apply','--approve',$before.data.planId)
        if ($denied.error.code -ne 'PLAN_STALE') { throw 'Read-only change did not invalidate approval.' }
        $locked = Invoke-ToolkitFixture 0 @('decisions','init')
        $denied = Invoke-ToolkitFixture 4 @('decisions','init','--apply','--approve',$locked.data.planId)
        if ($denied.error.code -ne 'OWNERSHIP' -or [IO.File]::ReadAllText($settings) -cne '{:schema 1}') {
            throw 'Read-only settings must remain unchanged even with fresh approval.'
        }
        Write-Output 'Read-only change invalidated approval. Read-only replacement refused.'
    } finally {
        [IO.File]::SetAttributes($settings, $original)
    }
    $before = Invoke-ToolkitFixture 0 @('decisions','init')
    $acl = Get-Acl -LiteralPath $settings
    $owner = $acl.GetOwner([System.Security.Principal.SecurityIdentifier])
    $acl.SetAccessRuleProtection($true, $false)
    $acl.SetAccessRule([System.Security.AccessControl.FileSystemAccessRule]::new($owner, 'FullControl', 'Allow'))
    Set-Acl -LiteralPath $settings -AclObject $acl
    $denied = Invoke-ToolkitFixture 4 @('decisions','init','--apply','--approve',$before.data.planId)
    if ($denied.error.code -ne 'PLAN_STALE' -or [IO.File]::ReadAllText($settings) -cne '{:schema 1}') {
        throw 'ACL-only edit must invalidate the plan before any replacement.'
    }
    $fresh = Invoke-ToolkitFixture 0 @('decisions','init')
    $done = Invoke-ToolkitFixture 0 @('decisions','init','--apply','--approve',$fresh.data.planId)
    $final = Get-Acl -LiteralPath $settings
    if (-not $done.data.applied -or -not $final.AreAccessRulesProtected -or
        $acl.AccessToString -cne $final.AccessToString -or $acl.Owner -cne $final.Owner) {
        throw 'The replacement must preserve the restricted access list, owner and inheritance protection.'
    }
    Write-Output 'ACL-only edit refused. Fresh plan preserved protected permissions.'

    # A committed symlink is testable even where Windows denies creating a live one.
    [IO.File]::WriteAllText((Join-Path $project 'destination.txt'), '../outside.md')
    [IO.File]::WriteAllText((Join-Path $project 'read.md'), '[ref](alias.md)')
    $blob = Invoke-FixtureGit @('hash-object','-w','destination.txt')
    Invoke-FixtureGit @('add','--','read.md')
    Invoke-FixtureGit @('update-index','--add','--cacheinfo',"120000,$blob,alias.md")
    Invoke-FixtureGit @('commit','-qm','Disposable symlink fixture')
    $head = Invoke-FixtureGit @('rev-parse','HEAD')
    $report = Invoke-ToolkitFixture 1 @('check-links','--ci','--base','empty','--head',$head)
    if ($report.data.findings[0].code -ne 'LINK_UNSAFE') { throw 'Committed symlink must be denied.' }
    Write-Output 'Committed symbolic link refused.'

    $outside = Join-Path $scratch 'outside.md'
    $aliasPath = Join-Path $project 'alias.md'
    [IO.File]::WriteAllText($outside, '# Outside')
    try {
        [void][IO.File]::CreateSymbolicLink($aliasPath, $outside)
    } catch {
        # ERROR_PRIVILEGE_NOT_HELD is expected on non-developer Windows hosts.
        if (($_.Exception.GetBaseException().HResult -band 0xffff) -ne 1314) { throw }
        Write-Warning 'Live symbolic link unverified. Windows denied the creation privilege.'
        return
    }
    try {
        $report = Invoke-ToolkitFixture 1 @('check-links','read.md')
        if ($report.data.findings[0].code -ne 'LINK_UNSAFE') { throw 'Live symlink must be denied.' }
        Write-Output 'Live symbolic link refused.'
    } finally {
        [IO.File]::Delete($aliasPath)
    }
} finally {
    Set-Location -LiteralPath $start
    if (Test-Path -LiteralPath $scratch) {
        $resolved = (Resolve-Path -LiteralPath $scratch).Path
        if ($resolved -ne [IO.Path]::GetFullPath($scratch) -or
            (Split-Path -Parent $resolved) -ne $base -or (Split-Path -Leaf $resolved) -ne $leaf -or
            ((Get-Item -LiteralPath $resolved).Attributes -band [IO.FileAttributes]::ReparsePoint)) {
            throw 'Unexpected Windows fixture location. Inspect manually.'
        }
        Remove-Item -LiteralPath $resolved -Recurse -Force
    }
}
