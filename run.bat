@echo off
rem NextStop - compile and start the website
cd /d "%~dp0"
if exist out rmdir /s /q out
mkdir out
javac --release 17 -d out src\smarttransit\*.java
if errorlevel 1 ( echo Compile failed. Is JDK 17 or later installed? & pause & exit /b 1 )
java -cp out smarttransit.Main
pause
