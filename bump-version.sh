#!/usr/bin/env sh
# Her değişiklikte çalıştır: versionCode +1, versionName son rakamı +1 (örn. 1.2 -> 1.3).
set -e
f=app/build.gradle.kts
code=$(grep -o 'versionCode = [0-9]*' "$f" | grep -o '[0-9]*$')
name=$(grep -o 'versionName = "[^"]*"' "$f" | sed 's/.*"\(.*\)"/\1/')
major=${name%.*}
minor=${name##*.}
new_code=$((code + 1))
new_name="$major.$((minor + 1))"
sed -i "s/versionCode = $code/versionCode = $new_code/; s/versionName = \"$name\"/versionName = \"$new_name\"/" "$f"
echo "Sürüm: $name ($code) -> $new_name ($new_code)"
