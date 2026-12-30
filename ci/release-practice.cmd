@echo off
rem For a double click on Windows: the dry run of a release, see release-practice.sh.
set "bash=%ProgramFiles%\Git\bin\bash.exe"
if exist "%bash%" goto start
echo Git Bash is not here: "%bash%"
echo Install Git for Windows at its usual place: https://gitforwindows.org
pause
exit /b 2
:start
rem One line, because the script can get a newer version of this file while it runs.
"%bash%" --login "%~dp0release-practice.sh" %* & pause & exit /b
