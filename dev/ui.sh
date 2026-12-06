#!/usr/bin/env bash
# Dev helper: list visible texts with tap coordinates, or tap an element by text.
A="$(dirname "$0")/../.emulator-sdk/libexec/android-sdk/platform-tools/adb"
dump() { "$A" exec-out uiautomator dump /dev/tty 2>/dev/null | python3 -c '
import sys,re
x=sys.stdin.read()
for m in re.finditer(r"<node [^>]*>", x):
  n=m.group(0)
  t=re.search(r" text=\"([^\"]*)\"",n).group(1); d=re.search(r"content-desc=\"([^\"]*)\"",n).group(1)
  b=list(map(int,re.findall(r"\d+",re.search(r"bounds=\"([^\"]*)\"",n).group(1))))
  if t or d: print(f"{(b[0]+b[2])//2},{(b[1]+b[3])//2}\t{t or d!r}")
'; }
case "$1" in
  dump) dump ;;
  tap) xy=$(dump | awk -F'\t' -v s="$2" 'index($2,s){print $1; exit}'); [ -z "$xy" ] && { echo "not found: $2"; exit 1; }; "$A" shell input tap ${xy/,/ } ;;
esac
