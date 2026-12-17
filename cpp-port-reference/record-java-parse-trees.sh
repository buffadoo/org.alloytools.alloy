#!/usr/bin/env bash
# Records the parse trees that Java Alloy produces for every model in the
# alloy-cpp corpus. The output goes to reference/java/parse-trees/ in the
# alloy-cpp checkout, one .tree file per model, with the same relative path
# as the model.
#
# Usage:
#   [ALLOY_JAR=/path/to/org.alloytools.alloy.dist.jar] \
#   ALLOY_CPP=/path/to/alloy-cpp \
#   ./record-java-parse-trees.sh
set -euo pipefail

tool_root="$(cd "$(dirname "$0")" && pwd)"
repo_root="$(cd "$tool_root/.." && pwd)"
ALLOY_JAR="${ALLOY_JAR:-$repo_root/org.alloytools.alloy.dist/target/org.alloytools.alloy.dist.jar}"
[ -f "$ALLOY_JAR" ] || { echo "Alloy jar not found: $ALLOY_JAR (build it with ./gradlew build, or set ALLOY_JAR)" >&2; exit 1; }
: "${ALLOY_CPP:?Set ALLOY_CPP to the alloy-cpp checkout}"

classes_dir="$tool_root/build/classes"
corpus_dir="$ALLOY_CPP/corpus"
out_dir="$ALLOY_CPP/reference/java/parse-trees"

mkdir -p "$classes_dir"
javac -cp "$ALLOY_JAR" -d "$classes_dir" "$tool_root/src/ParseTreePrinter.java"

rm -rf "$out_dir"
mkdir -p "$out_dir"

git_sha="$(unzip -p "$ALLOY_JAR" META-INF/MANIFEST.MF | awk -F': ' '/^Git-SHA/ {print $2}' | tr -d '\r')"
bundle_version="$(unzip -p "$ALLOY_JAR" META-INF/MANIFEST.MF | awk -F': ' '/^Bundle-Version/ {print $2}' | tr -d '\r')"
printer_commit="$(git -C "$tool_root" rev-parse --short HEAD 2>/dev/null || echo uncommitted)"
if [ -n "$(git -C "$tool_root" status --porcelain -- . 2>/dev/null)" ]; then
  printer_commit="$printer_commit (with uncommitted changes)"
fi

count=0
cd "$corpus_dir"
while IFS= read -r -d '' model; do
  rel="${model#./}"
  target="$out_dir/${rel%.als}.tree"
  mkdir -p "$(dirname "$target")"
  java -cp "$ALLOY_JAR:$classes_dir" ParseTreePrinter "$model" > "$target"
  count=$((count + 1))
done < <(find . -name '*.als' -print0 | sort -z)

cat > "$out_dir/SOURCE.md" <<EOF
# Source of these reference parse trees

- Alloy jar: Bundle-Version $bundle_version, Git-SHA $git_sha
- Printer: cpp-port-reference/src/ParseTreePrinter.java in buffadoo/org.alloytools.alloy, commit $printer_commit
- Models: $count files under corpus/
EOF

echo "Recorded $count parse trees from Alloy $bundle_version ($git_sha)"
