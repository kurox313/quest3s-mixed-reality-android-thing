@echo off
rem Starts the Roomtop preview and opens it in your browser. Needs Node.js 20 or newer.
cd /d "%~dp0.."
where node >nul 2>nul || (echo Node.js is not installed. Get it from https://nodejs.org & pause & exit /b 1)
start "" http://localhost:5180
node preview\server.mjs
pause
