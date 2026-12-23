<#
  يضبط روابط المستودع قبل رفعه إلى GitHub.
  الاستخدام:
    powershell -ExecutionPolicy Bypass -File .\scripts\setup-repo.ps1 -User YOUR_GITHUB_USER
#>
param(
    [Parameter(Mandatory = $true)][string]$User,
    [string]$Repo = "shooflive-cs-repo"
)

$root = Split-Path -Parent $PSScriptRoot
foreach ($name in @("repo.json", "plugins.json", "build.gradle.kts")) {
    $path = Join-Path $root $name
    if (!(Test-Path $path)) { continue }
    $text = [System.IO.File]::ReadAllText($path, [System.Text.Encoding]::UTF8)
    $text = $text.Replace("__GITHUB_USER__", $User).Replace("__GITHUB_REPO__", $Repo)
    [System.IO.File]::WriteAllText($path, $text, [System.Text.UTF8Encoding]::new($false))
}
Write-Host "Done: https://github.com/$User/$Repo"
