#requires -Version 7.3
$ErrorActionPreference = 'Stop'
$PSNativeCommandArgumentPassing = 'Standard'
$PSNativeCommandUseErrorActionPreference = $false

function Assert-ToolkitEntry([string]$Path) {
    if ([System.IO.File]::GetAttributes($Path) -band [System.IO.FileAttributes]::ReparsePoint) {
        throw 'Installation paths cannot be links or reparse points.'
    }
}

try {
    $root = [System.IO.Path]::GetDirectoryName($PSScriptRoot)
    $pointer = Join-Path $root 'active.edn'
    Assert-ToolkitEntry $root
    Assert-ToolkitEntry $pointer
    $line = [System.IO.File]::ReadAllText($pointer)
    $pattern = '\A\{:schema 1 :revision "([0-9a-f]{40}(?:[0-9a-f]{24})?)" :sha256 "([0-9a-f]{64})" :manifest "([0-9a-f]{64})"\}\n\z'
    if ($line -cnotmatch $pattern) { throw 'Malformed installation pointer.' }
    $revision = $Matches[1]
    $jarHash = $Matches[2]
    $manifestHash = $Matches[3]
    $releases = Join-Path $root 'releases'
    $release = Join-Path $releases $revision
    $jar = Join-Path $release 'toolkit.jar'
    $manifest = Join-Path $release 'manifest.edn'
    foreach ($item in @($releases, $release, $jar, $manifest)) { Assert-ToolkitEntry $item }
    if ((Get-FileHash -LiteralPath $manifest -Algorithm SHA256).Hash -ne $manifestHash -or
        (Get-FileHash -LiteralPath $jar -Algorithm SHA256).Hash -ne $jarHash) {
        throw 'The installed release differs from active.edn.'
    }
} catch {
    [Console]::Error.WriteLine("Invalid toolkit installation. $_")
    exit 4
}

# Keep argument boundaries and all Unicode characters even on an ANSI-code-page JVM.
$utf8 = [System.Text.UTF8Encoding]::new($false, $true)
$encoded = @(foreach ($arg in $args) { [Convert]::ToBase64String($utf8.GetBytes([string]$arg)) })
& java '-Dfile.encoding=UTF-8' '-Dstdout.encoding=UTF-8' '-Dstderr.encoding=UTF-8' '-Dagent.toolkit.argv64=true' '-jar' $jar @encoded
exit $LASTEXITCODE
