@echo off
setlocal DisableDelayedExpansion
set "PROJECT=%~dp0"
set "RECOVERY_PROGRAM="

for %%P in (
    "recovery.exe"
    "build-mingw\recovery.exe"
    "build-make\recovery.exe"
    "build\Release\recovery.exe"
    "build\Debug\recovery.exe"
    "build\recovery.exe"
    "build-ninja\recovery.exe"
) do if not defined RECOVERY_PROGRAM if exist "%PROJECT%%%~P" set "RECOVERY_PROGRAM=%PROJECT%%%~P"

if not defined RECOVERY_PROGRAM (
    echo recovery.exe was not found.
    echo Open MSYS2 UCRT64 in "%PROJECT%" and run:
    echo   cmake -S . -B build-mingw -G Ninja -DCMAKE_CXX_COMPILER=g++ -DCMAKE_BUILD_TYPE=Release
    echo   cmake --build build-mingw --parallel
    if "%~1"=="" pause
    exit /b 1
)

"%RECOVERY_PROGRAM%" %*
set "RECOVERY_EXIT=%ERRORLEVEL%"
if not "%RECOVERY_EXIT%"=="0" if "%~1"=="" (
    echo recovery.exe exited with code %RECOVERY_EXIT%.
    pause
)
exit /b %RECOVERY_EXIT%
