@echo off
REM NextStop - save (commit) and upload (push) all changes to GitHub.
REM Double-click this file after you finish editing anything.

title NextStop - Push to GitHub
cd /d "%~dp0"

echo ============================================
echo  NextStop - Push changes to GitHub
echo ============================================
echo.

REM Use Git from its usual install folder, or from PATH if it is somewhere else
set GIT="C:\Program Files\Git\cmd\git.exe"
if not exist %GIT% set GIT=git

REM 1. Is there anything to save?
%GIT% status --porcelain > nul 2>&1
if errorlevel 1 goto notarepo
%GIT% diff --quiet && %GIT% diff --cached --quiet && %GIT% ls-files --others --exclude-standard | findstr . > nul
if errorlevel 1 (
    echo Nothing new to save - your work is already on GitHub.
    echo.
    echo Still checking GitHub for teammates' changes...
    %GIT% pull --ff-only
    goto done
)

REM 2. Show what changed
echo Changes found:
%GIT% status --short
echo.

REM 3. Ask for a short description
set /p MSG=Describe what you changed (e.g. "fixed booking ETA"): 
if "%MSG%"=="" set MSG=Update project files

REM 4. Save and upload
%GIT% add -A
%GIT% commit -m "%MSG%"
if errorlevel 1 (
    echo.
    echo Could not save. Read the message above.
    pause
    exit /b 1
)
%GIT% pull --rebase
%GIT% push
if errorlevel 1 (
    echo.
    echo Push failed. Common causes:
    echo  - Not signed in: a sign-in window should appear, or run: gh auth login
    echo  - Teammate pushed first: run this script again, then push again
    pause
    exit /b 1
)

:done
echo.
echo ============================================
echo  Done! Everything is saved on GitHub.
echo  Repository:
%GIT% remote get-url origin
echo ============================================
pause
exit /b 0

:notarepo
echo This folder is not a git repository - run this from the project folder.
pause
exit /b 1
