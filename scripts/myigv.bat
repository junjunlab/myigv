@echo off
setlocal
set "DIST=%~dp0"
set "JAVA_CMD=java.exe"
if exist "%DIST%..\jdk-21\bin\java.exe" if exist "%DIST%..\gradlew.bat" set "JAVA_CMD=%DIST%..\jdk-21\bin\java.exe"
if exist "%DIST%jdk-21\bin\javaw.exe" set "JAVA_CMD=%DIST%jdk-21\bin\javaw.exe"

::-Xmx4g indicates 4 gb of memory.
::To adjust this (or other Java options), edit the "%USERPROFILE%\.igv\java_arguments" 
::file.  For more info, see the README at 
::https://raw.githubusercontent.com/igvteam/igv/master/scripts/readme.txt 
set "EXTRA="
if exist "%USERPROFILE%\.igv\java_arguments" set EXTRA=@"%USERPROFILE%\.igv\java_arguments"
start "" "%JAVA_CMD%" -showversion --module-path="%DIST%lib" -Xmx4g -Dproduction=true -Dmyigv.dir="%DIST%myigv_data" @"%DIST%igv.args" -Djava.net.preferIPv4Stack=true -Dsun.java2d.noddraw=true -Djava.net.useSystemProxies=true %EXTRA% --module=org.igv/org.broad.igv.ui.Main %*
endlocal
