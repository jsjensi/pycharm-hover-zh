@echo off
setlocal
title HoverZH - Local Ollama
set "OLLAMA_HOST=127.0.0.1:11434"
set "OLLAMA_NO_CLOUD=1"
echo Keep this window open while using HoverZH. Press Ctrl+C to stop.
if exist "%LOCALAPPDATA%\Programs\Ollama\ollama.exe" (
    "%LOCALAPPDATA%\Programs\Ollama\ollama.exe" serve
) else (
    ollama.exe serve
)
if errorlevel 1 (
    echo If Ollama is already running, close this window and try hovering in PyCharm.
    pause
)
endlocal
