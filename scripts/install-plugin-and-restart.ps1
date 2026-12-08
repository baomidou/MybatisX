# Build MybatisX, install into local JetBrains IDE plugins folder, then restart the IDE.
# Tip: run from the IDE Gradle tool window (task installPluginAndRestartIde) so paths auto-detect.
$ErrorActionPreference = "Stop"
Set-Location (Split-Path -Parent $PSScriptRoot)
& .\gradlew.bat installPluginAndRestartIde @args