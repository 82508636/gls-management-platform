@echo off
docker compose -f "%~dp0..\compose.yaml" -f "%~dp0..\compose.dev.yaml" %*

