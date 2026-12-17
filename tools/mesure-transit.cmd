@echo off
rem Joue le scenario transit sans prise d'images, pour mesurer les durees. Resultat dans run\film\logs.
cd /d "%~dp0.."
call gradlew.bat :space-example:runClient -PfilmScenario=transit-mesure || exit /b 1
findstr /c:"[transit]" space-example\run\film\logs\latest.log
