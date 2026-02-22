@echo off
setlocal enabledelayedexpansion
title Chaos Stream Mod - MEGA TESTER
color 0A

:: ============================================================
:: KONFIGURATION - Pfad zum Server anpassen!
:: ============================================================
set "CMD_DIR=C:\Streaming\Code\minecraft server\chaos-commands"
set "DELAY_MS=200"

:: Pruefen ob Command-Ordner existiert
if not exist "%CMD_DIR%" (
    echo [FEHLER] Command-Ordner nicht gefunden: %CMD_DIR%
    echo Bitte Pfad in der BAT-Datei anpassen!
    pause
    exit /b
)

:MENU
cls
echo ============================================================
echo          CHAOS STREAM MOD - MEGA TESTER
echo ============================================================
echo  Command-Dir: %CMD_DIR%
echo ============================================================
echo.
echo  ---- NPC SPAWNING ----
echo   [1] Bulk Spawn (X NPCs einer Klasse)
echo   [2] Bulk Spawn (X NPCs, zufaellige Klassen)
echo   [3] Einzelnen NPC spawnen (mit Namenswahl)
echo   [4] Alle 12 Klassen spawnen (je 1)
echo   [5] Stress-Test (50 NPCs, alle Klassen gemischt)
echo.
echo  ---- VIEWER COMMANDS ----
echo   [6] Surprise (Gluecksrad)
echo   [7] Support (Iron Golem)
echo   [8] Push (NPC boosten)
echo   [9] Revive (NPC wiederbeleben)
echo.
echo  ---- KLASSEN-MANAGEMENT ----
echo   [C] Klasse wechseln
echo   [X] XP vergeben
echo   [L] Level-Up Choice senden
echo.
echo  ---- CHAOS SYSTEM ----
echo   [A] Chaos hinzufuegen
echo   [R] Chaos resetten
echo   [K] Chaos-Check triggern
echo.
echo  ---- SONSTIGES ----
echo   [W] Wetter aendern
echo   [T] TNT spawnen
echo   [Z] Blitz spawnen
echo   [F] Essen spawnen
echo   [P] Spieler heilen
echo.
echo   [0] Beenden
echo.
set /p choice="Auswahl: "

if "%choice%"=="1" goto BULK_SINGLE
if "%choice%"=="2" goto BULK_RANDOM
if "%choice%"=="3" goto SINGLE_SPAWN
if "%choice%"=="4" goto ALL_CLASSES
if "%choice%"=="5" goto STRESS_TEST
if "%choice%"=="6" goto SURPRISE
if "%choice%"=="7" goto SUPPORT
if "%choice%"=="8" goto PUSH
if "%choice%"=="9" goto REVIVE
if /i "%choice%"=="C" goto CHANGE_CLASS
if /i "%choice%"=="X" goto AWARD_XP
if /i "%choice%"=="L" goto LEVELUP
if /i "%choice%"=="A" goto ADD_CHAOS
if /i "%choice%"=="R" goto RESET_CHAOS
if /i "%choice%"=="K" goto CHAOS_CHECK
if /i "%choice%"=="W" goto WEATHER
if /i "%choice%"=="T" goto TNT
if /i "%choice%"=="Z" goto LIGHTNING
if /i "%choice%"=="F" goto FOOD
if /i "%choice%"=="P" goto HEAL
if "%choice%"=="0" goto END

echo Ungueltige Auswahl!
timeout /t 1 >nul
goto MENU

:: ============================================================
::  BULK SPAWN - EINE KLASSE
:: ============================================================
:BULK_SINGLE
cls
echo ============================================================
echo   BULK SPAWN - EINE KLASSE
echo ============================================================
echo.
echo  Verfuegbare Klassen:
echo    stone_miner, iron_miner, gold_miner, farmer
echo    mushroom_collector, wood_collector
echo    cook, blacksmith, alchemist, bastler
echo    healer, builder
echo.
set /p npc_class="Klasse: "
set /p npc_count="Anzahl (z.B. 20): "
set /p name_prefix="Namen-Prefix [Enter=Viewer]: "
if "!name_prefix!"=="" set "name_prefix=Viewer"

