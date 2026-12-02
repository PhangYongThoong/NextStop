#!/bin/sh
# Put the demo data back to its starting state (stop the program first)
cd "$(dirname "$0")" || exit 1
cp seed/*.txt data/
rm -f data/ai_log.txt data/route_report.txt
echo "Demo data reset."
