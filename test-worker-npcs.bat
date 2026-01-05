@echo off
title Chaos Stream Mod - Worker NPC Tester
color 0A

:MENU
cls
echo ============================================================
echo         CHAOS STREAM MOD - WORKER NPC TESTER
echo ============================================================
echo.
echo Server: C:\Streaming\Code\minecraft server
echo.
echo ------------------------------------------------------------
echo   SAMMLER KLASSEN (6)
echo ------------------------------------------------------------
echo   [1] Stone Miner spawnen
echo   [2] Iron Miner spawnen
echo   [3] Gold Miner spawnen
echo   [4] Farmer spawnen
echo   [5] Mushroom Collector spawnen (NEU)
echo   [6] Wood Collector spawnen (NEU)
echo.
echo ------------------------------------------------------------
echo   VERARBEITER KLASSEN (4)
echo ------------------------------------------------------------
echo   [7] Cook spawnen
echo   [8] Blacksmith spawnen (Ruestung + Ammo)
echo   [9] Alchemist spawnen (Schadens-Trank)
echo   [B] Bastler spawnen (Zement + Repair Kit) (NEU)
echo.
echo ------------------------------------------------------------
echo   SUPPORTER KLASSEN (2)
echo ------------------------------------------------------------
echo   [H] Healer spawnen
echo   [U] Builder spawnen
echo.
echo ------------------------------------------------------------
echo   SPEZIAL TESTS
echo ------------------------------------------------------------
echo   [T] Alle 12 Klassen spawnen (Test)
echo   [C] Klasse wechseln (change_class Test)
echo ------------------------------------------------------------
echo.
echo   [0] Beenden
echo.
set /p choice="Waehle einen Test (1-9, B/H/U/T/C, 0): "

if "%choice%"=="1" goto STONE_MINER
if "%choice%"=="2" goto IRON_MINER
if "%choice%"=="3" goto GOLD_MINER
if "%choice%"=="4" goto FARMER
if "%choice%"=="5" goto MUSHROOM_COLLECTOR
if "%choice%"=="6" goto WOOD_COLLECTOR
if "%choice%"=="7" goto COOK
if "%choice%"=="8" goto BLACKSMITH
if "%choice%"=="9" goto ALCHEMIST
if /i "%choice%"=="B" goto BASTLER
if /i "%choice%"=="H" goto HEALER
if /i "%choice%"=="U" goto BUILDER
if /i "%choice%"=="T" goto ALL_CLASSES
if /i "%choice%"=="C" goto CHANGE_CLASS
if "%choice%"=="0" goto END

echo Ungueltige Auswahl!
timeout /t 2 >nul
goto MENU

:STONE_MINER
cls
echo =======================================
echo   STONE MINER SPAWN TEST
echo =======================================
echo {"command":"spawn_worker","viewer_name":"TestViewer1","class":"stone_miner"} > "C:\Streaming\Code\minecraft server\chaos-commands\test_stone_miner.json"
echo [OK] Command gesendet: Stone Miner NPC
echo [OK] Erwarte: NPC spawnt in Village Core-Naehe
echo [OK] Erwarte: NPC-Name: TestViewer1 (Stein-Sammler)
echo.
timeout /t 3 >nul
goto MENU

:IRON_MINER
cls
echo =======================================
echo   IRON MINER SPAWN TEST
echo =======================================
echo {"command":"spawn_worker","viewer_name":"TestViewer2","class":"iron_miner"} > "C:\Streaming\Code\minecraft server\chaos-commands\test_iron_miner.json"
echo [OK] Command gesendet: Iron Miner NPC
echo [OK] Erwarte: NPC spawnt in Village Core-Naehe
echo [OK] Erwarte: NPC-Name: TestViewer2 (Eisen-Sammler)
echo.
timeout /t 3 >nul
goto MENU

:GOLD_MINER
cls
echo =======================================
echo   GOLD MINER SPAWN TEST
echo =======================================
echo {"command":"spawn_worker","viewer_name":"TestViewer3","class":"gold_miner"} > "C:\Streaming\Code\minecraft server\chaos-commands\test_gold_miner.json"
echo [OK] Command gesendet: Gold Miner NPC
echo [OK] Erwarte: NPC spawnt in Village Core-Naehe
echo [OK] Erwarte: NPC-Name: TestViewer3 (Gold-Sammler)
echo.
timeout /t 3 >nul
goto MENU

:FARMER
cls
echo =======================================
echo   FARMER SPAWN TEST
echo =======================================
echo {"command":"spawn_worker","viewer_name":"TestViewer4","class":"farmer"} > "C:\Streaming\Code\minecraft server\chaos-commands\test_farmer.json"
echo [OK] Command gesendet: Farmer NPC
echo [OK] Erwarte: NPC spawnt in Village Core-Naehe
echo [OK] Erwarte: NPC-Name: TestViewer4 (Bauer)
echo.
timeout /t 3 >nul
goto MENU

