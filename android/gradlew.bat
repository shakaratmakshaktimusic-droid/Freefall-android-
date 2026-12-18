@echo off
setlocal
set DIRNAME=%~dp0
set WRAPPER_JAR=%DIRNAME%gradle\wrapper\gradle-wrapper.jar
if not exist "%WRAPPER_JAR%" (
  where gradle >nul 2>nul && (gradle %* & exit /b %errorlevel%)
  echo gradle-wrapper.jar not present; open android\ in Android Studio or run: gradle wrapper --gradle-version 8.10.2
  exit /b 1
)
java -Xmx64m -Xms64m -jar "%WRAPPER_JAR%" %*
