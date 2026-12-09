@echo off
cd /d "%~dp0"
chcp 65001 >nul
set JAVA_TOOL_OPTIONS=-Dfile.encoding=UTF-8 -Dstdout.encoding=UTF-8 -Dstderr.encoding=UTF-8

if not exist ".env" (
  echo ERROR: .env file not found in project folder.
  echo Copy .env.example to .env and fill in your settings.
  pause
  exit /b 1
)

rem Run only PostgreSQL in Docker; the bot itself will run locally under Maven.
docker compose stop task-manager-bot >nul 2>&1
docker compose up -d --wait postgres
if errorlevel 1 (
  echo ERROR: Could not start PostgreSQL. Check Docker Desktop and .env.
  pause
  exit /b 1
)

mvn.cmd clean compile exec:java
pause
