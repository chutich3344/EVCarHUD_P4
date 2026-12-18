#!/bin/bash
# $1 = TLight.kt path, $2 = out file
F=$1
s=$(grep -n "^    class Track {" $F | cut -d: -f1)
e=$(grep -n "^    companion object" $F | cut -d: -f1)
{
echo 'import kotlin.math.*'; echo 'import java.io.File'
echo 'object TLight {'
sed -n 37,45p $F
sed -n "${s},$((e-1))p" $F
echo '}'
cat "$(dirname "$0")/main.kt"
} > $2
