@echo off
rem MP11: baut die Mod (in WSL) und kopiert sie nach Client und Server
wsl --cd "%~dp0." ./gradlew deploy
if errorlevel 1 (echo FEHLER beim Deploy - siehe oben.) else (echo Deploy erfolgreich.)
pause