echo.
echo Spawne %npc_count% x %npc_class% ...
echo.

for /L %%i in (1,1,%npc_count%) do (
    set "ts=!time:~6,2!!time:~9,2!"
    set "unique=!name_prefix!_%%i_%RANDOM%"
    echo {"command":"spawn_worker","viewer_name":"!unique!","class":"%npc_class%"} > "%CMD_DIR%\bulk_!unique!.json"
    echo   [%%i/%npc_count%] !unique! ^(%npc_class%^)
    if !DELAY_MS! GTR 0 (
        ping -n 1 -w %DELAY_MS% 127.0.0.1 >nul 2>&1
    )
)

echo.
echo [FERTIG] %npc_count% NPCs der Klasse %npc_class% gespawnt!
echo.
pause
goto MENU

:: ============================================================
::  BULK SPAWN - ZUFAELLIGE KLASSEN
:: ============================================================
:BULK_RANDOM
cls
echo ============================================================
echo   BULK SPAWN - ZUFAELLIGE KLASSEN
echo ============================================================
echo.
set /p npc_count="Anzahl (z.B. 20): "
set /p name_prefix="Namen-Prefix [Enter=Rnd]: "
if "!name_prefix!"=="" set "name_prefix=Rnd"

:: 12 Klassen in Array
set "class[0]=stone_miner"
set "class[1]=iron_miner"
set "class[2]=gold_miner"
set "class[3]=farmer"
set "class[4]=mushroom_collector"
set "class[5]=wood_collector"
set "class[6]=cook"
set "class[7]=blacksmith"
set "class[8]=alchemist"
set "class[9]=bastler"
set "class[10]=healer"
set "class[11]=builder"

echo.
echo Spawne %npc_count% NPCs mit zufaelligen Klassen ...
echo.

for /L %%i in (1,1,%npc_count%) do (
    set /a "idx=!RANDOM! %% 12"
    for %%j in (!idx!) do set "picked=!class[%%j]!"
    set "unique=!name_prefix!_%%i_%RANDOM%"
    echo {"command":"spawn_worker","viewer_name":"!unique!","class":"!picked!"} > "%CMD_DIR%\rnd_!unique!.json"
    echo   [%%i/%npc_count%] !unique! ^(!picked!^)
    if !DELAY_MS! GTR 0 (
        ping -n 1 -w %DELAY_MS% 127.0.0.1 >nul 2>&1
    )
)

echo.
echo [FERTIG] %npc_count% NPCs mit zufaelligen Klassen gespawnt!
echo.
pause
goto MENU

:: ============================================================
::  EINZELNER NPC SPAWN
:: ============================================================
:SINGLE_SPAWN
cls
echo ============================================================
echo   EINZELNER NPC SPAWN
echo ============================================================
echo.
echo  Verfuegbare Klassen:
echo    stone_miner, iron_miner, gold_miner, farmer
echo    mushroom_collector, wood_collector
echo    cook, blacksmith, alchemist, bastler
echo    healer, builder
echo.
set /p npc_name="NPC-Name: "
set /p npc_class="Klasse [Enter=stone_miner]: "
if "!npc_class!"=="" set "npc_class=stone_miner"

echo {"command":"spawn_worker","viewer_name":"%npc_name%","class":"%npc_class%"} > "%CMD_DIR%\single_%npc_name%_%RANDOM%.json"
echo.
echo [OK] %npc_name% (%npc_class%) gespawnt!
echo.
timeout /t 2 >nul
goto MENU

:: ============================================================
::  ALLE 12 KLASSEN
:: ============================================================
:ALL_CLASSES
cls
echo ============================================================
echo   ALLE 12 KLASSEN SPAWNEN
echo ============================================================
echo.

