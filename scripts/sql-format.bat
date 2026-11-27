@echo off
setlocal enabledelayedexpansion

REM Local offline-first Gradle orchestration wrapper (Windows)
REM Usage:
REM   scripts\sql-format.bat [format|check|idempotency|test] [target] [config] [dialect] [preset]

set SCRIPT_DIR=%~dp0
pushd "%SCRIPT_DIR%\.."

set CMD=%~1
if "%CMD%"=="" set CMD=check
set TARGET=%~2
if "%TARGET%"=="" set TARGET=sample/mybatis3-demo/src/main/resources/mapper
set CONFIG=%~3
if "%CONFIG%"=="" set CONFIG=config/sql-formatter.example.yml
set DIALECT=%~4
set PRESET=%~5

set OFFLINE_FLAG=--offline --build-cache
if "%SQL_FORMAT_ONLINE%"=="1" set OFFLINE_FLAG=--build-cache

set PROPS=-PformatTarget="%TARGET%"
if exist "%CONFIG%" set PROPS=%PROPS% -PformatConfig="%CONFIG%"
if not "%DIALECT%"=="" set PROPS=%PROPS% -PformatDialect="%DIALECT%"
if not "%PRESET%"=="" set PROPS=%PROPS% -PformatPreset="%PRESET%"

if /I "%CMD%"=="format" (
    call gradlew.bat %OFFLINE_FLAG% formatSql %PROPS%
) else if /I "%CMD%"=="check" (
    call gradlew.bat %OFFLINE_FLAG% checkSqlFormat %PROPS%
) else if /I "%CMD%"=="idempotency" (
    call gradlew.bat %OFFLINE_FLAG% compileJava
    if errorlevel 1 exit /b 1
    set CFG_ARG=
    if exist "%CONFIG%" set CFG_ARG=--config="%CONFIG%"
    java -cp "build/classes/java/main" com.baomidou.plugin.idea.mybatisx.format.cli.SqlFormatterCli --mode=idempotency --target="%TARGET%" !CFG_ARG!
) else if /I "%CMD%"=="test" (
    call gradlew.bat %OFFLINE_FLAG% formatSqlTest --info
) else (
    echo Unknown command: %CMD%. Expected: format ^| check ^| idempotency ^| test
    exit /b 2
)

popd
endlocal
