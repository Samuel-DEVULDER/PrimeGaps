@echo off
setlocal enabledelayedexpansion

:: ============================================================
:: runme.bat - Launch PrimeGaps with suitable JVM options
:: Detects: GraalVM, Oracle JDK 23+, HotSpot C2, OpenJ9
:: Selects the class from the CPU count and forwards all arguments (%*)
:: ============================================================

where java >nul 2>&1
if errorlevel 1 (
    echo ERROR: java introuvable dans le PATH.
    pause
    exit /b 1
)

set TMPFILE=%TEMP%\jvmdetect_%RANDOM%.txt
java -XshowSettings:properties -version 2>"%TMPFILE%"

set JAVA_VENDOR=unknown
for /f "tokens=1,* delims==" %%a in ('findstr /i /c:"java.vendor =" "%TMPFILE%"') do (
    set "JAVA_VENDOR=%%b"
    if "!JAVA_VENDOR:~0,1!"==" " set "JAVA_VENDOR=!JAVA_VENDOR:~1!"
)

set JAVA_VENDOR_VERSION=unknown
for /f "tokens=1,* delims==" %%a in ('findstr /i /c:"java.vendor.version =" "%TMPFILE%"') do (
    set "JAVA_VENDOR_VERSION=%%b"
    if "!JAVA_VENDOR_VERSION:~0,1!"==" " set "JAVA_VENDOR_VERSION=!JAVA_VENDOR_VERSION:~1!"
)

set JAVA_MAJOR=0
for /f "tokens=1,* delims==" %%a in ('findstr "java.specification.version" "%TMPFILE%"') do (
    for /f "tokens=1 delims=. " %%v in ("%%b") do set JAVA_MAJOR=%%v
)

del "%TMPFILE%" 2>nul

set CPU_COUNT=%NUMBER_OF_PROCESSORS%
if not defined CPU_COUNT (
    for /f %%c in ('powershell -NoProfile -Command "[Environment]::ProcessorCount" 2^>nul') do set CPU_COUNT=%%c
)
if not defined CPU_COUNT set CPU_COUNT=1
for /f "tokens=* delims= " %%c in ("!CPU_COUNT!") do set CPU_COUNT=%%c

echo.
echo === JVM detection ===
echo Vendor         : %JAVA_VENDOR%
echo Vendor version : %JAVA_VENDOR_VERSION%
echo Version        : %JAVA_MAJOR%
echo CPUs           : %CPU_COUNT%
echo.

set BASE=--add-modules jdk.incubator.vector --enable-native-access=ALL-UNNAMED
:: ZGenerational was removed in JDK 24; ZGC is generational by default on JDK 25.
set GC=-XX:+UseZGC -XX:+AlwaysPreTouch -Xms256m

set IS_GRAAL=0
echo %JAVA_VENDOR_VERSION% | findstr /i "graal" >nul
if not errorlevel 1 set IS_GRAAL=1
if "%IS_GRAAL%"=="0" (
    echo %JAVA_VENDOR% | findstr /i "graal" >nul
    if not errorlevel 1 set IS_GRAAL=1
)

set IS_OPENJ9=0
echo %JAVA_VENDOR% | findstr /i "openj9 semeru ibm" >nul
if not errorlevel 1 set IS_OPENJ9=1

set IS_ORACLE23=0
echo %JAVA_VENDOR% | findstr /i "oracle" >nul
if not errorlevel 1 (
    if %JAVA_MAJOR% GEQ 23 set IS_ORACLE23=1
)

if "%IS_GRAAL%"=="1" (
    echo [Mode] Oracle GraalVM
    :: VectorAPISupport and OptimizeExceptionPaths no longer exist in GraalVM 25 and abort startup.
    :: measured at 1e15+1 vs GraalVM defaults; VectorizeSIMD is not a GraalVM 25 property and LoopUnswitch defaults to true.
    set JIT=-Djdk.graal.CompilerConfiguration=enterprise -XX:+EnableVectorSupport
    goto :select_class
)
if "%IS_ORACLE23%"=="1" (
    echo [Mode] Oracle JDK %JAVA_MAJOR% - embedded Graal JIT
    set JIT=-XX:+UseGraalJIT -XX:+EnableVectorSupport
    goto :select_class
)
if "%IS_OPENJ9%"=="1" (
    echo [Mode] OpenJ9 / IBM Semeru
    set JIT=-Xjit:count=0 -Xaggressive -XX:+EnableVectorSupport
    goto :select_class
)

echo [Mode] HotSpot C2 standard
set JIT=-XX:+EnableVectorSupport -XX:+OptimizeFill -XX:+DoEscapeAnalysis -XX:+EliminateLocks -XX:ReservedCodeCacheSize=256m -XX:+TieredCompilation -XX:CompileThreshold=1000

:select_class
:: The >= 8 choice (ParallelPrimesSieveGap$FF, without double buffering) is the
:: variant validated at the 1e15+1 target; lower thresholds are unchanged.
set CLASS=primegap.sieve.SieveGap$FF
if %CPU_COUNT% GEQ 4  set CLASS=primegap.sieve.SieveGap$FF$DB
if %CPU_COUNT% GEQ 8  set CLASS=primegap.sieve.parallel.ParallelPrimesSieveGap$FF

echo [Class] %CLASS%

:launch
echo =====================================================
echo.
set CMD=java -XX:+UnlockExperimentalVMOptions %BASE% %JIT% %GC% -cp "%~dp0bin" %CLASS% %*
echo %CMD%
echo.
%CMD%

pause