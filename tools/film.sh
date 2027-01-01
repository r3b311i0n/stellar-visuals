#!/bin/sh
# Films effects, because smoke, gas and light have to be judged in motion. Usage: tools/film.sh output.mp4 scene [scene...], up to four side by side
# Example: TILE=480 tools/film.sh out.mp4 hurt:eagle:film6:vanilla:moves hurt:eagle:film6:ours:moves
# TILE=720 tools/film.sh out.mp4 flare:yellow:film8x5:ours:life20 (8 seconds of film for 40 of the game, the whole life of a flare)
# TILE=360 tools/film.sh out.mp4 orbit:duzahk1:film12x20:ours:slow20 (one orbit of Aka Mainyu)
# LABELS="the game|ours" writes a line above each.
# "film6" stands for six seconds with 30 pictures each, whole seconds only. Only hurt:, beam:, shield:, jump:, hole:, flare:, sun:, pulsar:, gas:, comet:, shade: and orbit: scenes can be filmed. Needs ffmpeg on the PATH.
out=$1
shift
here=$(dirname "$0")
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
n=0
inputs=
for scene in "$@"; do
	{ sh "$here/preview.sh" "$(cygpath -m "$work")/$n.raw" "$scene" > "$work/$n.log" 2>&1 || rm -f "$work/$n.raw"; } &
	inputs="$inputs $n"
	n=$((n + 1))
done
wait
files=
filter=
row=
for i in $inputs; do
	[ -f "$work/$i.raw" ] || { cat "$work/$i.log"; exit 1; }
	files="$files -f rawvideo -pix_fmt rgb24 -s ${TILE:-480}x${TILE:-480} -r 30 -i $work/$i.raw"
	label=$(echo "$LABELS" | cut -d'|' -f$((i + 1)))
	[ -n "$label" ] && label=",drawtext=fontfile='C\:/Windows/Fonts/arial.ttf':text='$label':x=10:y=8:fontsize=20:fontcolor=white:box=1:boxcolor=black@0.5:boxborderw=4"
	filter="$filter[$i:v]vflip$label[v$i];"
	row="$row[v$i]"
done
[ $n -gt 1 ] && filter="$filter${row}hstack=inputs=$n[v]" || filter="${filter}[v0]null[v]"
ffmpeg -y -loglevel error $files -filter_complex "$filter" -map "[v]" -r 30 -c:v libx264 -crf 16 -pix_fmt yuv420p "$out" && echo "Wrote $out"
