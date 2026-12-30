#!/bin/bash
# Makes the pictures and clips of README.md in docs/images, with the same scenes as tools/preview.sh. Build first. Needs ffmpeg and Python with Pillow on the PATH.
# Usage: bash tools/readme_media.sh          all of them, JOBS=6 at the same time
#        bash tools/readme_media.sh storms   only those with these names. OUT=folder writes them somewhere else, for drafts
# Clips are animated WebP files, because GitHub shows those in a README, but no MP4 files from the repository.
here=$(cd "$(dirname "$0")" && pwd)
OUT=${OUT:-$here/../docs/images}
JOBS=${JOBS:-6}
mkdir -p "$OUT"
OUT=$(cygpath -m "$(cd "$OUT" && pwd)")
work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
wanted=" $* "
running=0 failed=0
WITHOUT="Without Stellar Visuals"
BOTH="$WITHOUT|With Stellar Visuals"

# Plain pictures into an animated WebP. Every picture is stored whole (kmax=1): with only the differences, blocky ghosts stay in dark areas.
PACK='import sys
from PIL import Image
out, wide, high, quality = sys.argv[1], *map(int, sys.argv[2:])
raw, size = sys.stdin.buffer.read(), wide * high * 3
all = [Image.frombytes("RGB", (wide, high), raw[i:i + size]) for i in range(0, len(raw), size)]
all[0].save(out, save_all=True, append_images=all[1:], duration=50, loop=0, quality=quality, method=4, kmin=0, kmax=1)'

chosen() {
	[ "$wanted" = "  " ] && return 0
	case "$wanted" in *" $1 "*) return 0 ;; esac
	return 1
}

# A line of white text on a dark box, for the filters of ffmpeg.
text() {
	echo "drawtext=fontfile='C\:/Windows/Fonts/arial.ttf':text='$1':x=$2:y=$3:fontsize=18:fontcolor=white:box=1:boxcolor=black@0.5:boxborderw=4"
}

render() { # picture, columns, size of a tile, scenes
	png=$1 columns=$2 tile=$3
	shift 3
	COLS=$columns TILE=$tile sh "$here/preview.sh" "$png" "$@" > "$png.log" 2>&1 || { cat "$png.log"; return 1; }
}

# still name columns tile across|down "label|label" scene...    The labels stand above the columns or beside the rows, one after the other.
still() {
	chosen "$1" || return 0
	(
		name=$1 columns=$2 tile=$3 way=$4 labels=$5
		shift 5
		png=$(cygpath -m "$work")/$name.png
		render "$png" "$columns" "$tile" "$@" || exit 1
		filter=null
		i=0
		while label=$(echo "$labels|" | cut -d'|' -f$((i + 1))); [ -n "$label" ]; do
			if [ "$way" = across ]; then filter="$filter,$(text "$label" $((i * tile + 10)) 8)"; else filter="$filter,$(text "$label" 10 $((i * tile + 8)))"; fi
			i=$((i + 1))
		done
		ffmpeg -y -loglevel error -i "$png" -vf "$filter" -c:v libwebp -q:v 88 -compression_level 6 "$OUT/$name.webp" && echo "$name.webp $(($(wc -c < "$OUT/$name.webp") / 1024)) KB"
	) &
	wait_for_place
}

