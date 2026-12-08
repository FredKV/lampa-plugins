#!/bin/sh
# Builds dist/NeTaMova.exe with MinGW-w64 (apt install mingw-w64) and runs the core tests.
set -e
cd "$(dirname "$0")"
[ -f src/lang_data.h ] || python3 tools/gen_data.py      # needs: pip install wordfreq
gcc -O2 -o /tmp/ls_test tests/test_core.c src/core.c && /tmp/ls_test > /tmp/ls_test.log || { cat /tmp/ls_test.log; exit 1; }
tail -1 /tmp/ls_test.log
x86_64-w64-mingw32-windres res/app.rc -O coff -o /tmp/ls_res.o
x86_64-w64-mingw32-gcc -O2 -s -municode -mwindows -static -Wall -Wextra -Wno-unused-parameter \
    -o dist/NeTaMova.exe src/main.c src/core.c src/lists.c src/ui.c /tmp/ls_res.o -luser32 -lshell32 -lgdi32 -ladvapi32 -lole32 -luuid -lgdiplus -lcomctl32
ls -l dist/NeTaMova.exe
