#!/bin/sh
# Renders the star shaders off-screen. Usage: tools/preview.sh output.png effect:star:time[:zoom] ...
# Example: tools/preview.sh out.png corona:yellow:10 corona:red:10:1.4
mod=$(cd "$(dirname "$0")/.." && pwd -W)
core=$(cd "$mod/../../starsector-core" && pwd -W)
exec "$core/../jre/bin/java.exe" -Xmx512m -Dmod="$mod" -Dcore="$core" \
	-Djava.library.path="$core/native/windows" -cp "$core/lwjgl.jar" "$mod/tools/ShaderPreview.java" "$@"
