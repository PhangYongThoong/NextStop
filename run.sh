#!/bin/sh
# NextStop - compile and show the start menu (GUI / text menu / web server)
cd "$(dirname "$0")" || exit 1
mkdir -p out
javac --release 17 -d out src/smarttransit/*.java src/nextstop/*.java || { echo "Compile failed. Is JDK 17 or later installed?"; exit 1; }
java -cp out smarttransit.Main
