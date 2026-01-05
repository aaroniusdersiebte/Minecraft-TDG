@echo off
REM Test-Skript für Level-Up-System
REM Simuliert Streamerbot-Befehle durch Schreiben von JSON-Dateien

REM Prüfe ob chaos-commands Ordner existiert, falls nicht erstelle ihn
if not exist "chaos-commands" (
    echo Erstelle chaos-commands Ordner...
    mkdir chaos-commands
)

REM Standard-Spieler-Name (kann hier geändert werden)
set DEFAULT_PLAYER=Aaronius_

echo ========================================
echo Chaos Stream Mod - Level-Up Tester
echo ========================================
echo Standard-Spieler: %DEFAULT_PLAYER%
echo ========================================
echo.

:menu
echo [1] Spawn Test-Worker
echo [2] Award XP (Trigger Level-Up)
echo [3] Level-Up Choice (Option 1)
echo [4] Level-Up Choice (Option 2)
echo [5] Level-Up Choice (Option 3)
echo [6] Manueller Level-Up Choice
echo [7] Exit
echo.
set /p choice="Wähle eine Option: "

if "%choice%"=="1" goto spawn_worker
if "%choice%"=="2" goto award_xp
if "%choice%"=="3" goto choice_1
if "%choice%"=="4" goto choice_2
if "%choice%"=="5" goto choice_3
if "%choice%"=="6" goto manual_choice
if "%choice%"=="7" goto end
goto menu

:spawn_worker
set /p viewer="Viewer-Name: "
set /p class="Klasse (stone_miner/healer/builder): "
echo Verwende Standard-Spieler: %DEFAULT_PLAYER%

echo {"command":"spawn_worker","viewer_name":"%viewer%","class":"%class%","player":"%DEFAULT_PLAYER%"} > chaos-commands\spawn-%viewer%-%RANDOM%.json
echo Worker %viewer% (Klasse: %class%) wird gespawnt für Spieler %DEFAULT_PLAYER%...
timeout /t 2 >nul
goto menu

:award_xp
set /p viewer="Viewer-Name: "
set /p xp_amount="XP-Menge (Standard: 100): "
if "%xp_amount%"=="" set xp_amount=100

echo {"command":"award_xp","viewer_name":"%viewer%","amount":%xp_amount%,"source":"test"} > chaos-commands\xp-%viewer%-%RANDOM%.json
echo %xp_amount% XP an %viewer% vergeben (prüfe auf Level-Up)...
echo.
echo HINWEIS: Exponentielle Skalierung!
echo Level 1-^>2: 100 XP
echo Level 5-^>6: 559 XP
echo Level 10-^>11: 1581 XP
echo.
timeout /t 3 >nul
goto menu

:choice_1
set /p viewer="Viewer-Name: "
echo {"command":"levelup_choice","viewer_name":"%viewer%","choice":1} > chaos-commands\levelup-%viewer%-%RANDOM%.json
echo Level-Up Choice 1 für %viewer% gesendet.
timeout /t 2 >nul
goto menu

:choice_2
set /p viewer="Viewer-Name: "
echo {"command":"levelup_choice","viewer_name":"%viewer%","choice":2} > chaos-commands\levelup-%viewer%-%RANDOM%.json
echo Level-Up Choice 2 für %viewer% gesendet.
timeout /t 2 >nul
goto menu

:choice_3
set /p viewer="Viewer-Name: "
echo {"command":"levelup_choice","viewer_name":"%viewer%","choice":3} > chaos-commands\levelup-%viewer%-%RANDOM%.json
echo Level-Up Choice 3 für %viewer% gesendet.
timeout /t 2 >nul
goto menu

:manual_choice
set /p viewer="Viewer-Name: "
set /p choice_num="Choice (1-3): "
echo {"command":"levelup_choice","viewer_name":"%viewer%","choice":%choice_num%} > chaos-commands\levelup-%viewer%-%RANDOM%.json
echo Level-Up Choice %choice_num% für %viewer% gesendet.
timeout /t 2 >nul
goto menu

:end
echo.
echo Tester beendet.
pause
