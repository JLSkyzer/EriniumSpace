@echo off
rem Le scenario « serveur » : le client rejoint un serveur dedie deja lance sur ce PC, port 25597.
call "%~dp0film.cmd" serveur "-PfilmServer=127.0.0.1:25597"