# clip name tile from:seconds[:speed] "label|label" scene...    One scene for each column, in each {} stands for the time.
# Scenes of film.sh have "film3" instead, and "film" in the place of from:seconds. 20 pictures a second.
clip() {
	chosen "$1" || return 0
	(
		name=$1 tile=$2 time=$3 labels=$4
		shift 4
		n=0 files= filter= row= start=$(date +%s)
		for scene in "$@"; do
			png=$(cygpath -m "$work")/$name-$n.png
			if [ "$time" = film ]; then
				rate=30
				count=$(($(echo "$scene" | sed 's/.*:film\([0-9]*\).*/\1/') * 30))
				render "$png" 10 "$tile" "$scene" || exit 1
			else
				rate=20
				moments=$(echo "$time" | awk -F: '{s = $3 ? $3 : 1; for (i = 0; i < $2 * 20; i++) printf "%.3f ", $1 + i / 20 * s}')
				count=$(echo $moments | wc -w)
				scenes=
				for t in $moments; do scenes="$scenes $(echo "$scene" | sed "s/{}/$t/g")"; done
				render "$png" 10 "$tile" $scenes || exit 1
			fi
			files="$files -i $png"
			label=$(echo "$labels" | cut -d'|' -f$((n + 1)))
			filter="$filter[$n:v]untile=10x$(((count + 9) / 10)),setpts=N/$rate/TB,$([ -n "$label" ] && text "$label" 10 8 || echo null)[v$n];"
			row="$row[v$n]"
			n=$((n + 1))
		done
		[ $n -gt 1 ] && filter="$filter${row}hstack=inputs=$n,fps=20[v]" || filter="$filter[v0]fps=20[v]"
		wide=$((tile * n))
		ffmpeg -loglevel error $files -filter_complex "$filter" -map "[v]" -frames:v $((count * 20 / rate)) -f rawvideo -pix_fmt rgb24 - | python -c "$PACK" "$OUT/$name.webp" $wide "$tile" "${QUALITY:-75}" \
			&& echo "$name.webp $(($(wc -c < "$OUT/$name.webp") / 1024)) KB, $(($(date +%s) - start)) s"
	) &
	wait_for_place
}

# At most JOBS at the same time.
wait_for_place() {
	running=$((running + 1))
	[ $running -lt "$JOBS" ] && return
	wait -n || failed=1
	running=$((running - 1))
}

# Stars
clip star-surfaces 480 film "$BOTH" sun:yellow:film4:game:radius600 sun:yellow:film4:ours:radius600
clip star-unknown-skies 480 film "$BOTH" sun:orange:film4:game:us-CustomOrange:radius600 sun:orange:film4:ours:us-CustomOrange:radius600
clip star-kinds 320 film "Red giant|White star|Brown dwarf" sun:red:film4:ours:radius400 sun:white:film4:ours:radius400 sun:brown:film4:ours:radius400
clip solar-flares 480 film "$BOTH" flare:yellow:film6x6:game:life18 flare:yellow:film6x6:ours:life18
HOLE=0.2:size0.25:flies10@2:past0:sky-US_background142
clip black-holes 320 film "$WITHOUT|With, most black holes|With, a rare Gargantua" hole:purple:film4:game:$HOLE hole:purple:film4:ours:$HOLE hole:gargantua:film4:ours:$HOLE
clip gas-streams 480 film "$BOTH" gas:blue_giant-1188+black_hole-170@3170:film4:game:gap:0.15 gas:blue_giant-1188+black_hole-170@3170:film4:ours:gap:0.15
clip ion-storms 480 film "$BOTH" orbit:duzahk1:film4:game:nomark:0.38 orbit:duzahk1:film4:ours:nomark:0.38
clip neutron-stars 480 0:4 "$BOTH" pulsar:200:{}:game:0.4 pulsar:200:{}:ours:0.4

# Planets
still giants 5 240 down "$WITHOUT|With Stellar Visuals" giant:gas_giant giant:US_gas_giantB giant:ice_giant giant:US_gas_giant giant:US_fluorescent \
	giant:cream giant:rust giant:blue giant:azure giant:fluorescent giant:gold giant:storm giant:grey giant:pale giant:brown
