@echo off
rem Backup stock flash of ZKC21V to backup\\
@rem no setlocal here: keep the JLink path found by find_jlink.bat
pushd %~dp0..\..
if not exist backup mkdir backup
if exist backup\zkc21v-app-0x404000.bin (
    echo Backup already exists. Move it to a safe location before taking another backup.
    popd
    exit /b 1
)
call "%~dp0find_jlink.bat" || (popd & exit /b 1)
"%JL%" -Device OM6626 -If SWD -Speed 4000 -AutoConnect 1 -CommanderScript firmware\jlink\backup_21v.jlink
popd
