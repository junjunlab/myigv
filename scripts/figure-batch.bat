@echo off
setlocal
set "DIST=%~dp0"
if exist "%~dp0..\build\myigv-dist\lib\myigv.jar" set "DIST=%~dp0..\build\myigv-dist\"
set "JAVA=java.exe"
if exist "%DIST%jdk-21\bin\java.exe" set "JAVA=%DIST%jdk-21\bin\java.exe"
if exist "%~dp0..\jdk-21\bin\java.exe" set "JAVA=%~dp0..\jdk-21\bin\java.exe"
"%JAVA%" -Xmx4g -Djava.awt.headless=true -Dmyigv.dir="%DIST%myigv_data" --module-path="%DIST%lib" @"%DIST%igv.args" --module=org.igv/org.broad.igv.ui.panel.FigureBatch %*
exit /b %errorlevel%