clip giant-clouds 480 0:4:20 "Drifting clouds, 20 times as fast" giant:storm:live{}
still city-lights 2 480 across "$BOTH" city:jangala:vanilla:turn180:h0.2 city:jangala:ours:turn180:h0.2 city:chicomoztoc:vanilla:turn180:h0.2 city:chicomoztoc:ours:turn180:h0.2
FAMILY=yellow-775@-5878,-5127/gas_giant-300@0,0/cryovolcanic-100@-57,638,20/rings=ice2@920+dust2@920
clip shadows 480 film "$BOTH" shade:$FAMILY:film6x10:game:0.36:look300,260 shade:$FAMILY:film6x10:ours:0.36:look300,260
clip magnetic-fields 480 0:4:2 "$BOTH" field:air:{}:vanilla:0.8:storm field:air:{}:ours:0.8:storm:aurora
clip magnetic-ropes 480 9.5:5 "$BOTH" field:star:{}:vanilla:0.8:storm0-30-1 field:star:{}:ours:0.8:storm0-30-1
clip auroras 480 0:4:2 "$BOTH" field:air:{}:vanilla:1.4:from200:h0.2:pitch40 field:air:{}:ours:1.4:from200:h0.2:pitch40:aurora

# Space
still asteroids 2 480 across "$BOTH" rocks:campaign-old rocks:campaign rocks:combat-old rocks:combat
still rings 2 480 across "$BOTH" rings:dust2@1800+ice1@2100:vanilla:0.8 rings:dust2@1800+ice1@2100:ours:0.8
still nebulas 2 480 across "$BOTH" clouds:nebula:vanilla:0.5:ships clouds:nebula:ours:0.5:ships clouds:blue:vanilla:0.5:ships clouds:blue:ours:0.5:ships clouds:amber:vanilla:0.5:ships clouds:amber:ours:0.5:ships

# Hyperspace
still hyperspace 2 480 across "$BOTH" clouds:hyper:vanilla:1:ships clouds:hyper:ours:1:ships
clip storms 480 -0.2:2 "$BOTH" storm:cloud:{}:game storm:cloud:{}:ours
clip jump 480 film "$BOTH" jump:transverse:film5:game:from2 jump:transverse:film5:ours:from2
clip jump-screen 480 film "$BOTH" jump:screen:film4:game:inward:from1 jump:screen:film4:ours:inward:from1
still fleet-trails 2 480 across "$BOTH" trails:fleet:vanilla:0.6 trails:fleet:ours:0.6

# Combat
clip ship-explosion 480 film "$BOTH" boom:onslaught:film4:today boom:onslaught:film4:ours
clip torpedo 480 -0.1:2 "$BOTH" blast:reaper_torp:{}:vanilla blast:reaper_torp:{}:ours
clip missiles 480 film "$BOTH" pop:volley:film2:vanilla pop:volley:film2:ours
clip engines 480 0:2 "$BOTH" engines:eagle:full:vanilla:1.5:{}s engines:eagle:full:ours:1.5:{}s
clip hits 480 0:1.5 "$BOTH" hit:armour:hellbore:{}:vanilla:1.6 hit:armour:hellbore:{}:ours:1.6
still muzzle-flash 2 480 across "$BOTH" muzzle:hellbore:0.05:vanilla muzzle:hellbore:0.05:ours
clip beams 480 film "$BOTH" beam:hil:film3:vanilla:target beam:hil:film3:ours:target
clip shields 480 film "$BOTH" shield:eagle:film5:vanilla:struck shield:eagle:film5:ours:struck
clip shield-overload 480 film "$BOTH" shield:eagle:film3:vanilla:overloads shield:eagle:film3:ours:overloads
clip damaged-ship 480 film "$BOTH" hurt:eagle:film4:vanilla:hull0.2:1.5 hurt:eagle:film4:ours:hull0.2:1.5
clip disabled-weapon 480 film "$BOTH" hurt:eagle:film4:vanilla:hull0.9:weapons:2 hurt:eagle:film4:ours:hull0.9:weapons:2
while [ $running -gt 0 ]; do
	wait -n || failed=1
	running=$((running - 1))
done
[ $failed = 0 ] || echo "Some pictures failed, see above"
exit $failed
