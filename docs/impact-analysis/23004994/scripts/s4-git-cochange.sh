#!/usr/bin/env bash
# Tool 3: git log co-change analysis for MapMatchingResource.java
# For every commit that touched the file (following renames), list the other files of that commit.
# Commits touching > 60 files are skipped (mass reformatting / dependency bumps / module moves).
cd "$(git rev-parse --show-toplevel)"
F=web-bundle/src/main/java/com/graphhopper/resources/MapMatchingResource.java
OUT=docs/impact-analysis/23004994/raw/cochange-MapMatchingResource.txt
: > "$OUT"
total=0; used=0; skipped=0
for c in $(git log --follow --format=%H -- "$F"); do
  total=$((total+1))
  n=$(git show --name-only --format= "$c" | grep -c .)
  if [ "$n" -gt 60 ]; then skipped=$((skipped+1)); echo "SKIP $c ($n files)" >> "$OUT"; continue; fi
  used=$((used+1))
  echo "== $(git log -1 --format='%h %ad %s' --date=short $c)" >> "$OUT"
  git show --name-only --format= "$c" | grep . | sed 's/^/   /' >> "$OUT"
done
echo "\$ git log --follow --format=%H -- $F   # $total commits, $used analysed, $skipped skipped (>60 files)"
echo
echo "Top files changed together with MapMatchingResource.java (count; Java files by class name because the"
echo "map-matching code moved matching-web -> map-matching/web -> web-bundle; other files by full path):"
grep '^   ' "$OUT" | sed 's/^ *//' | awk '/\.java$/ { n=split($0,a,"/"); t=(index($0,"/src/test/")?"  (test)":""); print a[n] t; next } { print }' \
  | grep -v '^MapMatchingResource.java$' | sort | uniq -c | sort -rn | head -20
echo
echo "\$ git show --stat d87656ff0   # the last change to the request-body handling of /match"
git show --stat --format='%h %ad %s' --date=short d87656ff0 | grep . | sed 's/^/   /'
echo
echo "\$ git log --follow -S 'Consumes' -- \$F   # when was the accepted input format (@Consumes) last changed?"
r=$(git log --follow -S 'Consumes' --format='%h %ad %s' --date=short -- "$F"); echo "${r:-   (no commits)}" | sed 's/^/   /'