set "r=%RANDOM%"
echo {"command":"spawn_worker","viewer_name":"All_StoneMiner_%r%","class":"stone_miner"} > "%CMD_DIR%\all12_01_%r%.json"
echo   [1/12] Stone Miner
echo {"command":"spawn_worker","viewer_name":"All_IronMiner_%r%","class":"iron_miner"} > "%CMD_DIR%\all12_02_%r%.json"
echo   [2/12] Iron Miner
echo {"command":"spawn_worker","viewer_name":"All_GoldMiner_%r%","class":"gold_miner"} > "%CMD_DIR%\all12_03_%r%.json"
echo   [3/12] Gold Miner
echo {"command":"spawn_worker","viewer_name":"All_Farmer_%r%","class":"farmer"} > "%CMD_DIR%\all12_04_%r%.json"
echo   [4/12] Farmer
echo {"command":"spawn_worker","viewer_name":"All_Mushroom_%r%","class":"mushroom_collector"} > "%CMD_DIR%\all12_05_%r%.json"
echo   [5/12] Mushroom Collector
echo {"command":"spawn_worker","viewer_name":"All_Wood_%r%","class":"wood_collector"} > "%CMD_DIR%\all12_06_%r%.json"
echo   [6/12] Wood Collector
echo {"command":"spawn_worker","viewer_name":"All_Cook_%r%","class":"cook"} > "%CMD_DIR%\all12_07_%r%.json"
echo   [7/12] Cook
echo {"command":"spawn_worker","viewer_name":"All_Smith_%r%","class":"blacksmith"} > "%CMD_DIR%\all12_08_%r%.json"
echo   [8/12] Blacksmith
echo {"command":"spawn_worker","viewer_name":"All_Alch_%r%","class":"alchemist"} > "%CMD_DIR%\all12_09_%r%.json"
echo   [9/12] Alchemist
echo {"command":"spawn_worker","viewer_name":"All_Bastler_%r%","class":"bastler"} > "%CMD_DIR%\all12_10_%r%.json"
echo   [10/12] Bastler
echo {"command":"spawn_worker","viewer_name":"All_Healer_%r%","class":"healer"} > "%CMD_DIR%\all12_11_%r%.json"
echo   [11/12] Healer
echo {"command":"spawn_worker","viewer_name":"All_Builder_%r%","class":"builder"} > "%CMD_DIR%\all12_12_%r%.json"
echo   [12/12] Builder

echo.
echo [FERTIG] Alle 12 Klassen gespawnt! (Batch-ID: %r%)
echo.
pause
goto MENU

:: ============================================================
::  STRESS TEST - 50 NPCS
:: ============================================================
:STRESS_TEST
cls
echo ============================================================
echo   STRESS TEST - 50 NPCS (GEMISCHTE KLASSEN)
echo ============================================================
echo.
echo   WARNUNG: Spawnt 50 NPCs! Server-Performance beachten!
echo.
set /p confirm="Fortfahren? (j/n): "
if /i not "%confirm%"=="j" goto MENU

set "class[0]=stone_miner"
set "class[1]=iron_miner"
set "class[2]=gold_miner"
set "class[3]=farmer"
set "class[4]=mushroom_collector"
set "class[5]=wood_collector"
set "class[6]=cook"
set "class[7]=blacksmith"
set "class[8]=alchemist"
set "class[9]=bastler"
set "class[10]=healer"
set "class[11]=builder"

echo.
for /L %%i in (1,1,50) do (
    set /a "idx=!RANDOM! %% 12"
    for %%j in (!idx!) do set "picked=!class[%%j]!"
    set "unique=Stress_%%i_%RANDOM%"
    echo {"command":"spawn_worker","viewer_name":"!unique!","class":"!picked!"} > "%CMD_DIR%\stress_%%i_%RANDOM%.json"
    echo   [%%i/50] !unique! ^(!picked!^)
    ping -n 1 -w 100 127.0.0.1 >nul 2>&1
)

echo.
echo [FERTIG] 50 NPCs gespawnt!
echo.
pause
goto MENU

:: ============================================================
::  VIEWER COMMANDS
:: ============================================================
:SURPRISE
cls
echo ============================================================
echo   VIEWER SURPRISE (GLUECKSRAD)
echo ============================================================
echo.
set /p viewer="Viewer-Name [Enter=TestViewer]: "
if "!viewer!"=="" set "viewer=TestViewer"
set /p count="Wie oft? [Enter=1]: "
if "!count!"=="" set "count=1"

