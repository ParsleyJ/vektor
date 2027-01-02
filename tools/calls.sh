#!/usr/bin/env bash
# Lists every call in the compiled JVM classes below the working directory: class, method, called or inlined function.
# A tool that rewrites calls (`detektFix`) may make one go to another function that still compiles; the lists differ then:
#
#   ./gradlew <compile every module, tests too>   && tools/calls.sh > /tmp/calls-before.txt
#   ./gradlew detektFix ktlintFormat --continue   # then compile again
#   tools/calls.sh > /tmp/calls-after.txt         && diff /tmp/calls-before.txt /tmp/calls-after.txt
#
# Every module also means those that hold only tests or checks (`:architecture-tests`): `detektFix` compiles them, so
# without them the first list is shorter, and nothing has moved.
# Code that only iOS or web compiles isn't in it. Hidden folders (other work trees) are left out.
set -euo pipefail

javap -version > /dev/null 2>&1 || { echo "calls.sh: javap doesn't run; it is part of the JDK" >&2; exit 1; }
errors="$(mktemp)"
trap 'rm -f "${errors}"' EXIT
status=0

# An inlined function leaves no call, only its variables: `$i$f$name` for itself, `name$iv` for its parameters.
find . -name '.?*' -prune -o -path '*/build/*' -name '*.class' -print0 | sort -z | xargs -0 javap -c -l -p 2> "${errors}" | awk '
    /^[^ ].*\{$/ { match($0, /(class|interface) [^ ]+/); class = substr($0, RSTART, RLENGTH); classes++ }
    /^  [^ ].*;$/ { method = substr($0, 3) }
    /^ +[0-9]+: invoke/ {
        sub(/^.*\/\/ /, "")
        sub(/#[0-9]+:/, "")
        print class " | " method " | " $0
    }
    /\$iv(\$iv)*  / || / \$i\$f\$/ { print class " | " method " | inlined " $(NF-1) " " $NF }
    END { if (!classes) { print "calls.sh: no compiled classes below this folder" > "/dev/stderr"; exit 1 } }
' || status=1
# javap may skip a class that it can not read and still end well
if grep '^Error' "${errors}" >&2; then status=1; fi
exit "${status}"
