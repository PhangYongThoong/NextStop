#!/bin/sh
# NextStop - compile and start the web server for the phone app and admin website
cd "$(dirname "$0")" || exit 1
rm -rf out && mkdir -p out
javac --release 17 -d out src/smarttransit/*.java || { echo "Compile failed. Is JDK 17 or later installed?"; exit 1; }
java -cp out smarttransit.Main web
