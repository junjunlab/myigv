@echo off
setlocal
set "BASE=%~dp0.."
set "DIST=%BASE%\build\myigv-dist"
set "JAVA=javaw.exe"
if exist "%BASE%\jdk-21\bin\javaw.exe" set "JAVA=%BASE%\jdk-21\bin\javaw.exe"
start "" "%JAVA%" -Xmx4g --module-path="%DIST%\lib" -Dproduction=true -Dmyigv.dir="%DIST%\myigv_data" @"%DIST%\igv.args" -Djava.net.preferIPv4Stack=true -Dsun.java2d.noddraw=true -Djava.net.useSystemProxies=true --module=org.igv/org.broad.igv.ui.Main %*
endlocal
