@echo off
setlocal
pushd "%~dp0" || exit /b 1
call gradlew.bat --console=plain clean build %*
set "build_result=%errorlevel%"
if "%build_result%"=="0" echo JAR: build\libs\kingdoms-of-minecraft-fabric-26.3-2.11.1.jar
popd
exit /b %build_result%
