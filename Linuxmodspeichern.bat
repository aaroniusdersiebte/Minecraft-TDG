@echo off

set SOURCE=\\wsl$\Ubuntu\home\aaorn\minecraft\build\libs

set TARGET1=C:\Users\aaornius\AppData\Roaming\.minecraft\mods
set TARGET2=C:\Streaming\Code\minecraft server\mods

copy /Y "%SOURCE%\chaos-stream-mod-1.0.0.jar" "%TARGET1%"
copy /Y "%SOURCE%\chaos-stream-mod-1.0.0-sources.jar" "%TARGET1%"

copy /Y "%SOURCE%\chaos-stream-mod-1.0.0.jar" "%TARGET2%"
copy /Y "%SOURCE%\chaos-stream-mod-1.0.0-sources.jar" "%TARGET2%"

echo Dateien erfolgreich kopiert.
pause
