@echo off
set VERSION=8.13
set BASE=%USERPROFILE%\.gradle\pilotnav-gradle
set DIST=%BASE%\gradle-%VERSION%
if not exist "%DIST%\bin\gradle.bat" (
  if not exist "%BASE%" mkdir "%BASE%"
  powershell -NoProfile -ExecutionPolicy Bypass -Command "$zip=Join-Path $env:TEMP 'pilotnav-gradle.zip'; Invoke-WebRequest -Uri 'https://services.gradle.org/distributions/gradle-%VERSION%-bin.zip' -OutFile $zip; Expand-Archive -Path $zip -DestinationPath '%BASE%' -Force"
)
call "%DIST%\bin\gradle.bat" %*
