#!/bin/sh
# Draws the pictures of the watch face again and writes its document, after a change to the scene, Vista or FaceDocument.
set -e
cd "$(dirname "$0")/../.."
res="$PWD/face/src/main/res"
icons="$PWD/tools/face/icons"
${GRADLE:-./gradlew} :wear:testDebugUnitTest --tests '*FacePieces*' -Ptarn.face="$res" "$@"
python3 tools/face/render.py "$res" "$res/drawable-nodpi/preview.png" --time 19:28 --slots '{
  "1": {"type": "SHORT_TEXT", "TEXT": "72", "MONOCHROMATIC_IMAGE": "'"$icons"'/heart.png"},
  "2": {"type": "RANGED_VALUE", "TEXT": "8432", "MONOCHROMATIC_IMAGE": "'"$icons"'/steps.png", "RANGED_VALUE_VALUE": 8432, "RANGED_VALUE_MIN": 0, "RANGED_VALUE_MAX": 10000},
  "3": {"type": "GOAL_PROGRESS", "MONOCHROMATIC_IMAGE": "'"$icons"'/bolt.png", "GOAL_PROGRESS_VALUE": 31, "GOAL_PROGRESS_TARGET_VALUE": 50},
  "4": {"type": "SHORT_TEXT", "TEXT": "1846", "TITLE": "kcal"}
}'