:MUSHROOM_COLLECTOR
cls
echo =======================================
echo   MUSHROOM COLLECTOR SPAWN TEST (NEU)
echo =======================================
echo {"command":"spawn_worker","viewer_name":"TestViewer5","class":"mushroom_collector"} > "C:\Streaming\Code\minecraft server\chaos-commands\test_mushroom_collector.json"
echo [OK] Command gesendet: Mushroom Collector NPC
echo [OK] Erwarte: NPC spawnt in Village Core-Naehe
echo [OK] Erwarte: NPC-Name: TestViewer5 (Pilz-Sammler)
echo [OK] Sammelt: 5 Pilze pro Zyklus
echo.
timeout /t 3 >nul
goto MENU

:WOOD_COLLECTOR
cls
echo =======================================
echo   WOOD COLLECTOR SPAWN TEST (NEU)
echo =======================================
echo {"command":"spawn_worker","viewer_name":"TestViewer6","class":"wood_collector"} > "C:\Streaming\Code\minecraft server\chaos-commands\test_wood_collector.json"
echo [OK] Command gesendet: Wood Collector NPC
echo [OK] Erwarte: NPC spawnt in Village Core-Naehe
echo [OK] Erwarte: NPC-Name: TestViewer6 (Holz-Sammler)
echo [OK] Sammelt: 10 Holz pro Zyklus
echo.
timeout /t 3 >nul
goto MENU

:COOK
cls
echo =======================================
echo   COOK SPAWN TEST
echo =======================================
echo {"command":"spawn_worker","viewer_name":"TestViewer7","class":"cook"} > "C:\Streaming\Code\minecraft server\chaos-commands\test_cook.json"
echo [OK] Command gesendet: Cook NPC
echo [OK] Erwarte: NPC spawnt in Village Core-Naehe
echo [OK] Erwarte: NPC-Name: TestViewer7 (Koch)
echo [OK] Rezept: 2 Nahrung -> 1 Essen
echo.
timeout /t 3 >nul
goto MENU

:BLACKSMITH
cls
echo =======================================
echo   BLACKSMITH SPAWN TEST
echo =======================================
echo {"command":"spawn_worker","viewer_name":"TestViewer8","class":"blacksmith"} > "C:\Streaming\Code\minecraft server\chaos-commands\test_blacksmith.json"
echo [OK] Command gesendet: Blacksmith NPC
echo [OK] Erwarte: NPC spawnt in Village Core-Naehe
echo [OK] Erwarte: NPC-Name: TestViewer8 (Schmied)
echo [OK] Rezepte: 5 Eisen -> 1 Ruestung, 5 Holz -> 5 Ammo
echo.
timeout /t 3 >nul
goto MENU

:ALCHEMIST
cls
echo =======================================
echo   ALCHEMIST SPAWN TEST
echo =======================================
echo {"command":"spawn_worker","viewer_name":"TestViewer9","class":"alchemist"} > "C:\Streaming\Code\minecraft server\chaos-commands\test_alchemist.json"
echo [OK] Command gesendet: Alchemist NPC
echo [OK] Erwarte: NPC spawnt in Village Core-Naehe
echo [OK] Erwarte: NPC-Name: TestViewer9 (Alchemist)
echo [OK] Rezept: 5 Pilze -> 1 Schadens-Trank (+25%% DMG)
echo.
timeout /t 3 >nul
goto MENU

:BASTLER
cls
echo =======================================
echo   BASTLER SPAWN TEST (NEU)
echo =======================================
echo {"command":"spawn_worker","viewer_name":"TestViewer10","class":"bastler"} > "C:\Streaming\Code\minecraft server\chaos-commands\test_bastler.json"
echo [OK] Command gesendet: Bastler NPC
echo [OK] Erwarte: NPC spawnt in Village Core-Naehe
echo [OK] Erwarte: NPC-Name: TestViewer10 (Bastler)
echo [OK] Rezepte: 5 Stein -> 2 Zement, 2 Gold -> 1 Repair Kit
echo.
timeout /t 3 >nul
goto MENU

:HEALER
cls
echo =======================================
echo   HEALER SPAWN TEST
echo =======================================
echo {"command":"spawn_worker","viewer_name":"TestViewer11","class":"healer"} > "C:\Streaming\Code\minecraft server\chaos-commands\test_healer.json"
echo [OK] Command gesendet: Healer NPC
echo [OK] Erwarte: NPC spawnt in Village Core-Naehe
echo [OK] Erwarte: NPC-Name: TestViewer11 (Heiler)
echo.
timeout /t 3 >nul
goto MENU

:BUILDER
cls
echo =======================================
echo   BUILDER SPAWN TEST
echo =======================================
echo {"command":"spawn_worker","viewer_name":"TestViewer12","class":"builder"} > "C:\Streaming\Code\minecraft server\chaos-commands\test_builder.json"
echo [OK] Command gesendet: Builder NPC
echo [OK] Erwarte: NPC spawnt in Village Core-Naehe
echo [OK] Erwarte: NPC-Name: TestViewer12 (Baumeister)
echo [OK] Benoetigt: Repair Kits fuer Reparaturen
echo.
timeout /t 3 >nul
goto MENU

