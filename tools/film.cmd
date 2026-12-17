@echo off
rem Filme un scénario et monte la vidéo. Usage : tools\film.cmd <scenario>, depuis la session ouverte du PC.
cd /d "%~dp0.."
call gradlew.bat :space-example:runClient -PfilmScenario=%1 %2 || exit /b 1
findstr /b "ok:" space-example\run\film\done.txt || (type space-example\run\film\done.txt & exit /b 2)
if not exist build\films mkdir build\films
ffmpeg -y -loglevel error -framerate 30 -i space-example\run\film\frames\f%%05d.png -c:v libx264 -preset slow -crf 20 -pix_fmt yuv420p build\films\%1.mp4 || exit /b 3
echo video: build\films\%1.mp4
