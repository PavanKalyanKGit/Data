# Builds the Windows app image (DataDiffStudio\DataDiffStudio.exe) and the installer (.exe) with jpackage.
# Run from the repository root after:  mvn -B verify
# Requires JDK 17+ (jpackage) and, for the installer, WiX Toolset 3.x on PATH.
param(
    [string]$Version = "1.0.0",
    [switch]$SkipInstaller
)
$ErrorActionPreference = "Stop"

$jar = "datadiff-studio.jar"
if (-not (Test-Path "target\$jar")) { throw "target\$jar not found. Run 'mvn -B verify' first." }

# jpackage input folder: only the runnable JAR (not target\classes etc.)
$input = "target\app-input"
if (Test-Path $input) { Remove-Item $input -Recurse -Force }
New-Item -ItemType Directory -Path $input | Out-Null
Copy-Item "target\$jar" $input

$dist = "dist"
if (Test-Path $dist) { Remove-Item $dist -Recurse -Force }
New-Item -ItemType Directory -Path $dist | Out-Null

$common = @(
    "--name", "DataDiffStudio",
    "--app-version", $Version,
    "--vendor", "DataDiff",
    "--description", "DataDiff Studio - CSV comparison",
    "--copyright", "Copyright (c) DataDiff",
    "--input", $input,
    "--main-jar", $jar,
    "--main-class", "com.datadiff.Launcher",
    "--icon", "src\main\resources\icons\datadiff.ico",
    "--add-modules", "java.base,java.desktop,java.logging,java.xml,java.prefs,java.management,java.naming,jdk.unsupported",
    "--java-options", "-XX:MaxRAMPercentage=70",
    "--java-options", "-Dfile.encoding=UTF-8"
)

# 1) portable app image: dist\DataDiffStudio\DataDiffStudio.exe (bundled runtime, no Java install needed)
& jpackage @common --type app-image --dest $dist
if ($LASTEXITCODE -ne 0) { throw "jpackage app-image failed" }
Compress-Archive -Path "$dist\DataDiffStudio" -DestinationPath "$dist\DataDiffStudio-$Version-windows-portable.zip"

# 2) installer
if (-not $SkipInstaller) {
    & jpackage @common --type exe --dest $dist --win-menu --win-shortcut --win-dir-chooser `
        --win-upgrade-uuid "8d3c1f6e-5b0a-4f64-9c1e-2a7d4b9f10c3"
    if ($LASTEXITCODE -ne 0) { throw "jpackage installer failed" }
}
Get-ChildItem $dist | Format-Table Name, Length
