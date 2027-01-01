#!/bin/sh
# Renders the star shaders off-screen. Usage: tools/preview.sh output.png effect:star:time[:zoom] ...
# Example: tools/preview.sh out.png corona:yellow:10 corona:red:10:1.4
# Asteroids: tools/preview.sh out.png rocks:campaign rocks:combat rocks:breakup:2 (all scenes are listed in ShaderPreview.java)
# Engine flames: tools/preview.sh out.png engines:eagle:strip:vanilla engines:eagle:strip:ours engines:wolf:full:ours:close:3
# Trails of fleets: tools/preview.sh out.png trails:straight:vanilla trails:straight:ours trails:fleet:ours:nebula:2
# Weapon hits: tools/preview.sh out.png hit:armour:types:strip:vanilla hit:armour:types:strip:ours hit:hull:hellbore:0.2:ours:bright hit:shield:hellbore:0.1:ours:front hit:armour:heavyblaster:strip:ours:moves
# Beams: tools/preview.sh out.png beamhit:armour:taclaser:1:vanilla beamhit:armour:taclaser:1:ours:sweep beamhit:shield:hil:1:ours
# Beam weapons: tools/preview.sh out.png beam:hil:strip:vanilla:target beam:hil:strip:ours:target beam:gorgon_payload:0.3:ours:4 beam:many:0.7:ours:bright (tools/film.sh makes films of them)
# Guns: tools/preview.sh out.png muzzle:hellbore:strip:vanilla muzzle:hellbore:strip:ours
# A battle of 32 ships: tools/preview.sh out.png hitload:3:vanilla hitload:3:ours hitload:3:ours:flood
# Damaged ships: tools/preview.sh out.png hurt:eagle:6:vanilla:moves hurt:eagle:6:ours:moves hurt:onslaught:strip:ours:hull0.45 (tools/film.sh makes films of them)
# Rings: TILE=2048 COLS=1 tools/preview.sh out.png rings:bands:vanilla rings:bands:ours, or rings:dust2@3000:ours:0.5 rings:disc:ours:0.4
# Clouds: tools/preview.sh out.png clouds:nebula:vanilla:1:ships clouds:nebula:ours:1:ships clouds:nebula:ours:battle:ships clouds:hyper:ours:storm clouds:amber:ours:alone
# Storms: tools/preview.sh out.png storm:cloud:strip:vanilla storm:cloud:strip:ours storm:strike:strip:ours storm:push:0.06:ours:2 storm:cloud:0.06:ours:0.5:seed4
# Giants: tools/preview.sh out.png giant:gas_giant giant:US_gas_giantB giant:cream giant:cream:r700:h1:turn40 giant:cream:battle:tint180-160-150
# City lights: tools/preview.sh out.png city:jangala:vanilla:turn180:h0.2 city:jangala:ours:turn180:h0.2 city:yama:ours:size4 (worlds are in worlds.tsv)
# Planets on their way around the star: COLS=6 TILE=360 tools/preview.sh out.png orbit:duzahk1:strip:game orbit:duzahk1:strip:before orbit:duzahk1:strip:ours orbit:eventide:strip:ours (tools/film.sh makes films of them)
# Magnetic fields: tools/preview.sh out.png field:air:strip:vanilla field:air:strip:ours field:barad:5:ours:0.45:storm field:star:5:ours:0.33:storm field:balar:5:ours:0.7:aurora field:mazalot:5:ours:1.4:aurora1.0:from110:h0.3 (tools/check_fields.py measures them)
# Solar flares: tools/preview.sh out.png flare:yellow:16:vanilla flare:yellow:16:ours flare:askonia:16:ours:largest:s0.3:falling flare:white:16:ours:small:1.5 (tools/check_flares.py measures them)
# Star surfaces: tools/preview.sh out.png sun:yellow:8:vanilla sun:yellow:8:ours sun:red:8:ours:picture-svfx_star_red_giant_2.jpg:1
# Neutron stars with their beams: tools/preview.sh out.png pulsar:200:5:game pulsar:200:5:ours pulsar:236:5:ours:1.1:at83
# Gas between close stars: tools/preview.sh out.png gas:blue_giant-1188+black_hole-170@3170:5:before gas:blue_giant-1188+black_hole-170@3170:5:ours gas:yellow-878+neutron-220@2069:5:ours:receiver:0.5 (tools/check_streams.py prints more)
# Comets: tools/preview.sh out.png comet:yellow-827/US_jungle-140@3507,-3174:0:ours:day-20:0.33 (tools/check_comets.py prints systems of the newest save)
# Shadows: tools/preview.sh out.png shade:yellow-898@-8952,0/gas_giant-386@0,0/barren-60@700,300,36/rings=dust0@951+dust1@1079:0:ours:0.33 (tools/check_shadows.py prints families of the newest save)
# Shields: tools/preview.sh out.png shield:eagle:5:vanilla shield:eagle:5:ours shield:wolf:0:ours:flux0.95:bright shield:eagle:2.1:ours:struck:3:edge shield:eagle:1.62:ours:overloads (tools/film.sh makes films of them)
# Jumps: tools/preview.sh out.png jump:transverse:strip:vanilla jump:transverse:strip:ours jump:point:1:ours:large:0.5 jump:gate:3:ours jump:arrive:0.6:ours jump:screen:1.6:ours (tools/film.sh makes films of them)
# Black holes with their sky: tools/preview.sh out.png hole:purple:5:game hole:purple:5:straight hole:purple:5:ours hole:gargantua:2:ours:flies:sky-US_background134n:0.5 (tools/film.sh makes films of them)
# Without anything of ours: tools/preview.sh out.png game:blackhole:5:4.6 sun:yellow:5:game flare:yellow:16:game storm:cloud:0.06:game (vanilla in the last three keeps our star or our clouds)
# TILE=1100 in front makes the tiles larger, COLS=6 puts six in a row, STRENGTH=0.5 makes flames and hits weaker, GLOW=1 leaves the game's glow at hits of shots at its full size. Clusters, flames, trails, hits and storms use the classes from the last build, or those in CLASSES=folder.
# Compiling takes longer than drawing, so the compiled tool stays in build/preview until the tool or the jar changes. build.ps1 clears that folder.
mod=$(cd "$(dirname "$0")/.." && pwd -W)
core=$(cd "$mod/../../starsector-core" && pwd -W)
libraries="$core/lwjgl.jar;$core/lwjgl_util.jar;$core/starfarer.api.jar;$core/starfarer_obf.jar;$core/fs.common_obf.jar;$core/log4j-1.2.9.jar;$core/json.jar;$mod/jars/StellarVisuals.jar"
main="$mod/tools/ShaderPreview.java"
if [ -z "$CLASSES" ]; then
	kept="$mod/build/preview/$(cat "$main" "$mod/jars/StellarVisuals.jar" | cksum | tr ' ' -)" # javac copies constants out of the jar
	if [ ! -d "$kept" ]; then
		mkdir -p "$mod/build/preview"
		new=$(mktemp -d "$mod/build/preview/new.XXXXXX")
		"$core/../jre/bin/javac.exe" -nowarn -encoding UTF-8 -cp "$libraries" -d "$new" "$main" || exit 1
		mv -T "$new" "$kept" 2> /dev/null || kept=$new # another preview that started at the same time was faster
	fi
	main=ShaderPreview
fi
exec "$core/../jre/bin/java.exe" -Xmx512m -XX:+UnlockDiagnosticVMOptions -XX:-BytecodeVerificationRemote -Dtile="${TILE:-480}" -Dcols="${COLS:-4}" -Dstrength="${STRENGTH:-1}" -Dglow="$GLOW" -Drings="$RINGS" -Dclouds="$CLOUDS" -Dgiants="$GIANTS" -Dflare="$FLARE" -Dfield="$FIELD" -Dsurface="$SURFACE" -Dshield="$SHIELD" -Dstars="$STARS" -Djump="$JUMP" -Dlens="$LENS" -Dion="$ION" -Dtail="$TAIL" -Dstream="$STREAM" -Dcomet="$COMET" -Dshadow="$SHADOW" -Dmeasure="${MEASURE:-0}" -Dmod="$mod" -Dcore="$core" \
	-Djava.library.path="$core/native/windows" -cp "${CLASSES:-$kept};$libraries" "$main" "$@"
