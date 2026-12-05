#!/usr/bin/env bash
set -euo pipefail

# Usage: ./tools/measure-frames.sh [pkg_suffix] [output_file]
# Example: ./tools/measure-frames.sh "" artifacts/motion-feel-2026-12-04/debug-baseline.txt
# Example: ./tools/measure-frames.sh ".benchmark" artifacts/motion-feel-2026-12-04/benchmark-baseline.txt

PKG_SUFFIX="${1:-}"
OUT_FILE="${2:-frame-metrics.txt}"
PKG="com.example.cathousemerge${PKG_SUFFIX}"
ACTIVITY="com.example.cathousemerge.MainActivity"

mkdir -p "$(dirname "$OUT_FILE")"

echo "=== Measuring Cold Start (3 runs) for $PKG ==="
{
    echo "# Package: $PKG"
    echo "# Date: $(date -u '+%Y-%m-%dT%H:%M:%SZ')"
    echo ""
    echo "## Cold Start TotalTime (ms)"
} > "$OUT_FILE"

for i in 1 2 3; do
    adb shell am force-stop "$PKG"
    sleep 1
    START_OUT=$(adb shell am start -W -n "$PKG/$ACTIVITY")
    TOTAL_TIME=$(echo "$START_OUT" | grep -E "TotalTime:" | awk '{print $2}' | tr -d '\r')
    echo "Run $i TotalTime: ${TOTAL_TIME} ms"
    echo "Run $i: ${TOTAL_TIME} ms" >> "$OUT_FILE"
done

echo ""
echo "=== Resetting gfxinfo for $PKG ==="
adb shell dumpsys gfxinfo "$PKG" reset > /dev/null

echo "现在请按固定流程操作 60 秒，完成后按回车键继续..."
read -r

GFX_OUT=$(adb shell dumpsys gfxinfo "$PKG")
{
    echo ""
    echo "## gfxinfo summary"
    echo "$GFX_OUT" | grep -E "Janky frames|50th percentile|90th percentile|95th percentile|99th percentile|Total frames rendered" || true
    echo ""
    echo "## Full gfxinfo"
    echo "$GFX_OUT"
} >> "$OUT_FILE"

echo ""
echo "=== Frame Metrics Summary ==="
echo "$GFX_OUT" | grep -E "Total frames rendered|Janky frames|50th percentile|90th percentile|95th percentile|99th percentile" || true
echo "Saved full output to $OUT_FILE"
