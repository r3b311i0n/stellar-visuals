#!/bin/sh
# Films damaged and exploding ships, because smoke and fire have to be judged in motion. Usage: tools/film.sh output.mp4 scene [scene...], up to four side by side
# Example: TILE=480 tools/film.sh out.mp4 hurt:eagle:film6:vanilla:moves hurt:eagle:film6:ours:moves
# TILE=720 tools/film.sh out.mp4 flare:yellow:film8x5:ours:life20 (8 seconds of film for 40 of the game, the whole life of a flare)
# TILE=360 tools/film.sh out.mp4 orbit:duzahk1:film12x20:ours:slow20 (one orbit of Aka Mainyu. Films this long need small tiles, or Java runs out of memory)
# LABELS="the game|ours" writes a line above each.
# "film6" stands for six seconds with 30 pictures each, whole seconds only. Only hurt:, boom:, pop:, beam:, shield:, jump:, hole:, flare:, sun:, pulsar:, gas:, comet:, shade: and orbit: scenes can be filmed. Needs ffmpeg on the PATH.
out=$1
shift
here=$(dirname "$0")
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
n=0
inputs=
for scene in "$@"; do
	COLS=10 sh "$here/preview.sh" "$(cygpath -m "$work")/$n.png" "$scene" > "$work/$n.log" 2>&1 &
	inputs="$inputs $n"
	n=$((n + 1))
done
wait
files=
filter=
row=
for i in $inputs; do
	[ -f "$work/$i.png" ] || { cat "$work/$i.log"; exit 1; }
	count=$(echo "$@" | cut -d' ' -f$((i + 1)) | sed 's/.*:film\([0-9]*\).*/\1/')
	files="$files -i $work/$i.png"
	label=$(echo "$LABELS" | cut -d'|' -f$((i + 1)))
	[ -n "$label" ] && label=",drawtext=fontfile='C\:/Windows/Fonts/arial.ttf':text='$label':x=10:y=8:fontsize=20:fontcolor=white:box=1:boxcolor=black@0.5:boxborderw=4"
	filter="$filter[$i:v]untile=10x$((count * 3)),setpts=N/30/TB$label[v$i];"
	row="$row[v$i]"
done
[ $n -gt 1 ] && filter="$filter${row}hstack=inputs=$n[v]" || filter="${filter}[v0]null[v]"
ffmpeg -y -loglevel error $files -filter_complex "$filter" -map "[v]" -r 30 -c:v libx264 -crf 16 -pix_fmt yuv420p "$out" && echo "Wrote $out"
