@echo off
REM NextStop - download (pull) teammates' latest changes from GitHub.
REM Double-click this file BEFORE you start editing.

title NextStop - Pull from GitHub
cd /d "%~dp0"

echo ============================================
echo  NextStop - Get latest from GitHub
echo ============================================
echo.

REM Use Git from its usual install folder, or from PATH if it is somewhere else
set GIT="C:\Program Files\Git\cmd\git.exe"
if not exist %GIT% set GIT=git

%GIT% pull --ff-only
if errorlevel 1 (
    echo.
    echo Pull failed - this usually means YOU have unsaved local changes
    echo that would clash with the downloaded ones.
    echo.
    echo Fix: run git-push.bat first to save your work, then run this again.
    pause
    exit /b 1
)

echo.
echo ============================================
echo  Up to date! Latest changes downloaded.
echo ============================================
pause
exit /b 0
