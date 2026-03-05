@echo off
REM Test-Skript fuer Speed-Modus (TickRateManager)
REM Aktiviere erst: /chaos speed on

SET BASE_DIR=C:\Streaming\Minecraft\server

echo [TEST] Level 1: 10 TPS (chat_speed=1)
echo {"duration_hours":1,"viewers":20,"chat_speed":1,"likes":5,"subs":0,"donations_euros":0,"timestamp":"2026-01-01T12:00:00"} > "%BASE_DIR%\chaos-input.json"
echo Wartet 12 Sekunden...
timeout /t 12 /nobreak > nul

echo [TEST] Level 2: 20 TPS (chat_speed=3, normal)
echo {"duration_hours":1,"viewers":20,"chat_speed":3,"likes":5,"subs":0,"donations_euros":0,"timestamp":"2026-01-01T12:00:12"} > "%BASE_DIR%\chaos-input.json"
echo Wartet 12 Sekunden...
timeout /t 12 /nobreak > nul

echo [TEST] Level 3: ~30 TPS (chat_speed=8)
echo {"duration_hours":1,"viewers":20,"chat_speed":8,"likes":5,"subs":0,"donations_euros":0,"timestamp":"2026-01-01T12:00:24"} > "%BASE_DIR%\chaos-input.json"
echo Wartet 12 Sekunden...
timeout /t 12 /nobreak > nul

echo [TEST] Level 4: 40 TPS (chat_speed=15)
echo {"duration_hours":1,"viewers":20,"chat_speed":15,"likes":5,"subs":0,"donations_euros":0,"timestamp":"2026-01-01T12:00:36"} > "%BASE_DIR%\chaos-input.json"
echo Wartet 12 Sekunden...
timeout /t 12 /nobreak > nul

echo [TEST] Zurueck auf normal (chat_speed=3)
echo {"duration_hours":1,"viewers":20,"chat_speed":3,"likes":5,"subs":0,"donations_euros":0,"timestamp":"2026-01-01T12:00:48"} > "%BASE_DIR%\chaos-input.json"

echo Fertig! Deaktiviere mit: /chaos speed off
