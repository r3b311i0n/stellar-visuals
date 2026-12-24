#!/bin/sh
# Renders the star shaders off-screen. Usage: tools/preview.sh output.png effect:star:time[:zoom] ...
# Example: tools/preview.sh out.png corona:yellow:10 corona:red:10:1.4
# Asteroids: tools/preview.sh out.png rocks:campaign rocks:combat rocks:breakup:2 (all scenes are listed in ShaderPreview.java)
# TILE=1100 in front makes the tiles larger. Clusters use the layout from the last build.
mod=$(cd "$(dirname "$0")/.." && pwd -W)
core=$(cd "$mod/../../starsector-core" && pwd -W)
exec "$core/../jre/bin/java.exe" -Xmx512m -Dtile="${TILE:-480}" -Dmod="$mod" -Dcore="$core" \
	-Djava.library.path="$core/native/windows" -cp "$core/lwjgl.jar;$mod/jars/StellarVisuals.jar" "$mod/tools/ShaderPreview.java" "$@"
