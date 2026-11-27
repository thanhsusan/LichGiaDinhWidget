param(
    [Parameter(Mandatory = $true)][int]$VersionCode,
    [Parameter(Mandatory = $true)][string]$VersionName,
    [string]$ReleaseNotes = "Cập nhật phiên bản mới $VersionName"
)

$ErrorActionPreference = "Stop"
$root = Split-Path -Parent $PSScriptRoot
Set-Location $root

$gradle = "C:\Android\gradle-8.10.2\bin\gradle.bat"
$git = "C:\Program Files\Git\bin\git.exe"
$gh = "C:\Program Files\GitHub CLI\gh.exe"

Write-Host "=== 1. Updating app/build.gradle.kts versionCode=$VersionCode versionName=$VersionName ==="
$gradleFile = Join-Path $root "app\build.gradle.kts"
$content = Get-Content $gradleFile -Raw
$content = $content -replace 'versionCode = \d+', "versionCode = $VersionCode"
$content = $content -replace 'versionName = "[^"]+"', "versionName = `"$VersionName`""
[System.IO.File]::WriteAllText($gradleFile, $content)

Write-Host "=== 2. Running unit tests & building signed Release APK ==="
& $gradle testDebugUnitTest assembleRelease --no-daemon
if ($LASTEXITCODE -ne 0) { throw "Gradle build failed!" }

$releaseApk = Join-Path $root "app\build\outputs\apk\release\app-release.apk"
$tag = "v$VersionName"
$apkName = "LichGiaDinhWidget-$tag.apk"
$outApk = Join-Path $root $apkName
Copy-Item $releaseApk $outApk -Force

Write-Host "=== 3. Updating remote/version.json ==="
$versionObj = [ordered]@{
    versionCode  = $VersionCode
    versionName  = $VersionName
    apkUrl       = "https://github.com/thanhsusan/LichGiaDinhWidget/releases/download/$tag/$apkName"
    releaseNotes = $ReleaseNotes
    mandatory    = $false
}
$versionJson = $versionObj | ConvertTo-Json -Depth 4
[System.IO.File]::WriteAllText((Join-Path $root "remote\version.json"), $versionJson + "`n")

Write-Host "=== 4. Committing & pushing to GitHub ==="
& $git add -A
& $git commit -m "Release $tag"
& $git push origin main

Write-Host "=== 5. Creating GitHub Release $tag ==="
& $gh release create $tag $outApk --title "Lịch Gia Đình $tag" --notes $ReleaseNotes
Write-Host "DONE! Published $tag"
