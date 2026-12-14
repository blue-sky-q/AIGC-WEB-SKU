#!/bin/sh
cd "$(dirname "$0")" || exit 1
if [ -x ../.venv/bin/python ]; then
  ../.venv/bin/python -X utf8 run.py "$@"
else
  python3 -X utf8 run.py "$@"
fi
code=$?
printf '\n按回车关闭窗口。'
read -r reply
exit "$code"
