@echo off
rem Build and run the Huffman compressor.  Usage: run.bat [port]
rem Database: set DB_URL / DB_USER / DB_PASS (or edit config.properties). Without them, files in data\ are used.
cd /d "%~dp0"
if not exist out mkdir out
javac -cp "lib/*" -d out src\huffman\*.java || exit /b 1
set PORT=%1
if "%PORT%"=="" set PORT=8000
java -cp "out;lib/*" huffman.Server %PORT%

