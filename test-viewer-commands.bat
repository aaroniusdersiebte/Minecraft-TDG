@echo off
echo ========================================
echo   Viewer Command Test Script
echo   Kanalpunkte-System Tests
echo ========================================
echo.

:menu
echo [1] Viewer Revive (NPC wiederbeleben)
echo [2] Viewer Surprise (Gluecksrad)
echo [3] Viewer Support (Iron Golem)
echo [4] Viewer Push (NPC boosten)
echo [5] Alle Events nacheinander
echo [0] Beenden
echo.
set /p choice="Auswahl: "

if "%choice%"=="1" goto revive
if "%choice%"=="2" goto surprise
if "%choice%"=="3" goto support
if "%choice%"=="4" goto push
if "%choice%"=="5" goto all
if "%choice%"=="0" goto end
goto menu

:revive
set /p npc_name="NPC-Name (z.B. TestWorker): "
echo {"command":"viewer_revive","viewer_name":"TestViewer","npc_name":"%npc_name%"} > chaos-commands\test-revive-%RANDOM%.json
echo [OK] Revive-Command gesendet fuer NPC: %npc_name%
timeout /t 2 >nul
goto menu

:surprise
echo {"command":"viewer_surprise","viewer_name":"TestViewer"} > chaos-commands\test-surprise-%RANDOM%.json
echo [OK] Surprise-Command gesendet (Gluecksrad startet!)
timeout /t 5 >nul
goto menu

:support
echo {"command":"viewer_support","viewer_name":"TestViewer"} > chaos-commands\test-support-%RANDOM%.json
echo [OK] Support-Command gesendet (Iron Golem spawnt!)
timeout /t 2 >nul
goto menu

:push
set /p npc_name="NPC-Name zum Boosten (z.B. TestWorker): "
echo {"command":"viewer_push","viewer_name":"TestViewer","npc_name":"%npc_name%"} > chaos-commands\test-push-%RANDOM%.json
echo [OK] Push-Command gesendet fuer NPC: %npc_name%
timeout /t 2 >nul
goto menu

:all
echo.
echo === Alle Events in Sequenz ===
echo.

echo [1/4] Surprise Event...
echo {"command":"viewer_surprise","viewer_name":"ViewerA"} > chaos-commands\test-all-surprise-%RANDOM%.json
timeout /t 5 >nul

echo [2/4] Support Golem...
echo {"command":"viewer_support","viewer_name":"ViewerB"} > chaos-commands\test-all-support-%RANDOM%.json
timeout /t 2 >nul

echo [3/4] Push Boost (fuer ersten Worker)...
echo {"command":"viewer_push","viewer_name":"ViewerC","npc_name":"TestWorker"} > chaos-commands\test-all-push-%RANDOM%.json
timeout /t 2 >nul

echo [4/4] Revive (wenn NPC in Queue)...
echo {"command":"viewer_revive","viewer_name":"ViewerD","npc_name":"DeadNPC"} > chaos-commands\test-all-revive-%RANDOM%.json
timeout /t 2 >nul

echo.
echo === Alle Events gesendet! ===
echo.
goto menu

:end
echo Auf Wiedersehen!
exit /b