:ALL_CLASSES
cls
echo =======================================
echo   ALLE 12 KLASSEN SPAWN TEST
echo DEBUG: Starting ALL_CLASSES & pause
echo =======================================
echo {"command":"spawn_worker","viewer_name":"TestAll1","class":"stone_miner"} > "C:\Streaming\Code\minecraft server\chaos-commands\test_all1.json"
echo {"command":"spawn_worker","viewer_name":"TestAll2","class":"iron_miner"} > "C:\Streaming\Code\minecraft server\chaos-commands\test_all2.json"
echo {"command":"spawn_worker","viewer_name":"TestAll3","class":"gold_miner"} > "C:\Streaming\Code\minecraft server\chaos-commands\test_all3.json"
echo {"command":"spawn_worker","viewer_name":"TestAll4","class":"farmer"} > "C:\Streaming\Code\minecraft server\chaos-commands\test_all4.json"
echo {"command":"spawn_worker","viewer_name":"TestAll5","class":"mushroom_collector"} > "C:\Streaming\Code\minecraft server\chaos-commands\test_all5.json"
echo DEBUG: Halfway there & pause
echo {"command":"spawn_worker","viewer_name":"TestAll6","class":"wood_collector"} > "C:\Streaming\Code\minecraft server\chaos-commands\test_all6.json"
echo {"command":"spawn_worker","viewer_name":"TestAll7","class":"cook"} > "C:\Streaming\Code\minecraft server\chaos-commands\test_all7.json"
echo {"command":"spawn_worker","viewer_name":"TestAll8","class":"blacksmith"} > "C:\Streaming\Code\minecraft server\chaos-commands\test_all8.json"
echo {"command":"spawn_worker","viewer_name":"TestAll9","class":"alchemist"} > "C:\Streaming\Code\minecraft server\chaos-commands\test_all9.json"
echo {"command":"spawn_worker","viewer_name":"TestAll10","class":"bastler"} > "C:\Streaming\Code\minecraft server\chaos-commands\test_all10.json"
echo {"command":"spawn_worker","viewer_name":"TestAll11","class":"healer"} > "C:\Streaming\Code\minecraft server\chaos-commands\test_all11.json"
echo {"command":"spawn_worker","viewer_name":"TestAll12","class":"builder"} > "C:\Streaming\Code\minecraft server\chaos-commands\test_all12.json"
echo [OK] Commands gesendet: Alle 12 NPC-Klassen
echo [OK] Erwarte: 12 NPCs spawnen in Village Core-Naehe
echo [OK] Erwarte: Namen: TestAll1 bis TestAll12
echo.
echo Sammler (6): Stein, Eisen, Gold, Bauer, Pilz, Holz
echo Verarbeiter (4): Koch, Schmied, Alchemist, Bastler
echo Supporter (2): Heiler, Baumeister
echo.
pause
timeout /t 5 >nul
goto MENU

:CHANGE_CLASS
cls
echo =======================================
echo   KLASSE WECHSELN TEST
echo =======================================
echo {"command":"change_class","viewer_name":"TestViewer1","new_class":"farmer"} > "C:\Streaming\Code\minecraft server\chaos-commands\test_change_class.json"
echo [OK] Command gesendet: Klasse wechseln (Stone Miner -> Farmer)
echo [OK] Erwarte: NPC TestViewer1 wechselt zu Farmer-Klasse
echo [OK] Hinweis: 60-Minuten Cooldown wird automatisch geprueft
echo.
timeout /t 3 >nul
goto MENU

:END
cls
echo ============================================================
echo         TEST BEENDET - VIELEN DANK FUER'S TESTEN!
echo ============================================================
echo.
echo Die Test-JSON-Dateien wurden erstellt in:
echo C:\Streaming\Code\minecraft server\chaos-commands\
echo.
echo ============================================================
echo   KLASSEN UEBERSICHT (12 Total)
echo ============================================================
echo.
echo   SAMMLER (6):
echo   - Stone Miner (Stein-Sammler) - 10 Stein/Zyklus
echo   - Iron Miner (Eisen-Sammler) - 5 Eisen/Zyklus
echo   - Gold Miner (Gold-Sammler) - 3 Gold/Zyklus
echo   - Farmer (Bauer) - 15 Nahrung/Zyklus
echo   - Mushroom Collector (Pilz-Sammler) - 5 Pilze/Zyklus
echo   - Wood Collector (Holz-Sammler) - 10 Holz/Zyklus
echo.
echo   VERARBEITER (4):
echo   - Cook (Koch) - 2 Nahrung -> 1 Essen
echo   - Blacksmith (Schmied) - 5 Eisen -> 1 Ruestung, 5 Holz -> 5 Ammo
echo   - Alchemist - 5 Pilze -> 1 Schadens-Trank
echo   - Bastler - 5 Stein -> 2 Zement, 2 Gold -> 1 Repair Kit
echo.
echo   SUPPORTER (2):
echo   - Healer (Heiler) - Heilt verletzte NPCs
echo   - Builder (Baumeister) - Repariert Mauern (braucht Repair Kits)
echo.
pause
