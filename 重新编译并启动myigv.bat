@echo off
setlocal
pushd "%~dp0"
if exist "%~dp0jdk-21\bin\java.exe" set "JAVA_HOME=%~dp0jdk-21"
call gradlew.bat createDist --console=plain
if errorlevel 1 (
    echo Build failed. No application was launched.
    pause
    popd
    exit /b 1
)
call scripts\run-local.bat %*
popd
endlocal
