@echo off
setlocal
pushd "%~dp0" || exit /b 1
call gradlew.bat --console=plain clean build %*
set "build_result=%errorlevel%"
if "%build_result%"=="0" echo JAR: build\libs\kingdoms-of-minecraft-neoforge-26.3-1.0.0.jar
popd
exit /b %build_result%
