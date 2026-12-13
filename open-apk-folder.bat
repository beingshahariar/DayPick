@echo off
if not exist "%~dp0dist" mkdir "%~dp0dist"
explorer.exe "%~dp0dist"