for /L %%i in (1,1,%count%) do (
    echo {"command":"viewer_surprise","viewer_name":"%viewer%"} > "%CMD_DIR%\surprise_%RANDOM%.json"
    echo   [%%i/%count%] Surprise fuer %viewer%
    timeout /t 3 >nul
)
echo.
echo [FERTIG]
timeout /t 2 >nul
goto MENU

:SUPPORT
cls
echo ============================================================
echo   VIEWER SUPPORT (IRON GOLEM)
echo ============================================================
echo.
set /p viewer="Viewer-Name [Enter=TestViewer]: "
if "!viewer!"=="" set "viewer=TestViewer"
set /p count="Wie oft? [Enter=1]: "
if "!count!"=="" set "count=1"

for /L %%i in (1,1,%count%) do (
    echo {"command":"viewer_support","viewer_name":"%viewer%"} > "%CMD_DIR%\support_%RANDOM%.json"
    echo   [%%i/%count%] Support-Golem fuer %viewer%
    ping -n 1 -w 500 127.0.0.1 >nul 2>&1
)
echo.
echo [FERTIG]
timeout /t 2 >nul
goto MENU

:PUSH
cls
echo ============================================================
echo   VIEWER PUSH (NPC BOOSTEN)
echo ============================================================
echo.
set /p viewer="Viewer-Name [Enter=TestViewer]: "
if "!viewer!"=="" set "viewer=TestViewer"
set /p npc_name="NPC-Name zum Boosten: "

echo {"command":"viewer_push","viewer_name":"%viewer%","npc_name":"%npc_name%"} > "%CMD_DIR%\push_%RANDOM%.json"
echo.
echo [OK] Push-Boost fuer %npc_name% von %viewer%
timeout /t 2 >nul
goto MENU

:REVIVE
cls
echo ============================================================
echo   VIEWER REVIVE (NPC WIEDERBELEBEN)
echo ============================================================
echo.
set /p viewer="Viewer-Name [Enter=TestViewer]: "
if "!viewer!"=="" set "viewer=TestViewer"
set /p npc_name="NPC-Name zum Wiederbeleben: "

echo {"command":"viewer_revive","viewer_name":"%viewer%","npc_name":"%npc_name%"} > "%CMD_DIR%\revive_%RANDOM%.json"
echo.
echo [OK] Revive fuer %npc_name% von %viewer%
timeout /t 2 >nul
goto MENU

:: ============================================================
::  KLASSEN-MANAGEMENT
:: ============================================================
:CHANGE_CLASS
cls
echo ============================================================
echo   KLASSE WECHSELN
echo ============================================================
echo.
echo  Verfuegbare Klassen:
echo    stone_miner, iron_miner, gold_miner, farmer
echo    mushroom_collector, wood_collector
echo    cook, blacksmith, alchemist, bastler
echo    healer, builder
echo.
set /p viewer="Viewer-Name (NPC-Besitzer): "
set /p new_class="Neue Klasse: "

echo {"command":"change_class","viewer_name":"%viewer%","new_class":"%new_class%"} > "%CMD_DIR%\class_%RANDOM%.json"
echo.
echo [OK] Klassenwechsel: %viewer% -> %new_class%
echo [INFO] 60-Min Cooldown aktiv!
timeout /t 2 >nul
goto MENU

:AWARD_XP
cls
echo ============================================================
echo   XP VERGEBEN
echo ============================================================
echo.
set /p viewer="Viewer-Name: "
set /p xp_amount="XP-Menge [Enter=500]: "
if "!xp_amount!"=="" set "xp_amount=500"

echo {"command":"award_xp","viewer_name":"%viewer%","amount":%xp_amount%,"source":"test_bat"} > "%CMD_DIR%\xp_%RANDOM%.json"
echo.
echo [OK] %xp_amount% XP an %viewer% vergeben
timeout /t 2 >nul
goto MENU

:LEVELUP
cls
echo ============================================================
echo   LEVEL-UP CHOICE
echo ============================================================
echo.
set /p viewer="Viewer-Name: "
set /p lup_choice="Choice (1, 2 oder 3): "

