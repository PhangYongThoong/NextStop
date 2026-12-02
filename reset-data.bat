@echo off
rem Put the demo data back to its starting state (stop the program first)
cd /d "%~dp0"
copy /Y seed\*.txt data\ >nul
del /Q data\ai_log.txt data\route_report.txt 2>nul
echo Demo data reset.
pause
