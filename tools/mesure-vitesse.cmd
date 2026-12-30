@echo off
rem Mesure le vol dans le vide a 350, 500, 1000 et 2000 m/s, client a bord, sans images. Resultat : lignes [vitesse].
rem Usage : tools\mesure-vitesse.cmd [passes, 3] [scenario], depuis la session ouverte du PC.
cd /d "%~dp0.."
set PASSES=%1
if "%PASSES%"=="" set PASSES=3
set SCENARIO=%2
if "%SCENARIO%"=="" set SCENARIO=vitesse-mesure
for /l %%i in (1,1,%PASSES%) do (
  call gradlew.bat :space-example:runClient -PfilmScenario=%SCENARIO% || exit /b 1
  echo pass %%i %SCENARIO%
  type space-example\run\film\done.txt
  echo.
  findstr /c:"[vitesse]" space-example\run\film\logs\latest.log
  findstr /c:"moved too quickly" /c:"moved wrongly" /c:"E-1011" space-example\run\film\logs\latest.log
)
exit /b 0