echo {"command":"levelup_choice","viewer_name":"%viewer%","choice":%lup_choice%} > "%CMD_DIR%\levelup_%RANDOM%.json"
echo.
echo [OK] Level-Up Choice %lup_choice% fuer %viewer%
timeout /t 2 >nul
goto MENU

:: ============================================================
::  CHAOS SYSTEM
:: ============================================================
:ADD_CHAOS
cls
echo ============================================================
echo   CHAOS HINZUFUEGEN
echo ============================================================
echo.
set /p chaos_amount="Chaos-Menge [Enter=50]: "
if "!chaos_amount!"=="" set "chaos_amount=50"

echo {"command":"add_chaos","amount":%chaos_amount%,"source":"test_bat"} > "%CMD_DIR%\chaos_%RANDOM%.json"
echo.
echo [OK] +%chaos_amount% Chaos hinzugefuegt
timeout /t 2 >nul
goto MENU

:RESET_CHAOS
cls
echo ============================================================
echo   CHAOS RESETTEN
echo ============================================================
echo.
echo {"command":"reset_chaos"} > "%CMD_DIR%\reset_%RANDOM%.json"
echo [OK] Chaos auf 0 zurueckgesetzt
timeout /t 2 >nul
goto MENU

:CHAOS_CHECK
cls
echo ============================================================
echo   CHAOS-CHECK TRIGGERN
echo ============================================================
echo.
echo  Modi: normal, high, extreme
set /p check_mode="Modus [Enter=normal]: "
if "!check_mode!"=="" set "check_mode=normal"

echo {"command":"trigger_chaos_check","mode":"%check_mode%"} > "%CMD_DIR%\check_%RANDOM%.json"
echo.
echo [OK] Chaos-Check getriggert (Modus: %check_mode%)
timeout /t 2 >nul
goto MENU

:: ============================================================
::  SONSTIGE COMMANDS
:: ============================================================
:WEATHER
cls
echo ============================================================
echo   WETTER AENDERN
echo ============================================================
echo.
echo  Optionen: clear, rain, thunder
set /p weather="Wetter [Enter=thunder]: "
if "!weather!"=="" set "weather=thunder"

echo {"command":"change_weather","type":"%weather%"} > "%CMD_DIR%\weather_%RANDOM%.json"
echo [OK] Wetter: %weather%
timeout /t 2 >nul
goto MENU

:TNT
cls
echo ============================================================
echo   TNT SPAWNEN
echo ============================================================
echo.
set /p tnt_count="Anzahl [Enter=3]: "
if "!tnt_count!"=="" set "tnt_count=3"
set /p tnt_fuse="Fuse-Ticks [Enter=80]: "
if "!tnt_fuse!"=="" set "tnt_fuse=80"

echo {"command":"spawn_tnt","count":%tnt_count%,"fuse":%tnt_fuse%} > "%CMD_DIR%\tnt_%RANDOM%.json"
echo [OK] %tnt_count%x TNT gespawnt (Fuse: %tnt_fuse% ticks)
timeout /t 2 >nul
goto MENU

:LIGHTNING
cls
echo ============================================================
echo   BLITZ SPAWNEN
echo ============================================================
echo.
echo {"command":"spawn_lightning"} > "%CMD_DIR%\lightning_%RANDOM%.json"
echo [OK] Blitzschlag!
timeout /t 2 >nul
goto MENU

:FOOD
cls
echo ============================================================
echo   ESSEN SPAWNEN
echo ============================================================
echo.
echo {"command":"spawn_food"} > "%CMD_DIR%\food_%RANDOM%.json"
echo [OK] Essen gespawnt
timeout /t 2 >nul
goto MENU

:HEAL
cls
echo ============================================================
echo   SPIELER HEILEN
echo ============================================================
echo.
echo {"command":"heal_player"} > "%CMD_DIR%\heal_%RANDOM%.json"
echo [OK] Spieler geheilt
timeout /t 2 >nul
goto MENU

:: ============================================================
:END
cls
echo ============================================================
echo   TEST BEENDET
echo ============================================================
echo.
endlocal
exit /b
