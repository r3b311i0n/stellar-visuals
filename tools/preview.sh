#!/bin/sh
# Renders the star shaders off-screen. Usage: tools/preview.sh output.png effect:star:time[:zoom] ...
# Example: tools/preview.sh out.png corona:yellow:10 corona:red:10:1.4
# Asteroids: tools/preview.sh out.png rocks:campaign rocks:combat rocks:breakup:2 (all scenes are listed in ShaderPreview.java)
# Exploding ships: tools/preview.sh out.png boom:onslaught:strip:vanilla boom:onslaught:strip:ours boom:lasher:1:ours:bright
# Torpedoes and mines: tools/preview.sh out.png blast:reaper_torp:strip:ours
# Engine flames: tools/preview.sh out.png engines:eagle:strip:vanilla engines:eagle:strip:ours engines:wolf:full:ours:close:3
# TILE=1100 in front makes the tiles larger, COLS=6 puts six in a row, STRENGTH=0.5 makes explosions and flames weaker. Clusters, explosions, blasts and flames use the classes from the last build.
mod=$(cd "$(dirname "$0")/.." && pwd -W)
core=$(cd "$mod/../../starsector-core" && pwd -W)
exec "$core/../jre/bin/java.exe" -Xmx512m -Dtile="${TILE:-480}" -Dcols="${COLS:-4}" -Dstrength="${STRENGTH:-1}" -Dmod="$mod" -Dcore="$core" \
	-Djava.library.path="$core/native/windows" -cp "$core/lwjgl.jar;$mod/jars/StellarVisuals.jar" "$mod/tools/ShaderPreview.java" "$@"
