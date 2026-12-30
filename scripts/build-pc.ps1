# Builds the desktop receiver: runs unit tests, then publishes a self-contained single-file exe.
param(
    [string]$Configuration = "Release",
    [string]$Runtime = "win-x64"
)

$ErrorActionPreference = "Stop"
$root = Split-Path -Parent $PSScriptRoot
$pc = Join-Path $root "pc"
$dist = Join-Path $root "dist\pc"
$testProject = Join-Path $pc "tests\LanScanBridge.Tests\LanScanBridge.Tests.csproj"
$appProject = Join-Path $pc "src\LanScanBridge.App\LanScanBridge.App.csproj"

Write-Host "[1/2] Running desktop unit tests..." -ForegroundColor Cyan
dotnet test $testProject -c $Configuration --nologo
if ($LASTEXITCODE -ne 0) { throw "Desktop unit tests failed." }

Write-Host "[2/2] Publishing self-contained single-file exe to $dist ..." -ForegroundColor Cyan
dotnet publish $appProject -c $Configuration -r $Runtime --self-contained true `
    -p:PublishSingleFile=true -p:IncludeNativeLibrariesForSelfExtract=true `
    -p:EnableCompressionInSingleFile=true -p:DebugType=none --nologo -o $dist
if ($LASTEXITCODE -ne 0) { throw "dotnet publish failed." }

Write-Host "Done: $(Join-Path $dist 'LanScanBridge.exe')" -ForegroundColor Green
