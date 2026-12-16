#!/bin/bash
# Build a Spartan release candidate from a fresh clone of one commit and record how it was built.
#
#   scripts/release-evidence/build_candidate.sh --commit <rev> --out <new folder> [options]
#
#   --repo <path>         repository to clone (default: the checkout that contains this script)
#   --artifacts-only      run only :app:assembleRelease, :app:bundleRelease and the release
#                         runtime dependency report (no tests, lint, debug build or Kover). The
#                         record ends with its own result line: this is not a release candidate.
#   --sign-qa             also sign a COPY of the release APK with a local Android debug key, for
#                         device QA only. Needs EVIDENCE_QA_KS_PASS in the environment; keytool and
#                         apksigner read it as env:EVIDENCE_QA_KS_PASS. It is never printed or passed to
#                         Gradle. The key must be a single Android debug certificate, checked before
#                         the build starts.
#   --qa-keystore <path>  debug keystore for --sign-qa (default: ~/.android/debug.keystore)
#   --qa-alias <alias>    key alias for --sign-qa (default: androiddebugkey)
#   --min-free-gib <n>    refuse to start with less free disk than this (default: 10)
#
# Environment: JAVA_HOME (JDK 17; default: Homebrew openjdk@17), ANDROID_HOME (required).
#
# Gradle gets repository defaults plus the Gradle runtime settings in ~/.gradle/gradle.properties
# (recorded by name), and from the environment only HOME, PATH (system folders), LANG, TMPDIR,
# JAVA_HOME and ANDROID_HOME. Before it creates anything, the script stops if a Gradle init script
# exists (in ~/.gradle, in its init.d, hidden ones included, or in a wrapper distribution's
# init.d), if a wrapper distribution has its own gradle.properties, if ~/.m2/settings.xml exists,
# if a JVM or Gradle option variable, an ORG_GRADLE_PROJECT_* variable or a SPARTAN_*,
# WHOOP_*, GOOGLE_* or signing variable is set, if ~/.gradle/gradle.properties sets anything but
# Gradle runtime settings (org.gradle.*, except org.gradle.jvmargs), writes a key with a backslash
# escape or continuation, or holds a NUL byte, or if HOME is not the folder Java uses as user.home
# (Gradle and Robolectric find ~ there). It reads .properties files as bytes, as Gradle does, and
# records key NAMES, never values. It also stops if the clone has local.properties or .env. Git
# ignores the caller's git configuration, attributes files and GIT_* variables. Gradle runs offline
# with the default Gradle user home, one task per invocation, never piped, under a lockf lock shared
# by candidate builds. Everything is written below --out, a new folder outside every git work tree.
# Next step: inspect_artifacts.py. Exit status: 0 only if every task and check passed.
set -euo pipefail

die() { printf 'build_candidate: %s\n' "$*" >&2; exit 2; }
# git without the caller's git configuration, attributes files or GIT_* variables (core.autocrlf,
# ~/.config/git/attributes, templates, GIT_DIR and the like), so the clone holds the commit's exact
# bytes. The attributes file under HOME is read even without any configuration, so it is overridden.
GIT_ENV=(PATH="$PATH" HOME="$HOME" GIT_CONFIG_NOSYSTEM=1 GIT_CONFIG_GLOBAL=/dev/null GIT_ATTR_NOSYSTEM=1)
if [ -n "${TMPDIR:-}" ]; then GIT_ENV+=(TMPDIR="$TMPDIR"); fi
run_git() {
  /usr/bin/env -i "${GIT_ENV[@]}" git -c core.autocrlf=false -c core.eol=lf -c core.attributesFile=/dev/null "$@"
}

COMMIT=""
OUT=""
REPO=""
ARTIFACTS_ONLY=0
SIGN_QA=0
QA_KEYSTORE="$HOME/.android/debug.keystore"
QA_ALIAS="androiddebugkey"
MIN_FREE_GIB=10
while [ $# -gt 0 ]; do
  case "$1" in
    --commit) COMMIT=${2:-}; shift 2 ;;
    --out) OUT=${2:-}; shift 2 ;;
    --repo) REPO=${2:-}; shift 2 ;;
    --artifacts-only) ARTIFACTS_ONLY=1; shift ;;
    --sign-qa) SIGN_QA=1; shift ;;
    --qa-keystore) QA_KEYSTORE=${2:-}; shift 2 ;;
    --qa-alias) QA_ALIAS=${2:-}; shift 2 ;;
    --min-free-gib) MIN_FREE_GIB=${2:-}; shift 2 ;;
    -h|--help) sed -n '2,35p' "$0"; exit 0 ;;
    *) die "unknown option: $1 (see --help)" ;;
  esac
done
[ -n "$COMMIT" ] && [ -n "$OUT" ] || die "usage: build_candidate.sh --commit <rev> --out <new folder> [options]"
case "$MIN_FREE_GIB" in ''|*[!0-9]*) die "--min-free-gib needs a whole number" ;; esac

if [ -z "$REPO" ]; then
  REPO=$(run_git -C "$(dirname "$0")" rev-parse --show-toplevel)
fi
REPO=$(cd "$REPO" && pwd -P)

# A new or empty output folder outside every git work tree, checked before anything is created.
if [ -e "$OUT" ] && [ -n "$(ls -A "$OUT")" ]; then die "--out must be a new or empty folder"; fi
PARENT=$OUT
while [ ! -d "$PARENT" ]; do PARENT=$(dirname "$PARENT"); done
if run_git -C "$PARENT" rev-parse --git-dir > /dev/null 2>&1; then die "--out must be outside every git work tree"; fi

# Only key NAMES are ever printed. A configured value for any of these would change the candidate.
is_sensitive() {
  local name
  name=$(printf '%s' "$1" | LC_ALL=C tr '[:lower:]' '[:upper:]')
  case "$name" in
    SPARTAN_*|WHOOP_*|GOOGLE_*) return 0 ;;
    *SIGNING*|*KEYSTORE*|*STOREFILE*|*STORE_FILE*|*STOREPASSWORD*|*STORE_PASSWORD*) return 0 ;;
    *KEYPASSWORD*|*KEY_PASSWORD*|*KEYALIAS*|*KEY_ALIAS*) return 0 ;;
  esac
  return 1
}
# The Android debug certificate's DN, with its three attributes in any order and nothing else.
is_debug_dn() {
  case "$1" in
    'CN=Android Debug, O=Android, C=US'|'CN=Android Debug, C=US, O=Android') return 0 ;;
    'O=Android, CN=Android Debug, C=US'|'O=Android, C=US, CN=Android Debug') return 0 ;;
    'C=US, CN=Android Debug, O=Android'|'C=US, O=Android, CN=Android Debug') return 0 ;;
  esac
  return 1
}
# True when $1 has at least one line containing one of the markers and every such line names the
# debug DN after its marker. keytool and apksigner output stays in memory; no DN is printed or stored.
only_debug_dns() {
  local rest=$1$'\n' line marker seen=0
  shift
  while [ -n "$rest" ]; do
    line=${rest%%$'\n'*}
    rest=${rest#*$'\n'}
    for marker in "$@"; do
      case "$line" in *"$marker"*) seen=1; is_debug_dn "${line#*"$marker"}" || return 1 ;; esac
    done
  done
  [ "$seen" -eq 1 ]
}
has_line() { case $'\n'"$1"$'\n' in *$'\n'"$2"$'\n'*) return 0 ;; esac; return 1; }
odd_trailing_backslashes() {
  local s=$1 n=0
  while [ "${s%\\}" != "$s" ]; do s=${s%\\}; n=$((n + 1)); done
  [ $((n % 2)) -eq 1 ]
}
# The lines of a .properties file, read as bytes (the C locale), since .properties files are
# ISO-8859-1. CRLF, CR and LF each end a line, as in java.util.Properties.
properties_lines() { LC_ALL=C sed $'s/\r$//' < "$1" | LC_ALL=C tr '\r' '\n'; }
# Key names of a .properties file. Continuation lines belong to a value and are skipped. A key
# written with a backslash (an escape or a continued key) is printed as written, and callers refuse
# it. A file with a NUL byte fails (status 3): the shell would drop the byte, which
# java.util.Properties keeps.
property_names() {
  local line continued=0 LC_ALL=C ws=$' \t\f'  # whitespace to java.util.Properties
  [ -f "$1" ] || return 0
  LC_ALL=C tr -d '\000' < "$1" | LC_ALL=C cmp -s - "$1" || return 3
  properties_lines "$1" | while IFS= read -r line || [ -n "$line" ]; do
    if [ "$continued" -eq 1 ]; then
      odd_trailing_backslashes "$line" || continued=0
      continue
    fi
    line=${line#"${line%%[!$ws]*}"}
    case "$line" in ''|'#'*|'!'*) continue ;; esac
    printf '%s\n' "${line%%[=:$ws]*}"
    if odd_trailing_backslashes "$line"; then continued=1; fi
  done
}

# Configuration that could reach the build is refused (names only), before any JVM starts.
BLOCKED=""
for name in $(compgen -e); do
  case "$name" in
    JAVA_TOOL_OPTIONS|JDK_JAVA_OPTIONS|_JAVA_OPTIONS|JAVA_OPTS|GRADLE_OPTS|ORG_GRADLE_PROJECT_*)
      BLOCKED="$BLOCKED env:$name" ;;
    *) if is_sensitive "$name"; then BLOCKED="$BLOCKED env:$name"; fi ;;
  esac
done
USER_PROPS="$HOME/.gradle/gradle.properties"
USER_PROP_NAMES=$(property_names "$USER_PROPS") ||
  die "cannot read ~/.gradle/gradle.properties as Gradle reads it (a NUL byte?)"
for name in $USER_PROP_NAMES; do
  case "$name" in
    *\\*|org.gradle.jvmargs) BLOCKED="$BLOCKED ~/.gradle/gradle.properties:$name" ;;
    org.gradle.*) ;;
    *) BLOCKED="$BLOCKED ~/.gradle/gradle.properties:$name" ;;
  esac
done
INIT_SCRIPTS=""
for f in "$HOME/.gradle/init.gradle" "$HOME/.gradle/init.gradle.kts" "$HOME/.gradle/init.gradle.dcl"; do
  if [ -e "$f" ]; then INIT_SCRIPTS="$INIT_SCRIPTS ${f#"$HOME"/}"; fi
done
# Gradle also runs the script files (*.gradle, *.gradle.kts, *.gradle.dcl) in init.d, hidden ones
# included, and in the init.d folder of the wrapper's Gradle distribution, which holds only
# readme.txt as shipped. It follows an init.d that is a link, so find does too (-H). (set -e holds
# in the subshell, hence || true: a missing init.d must not end the listing.)
init_scripts_in() {
  find -H "$1" -mindepth 1 -maxdepth 1 \
    \( -name '*.gradle' -o -name '*.gradle.kts' -o -name '*.gradle.dcl' \)
}
while IFS= read -r f; do
  INIT_SCRIPTS="$INIT_SCRIPTS ${f#"$HOME"/}"
done < <(
  init_scripts_in "$HOME/.gradle/init.d" 2> /dev/null || true
  for d in "$HOME"/.gradle/wrapper/dists/*/*/*/init.d; do
    if [ -d "$d" ]; then init_scripts_in "$d" || true; fi
  done
)
[ -z "$INIT_SCRIPTS" ] || BLOCKED="$BLOCKED init-scripts:$INIT_SCRIPTS"
# Gradle also reads a distribution's gradle.properties (lowest precedence); stock ones have none.
for f in "$HOME"/.gradle/wrapper/dists/*/*/*/gradle.properties; do
  if [ -e "$f" ]; then BLOCKED="$BLOCKED gradle-distribution-properties:${f#"$HOME"/}"; fi
done
# Robolectric downloads into the localRepository that ~/.m2/settings.xml names, which the jar check
# below would not see.
if [ -e "$HOME/.m2/settings.xml" ]; then BLOCKED="$BLOCKED maven-settings:.m2/settings.xml"; fi
[ -z "$BLOCKED" ] || die "configuration would reach the candidate build; unset or remove (names only):$BLOCKED"

# Toolchain: JDK 17 and the Android SDK, from the environment.
JAVA_HOME=${JAVA_HOME:-/opt/homebrew/opt/openjdk@17/libexec/openjdk.jdk/Contents/Home}
[ -x "$JAVA_HOME/bin/java" ] || die "JAVA_HOME has no bin/java (JDK 17 required)"
JAVA_VERSION=$("$JAVA_HOME/bin/java" -version 2>&1)
case "$JAVA_VERSION" in *' version "17'*) ;; *) die "JAVA_HOME is not a JDK 17" ;; esac
# Gradle, the Android plugin and Robolectric's test JVM find ~ through Java's user.home, which on
# macOS comes from the account record, not from HOME. Every ~ path this script checks must be it.
JAVA_USER_HOME=$(/usr/bin/env -i PATH=/usr/bin:/bin HOME="$HOME" "$JAVA_HOME/bin/java" \
  -XshowSettings:properties -version 2>&1 | LC_ALL=C sed -n 's/^ *user\.home = //p') || true
[ -n "$JAVA_USER_HOME" ] && [ "$HOME" = "$JAVA_USER_HOME" ] ||
  die "HOME is not the folder Java uses as user.home; set HOME to the account's home folder"
[ -n "${ANDROID_HOME:-}" ] && [ -d "$ANDROID_HOME/platforms" ] || die "set ANDROID_HOME to the Android SDK"

# QA signing is checked before the build: the password, the keystore, apksigner and the key itself.
if [ "$SIGN_QA" -eq 1 ]; then
  [ -n "${EVIDENCE_QA_KS_PASS:-}" ] || die "--sign-qa: export EVIDENCE_QA_KS_PASS (the debug keystore password) first"
  [ -f "$QA_KEYSTORE" ] || die "--sign-qa: no keystore at the --qa-keystore path"
  BT=""
  for v in $(ls "$ANDROID_HOME/build-tools" | sort -t. -k1,1n -k2,2n -k3,3n); do
    if [ -f "$ANDROID_HOME/build-tools/$v/lib/apksigner.jar" ]; then BT=$v; fi
  done
  [ -n "$BT" ] || die "--sign-qa: no apksigner in ANDROID_HOME/build-tools"
  APKSIGNER="$ANDROID_HOME/build-tools/$BT/lib/apksigner.jar"
  # keytool translates its labels, so it runs in English whatever the system language.
  KEY_INFO=$("$JAVA_HOME/bin/keytool" -J-Duser.language=en -J-Duser.country=US -list -v -keystore "$QA_KEYSTORE" \
    -alias "$QA_ALIAS" -storepass:env EVIDENCE_QA_KS_PASS < /dev/null 2>&1) ||
    die "--sign-qa: keytool cannot read that alias with EVIDENCE_QA_KS_PASS"
  if ! has_line "$KEY_INFO" 'Certificate chain length: 1' || ! only_debug_dns "$KEY_INFO" 'Owner: ' 'Issuer: '; then
    die "--sign-qa: that key is not a single Android debug certificate; nothing was signed"
  fi
  KEY_INFO=""
fi

# Free disk first: a clone plus release and debug builds needs several GiB.
FREE_KB=$(df -Pk "$PARENT" | awk 'NR == 2 { print $4 }')
FREE_GIB=$((FREE_KB / 1048576))
[ "$FREE_GIB" -ge "$MIN_FREE_GIB" ] || die "only ${FREE_GIB} GiB free (need ${MIN_FREE_GIB}; see --min-free-gib)"

mkdir -p "$OUT"
OUT=$(cd "$OUT" && pwd -P)
mkdir -p "$OUT/logs" "$OUT/artifacts" "$OUT/reports"
RECORD="$OUT/build-record.txt"
CLONE="$OUT/clone"
FAILED=""
record() { printf '%s\n' "$*" >> "$RECORD"; }

# A real clone (not a worktree), so AGP can embed the commit in the APK and AAB.
run_git clone --quiet --no-local --template= "$REPO" "$CLONE"
run_git -C "$CLONE" -c advice.detachedHead=false checkout --quiet --detach "$COMMIT"
SHA=$(run_git -C "$CLONE" rev-parse HEAD)
[ -z "$(run_git -C "$CLONE" status --porcelain --untracked-files=all)" ] || die "the clone is not clean"
for f in local.properties .env; do
  [ ! -e "$CLONE/$f" ] || die "the clone contains $f"
done
COMMIT_PROP_NAMES=$(property_names "$CLONE/gradle.properties") ||
  die "cannot read the commit's gradle.properties as Gradle reads it (a NUL byte?)"
for name in $COMMIT_PROP_NAMES; do
  case "$name" in *\\*) die "the commit's gradle.properties writes a key with a backslash: $name" ;; esac
  if is_sensitive "$name"; then die "the commit's gradle.properties configures $name"; fi
done

# Gradle's whole environment; anything else (including EVIDENCE_QA_KS_PASS) never reaches it.
GRADLE_ENV=(HOME="$HOME" PATH=/usr/bin:/bin:/usr/sbin:/sbin JAVA_HOME="$JAVA_HOME" ANDROID_HOME="$ANDROID_HOME")
if [ -n "${LANG:-}" ]; then GRADLE_ENV+=(LANG="$LANG"); fi
if [ -n "${TMPDIR:-}" ]; then GRADLE_ENV+=(TMPDIR="$TMPDIR"); fi
LOCK="$HOME/.gradle/spartan-candidate.lock"
mkdir -p "$HOME/.gradle"
ROBOLECTRIC_JARS="$HOME/.m2/repository/org/robolectric/android-all-instrumented"
robolectric_jars() { if [ -d "$ROBOLECTRIC_JARS" ]; then ls "$ROBOLECTRIC_JARS" | tr '\n' ' '; fi; }

GRADLE_VERSION=$(LC_ALL=C sed -n 's#^distributionUrl=.*/gradle-\(.*\)-[a-z]*\.zip$#\1#p' \
  "$CLONE/gradle/wrapper/gradle-wrapper.properties")
{
  echo "Spartan release candidate build record"
  echo "date_utc: $(date -u +%Y-%m-%dT%H:%M:%SZ)"
  echo "commit: $SHA"
  echo "subject: $(run_git -C "$CLONE" log -1 --format=%s)"
  echo "mode: $([ "$ARTIFACTS_ONLY" -eq 1 ] && echo artifacts-only || echo full)"
  echo "host: macOS $(sw_vers -productVersion 2>/dev/null || echo unknown) $(uname -m)"
  echo "free_disk_gib_before: $FREE_GIB"
  echo "java: $(printf '%s\n' "$JAVA_VERSION" | grep -E ' version "|Runtime Environment' | tr '\n' ' ')"
  echo "gradle_wrapper: $GRADLE_VERSION (offline, --no-daemon, --max-workers=1, default Gradle user home)"
  echo "gradle_environment (names only; PATH is /usr/bin:/bin:/usr/sbin:/sbin): ${GRADLE_ENV[*]%%=*}"
  echo "android_sdk: platforms=[$(ls "$ANDROID_HOME/platforms" | tr '\n' ' ')] build-tools=[$(ls "$ANDROID_HOME/build-tools" | tr '\n' ' ')]"
  echo "user_gradle_properties_keys (names only): $(printf '%s ' $USER_PROP_NAMES)"
  echo "gradle_init_scripts: none"
  echo "refused_variables: none (JVM and Gradle options, ORG_GRADLE_PROJECT_*, SPARTAN_*, WHOOP_*, GOOGLE_*, signing)"
  echo "user_gradle_properties: Gradle runtime settings only (org.gradle.*, not org.gradle.jvmargs)"
  echo "local_properties: absent"
  echo "git: caller's git configuration, attributes files and GIT_* variables ignored (core.autocrlf=false, core.eol=lf, no templates)"
  if [ "$SIGN_QA" -eq 1 ]; then echo "qa_key: a single Android debug certificate (checked before the build)"; fi
} > "$RECORD"

# One Gradle task per invocation, never piped, serialized with other candidate builds.
run_gradle() {
  local name=$1 rc=0
  shift
  printf '== %s (logs/%s.log)\n' "$*" "$name"
  (cd "$CLONE" && /usr/bin/lockf -k "$LOCK" /usr/bin/env -i "${GRADLE_ENV[@]}" \
      ./gradlew --offline --no-daemon --max-workers=1 "$@" < /dev/null > "$OUT/logs/$name.log" 2>&1) || rc=$?
  record "task: $* exit=$rc"
  if [ "$rc" -ne 0 ]; then FAILED="$FAILED $name"; fi
  return 0
}

run_gradle assembleRelease :app:assembleRelease
run_gradle bundleRelease :app:bundleRelease
run_gradle releaseRuntimeClasspath :app:dependencies --configuration releaseRuntimeClasspath
if [ "$ARTIFACTS_ONLY" -eq 0 ]; then
  # Gradle's --offline does not cover Robolectric, which downloads a missing android-all jar itself.
  JARS_BEFORE=$(robolectric_jars)
  run_gradle testReleaseUnitTest :app:testReleaseUnitTest
  run_gradle lintRelease :app:lintRelease
  run_gradle assembleDebug :app:assembleDebug
  run_gradle assembleDebugAndroidTest :app:assembleDebugAndroidTest
  run_gradle testDebugUnitTest :app:testDebugUnitTest
  run_gradle lintDebug :app:lintDebug
  run_gradle koverVerifyDomain :app:koverVerifyDomain
  JARS_AFTER=$(robolectric_jars)
  record "robolectric_android_all (names): [${JARS_AFTER}]"
  if [ "$JARS_BEFORE" != "$JARS_AFTER" ]; then
    record "check: Robolectric downloaded android-all jars during the tests"
    FAILED="$FAILED robolectric-download"
  fi
fi

# The build must not change tracked files (for example exported Room schemas) or create config.
rc=0
run_git -C "$CLONE" diff --check > "$OUT/logs/git-diff-check.log" 2>&1 || rc=$?
record "check: git diff --check exit=$rc"
if [ "$rc" -ne 0 ]; then FAILED="$FAILED git-diff-check"; fi
if [ -n "$(run_git -C "$CLONE" status --porcelain --untracked-files=no)" ]; then
  record "check: tracked files changed by the build"
  FAILED="$FAILED tracked-files-changed"
fi
for f in local.properties .env; do
  if [ -e "$CLONE/$f" ]; then record "check: the build created $f"; FAILED="$FAILED created-$f"; fi
done
B="$CLONE/app/build"
if [ -f "$B/outputs/apk/release/app-release.apk" ]; then
  record "check: the release APK is signed (app-release.apk); a candidate must be unsigned"
  FAILED="$FAILED release-apk-signed"
fi

# Collect outputs (copies; the clone keeps its build folder until the caller deletes it).
copy_if() { if [ -f "$1" ]; then cp "$1" "$2"; fi; }
copy_if "$B/outputs/apk/release/app-release-unsigned.apk" "$OUT/artifacts/"
copy_if "$B/outputs/bundle/release/app-release.aab" "$OUT/artifacts/"
copy_if "$B/outputs/mapping/release/mapping.txt" "$OUT/artifacts/"
copy_if "$B/outputs/sdk-dependencies/release/sdkDependencies.txt" "$OUT/artifacts/"
copy_if "$B/outputs/apk/debug/app-debug.apk" "$OUT/artifacts/"
copy_if "$B/outputs/apk/androidTest/debug/app-debug-androidTest.apk" "$OUT/artifacts/"
cp "$OUT/logs/releaseRuntimeClasspath.log" "$OUT/reports/releaseRuntimeClasspath.txt"
for f in lint-results-release.xml lint-results-release.html lint-results-debug.xml lint-results-debug.html; do
  copy_if "$B/reports/$f" "$OUT/reports/"
done
if [ -d "$B/test-results" ]; then
  cp -R "$B/test-results" "$OUT/reports/test-results"
fi

# Test and lint counts, from the XML reports.
/usr/bin/python3 -I - "$OUT/reports" > "$OUT/reports/summary.txt" <<'PY'
import os, sys, xml.etree.ElementTree as ET
reports = sys.argv[1]
results = os.path.join(reports, 'test-results')
for task in sorted(os.listdir(results)) if os.path.isdir(results) else []:
    totals = dict(tests=0, failures=0, errors=0, skipped=0)
    for name in os.listdir(os.path.join(results, task)):
        if name.endswith('.xml'):
            suite = ET.parse(os.path.join(results, task, name)).getroot()
            for key in totals:
                totals[key] += int(suite.get(key, 0))
    print(task + ': ' + ' '.join('%s=%d' % item for item in totals.items()))
for name in sorted(os.listdir(reports)):
    if name.startswith('lint-results-') and name.endswith('.xml'):
        counts = {}
        for issue in ET.parse(os.path.join(reports, name)).getroot().iter('issue'):
            counts[issue.get('severity')] = counts.get(issue.get('severity'), 0) + 1
        print(name + ': ' + (' '.join('%s=%d' % item for item in sorted(counts.items())) or 'no issues'))
PY

# Optional QA copy: a debug-key signature for device testing, never an upload or release signature.
if [ "$SIGN_QA" -eq 1 ]; then
  if [ ! -f "$OUT/artifacts/app-release-unsigned.apk" ]; then
    FAILED="$FAILED qa-sign(no-release-apk)"
  else
    QA="$OUT/qa-only"
    mkdir -p "$QA"
    UNVERIFIED="$QA/unverified-signed.tmp"
    SIGNED="$QA/spartan-${SHA:0:12}-QA-ONLY-debug-signed.apk"
    # Until the signed copy passes verification, any exit or interrupt deletes it.
    trap 'rm -f "$UNVERIFIED" "$QA/unsigned-copy.apk"' EXIT
    trap 'rm -f "$UNVERIFIED" "$QA/unsigned-copy.apk"; exit 130' INT
    trap 'rm -f "$UNVERIFIED" "$QA/unsigned-copy.apk"; exit 143' TERM
    cp "$OUT/artifacts/app-release-unsigned.apk" "$QA/unsigned-copy.apk"
    rc=0
    "$JAVA_HOME/bin/java" -jar "$APKSIGNER" sign --ks "$QA_KEYSTORE" --ks-key-alias "$QA_ALIAS" \
      --ks-pass env:EVIDENCE_QA_KS_PASS --v4-signing-enabled false --out "$UNVERIFIED" "$QA/unsigned-copy.apk" \
      < /dev/null > "$OUT/logs/qa-sign.log" 2>&1 || rc=$?
    rm -f "$QA/unsigned-copy.apk"
    VERIFY=""
    if [ "$rc" -eq 0 ]; then
      VERIFY=$("$JAVA_HOME/bin/java" -jar "$APKSIGNER" verify --print-certs -v "$UNVERIFIED" 2>&1) || rc=$?
    fi
    # Only one Android debug certificate is accepted. Every "certificate DN:" line is checked (the
    # format differs between build-tools versions).
    if [ "$rc" -eq 0 ] && has_line "$VERIFY" 'Number of signers: 1' && only_debug_dns "$VERIFY" 'certificate DN: '; then
      mv "$UNVERIFIED" "$SIGNED"
      trap - EXIT INT TERM
      printf '%s\n' "$VERIFY" | grep -E '^(Verified using|Number of signers)|certificate SHA-256 digest' \
        > "$QA/QA-ONLY-signature.txt" || true
      {
        echo "QA ONLY. A copy of release candidate $SHA signed with a local Android debug key"
        echo "(apksigner from build-tools $BT) so it installs on test devices. It is not the upload or"
        echo "release signature: do not upload, publish or distribute it."
      } > "$QA/README-QA-ONLY.txt"
      record "qa-sign: debug-signed copy in qa-only/ (QA only; build-tools $BT)"
    else
      rm -f "$UNVERIFIED"
      trap - EXIT INT TERM
      record "qa-sign: refused or failed (signed copy deleted; only a single Android debug key is accepted)"
      FAILED="$FAILED qa-sign"
    fi
    VERIFY=""
  fi
fi

(cd "$OUT/artifacts" && for f in *; do if [ -f "$f" ] && [ "$f" != SHA256SUMS ]; then shasum -a 256 "$f"; fi; done) > "$OUT/artifacts/SHA256SUMS"
FREE_KB=$(df -Pk "$OUT" | awk 'NR == 2 { print $4 }')
record "free_disk_gib_after: $((FREE_KB / 1048576))"
PASSED_LINE="all tasks and checks passed"
if [ "$ARTIFACTS_ONLY" -eq 1 ]; then
  PASSED_LINE="artifacts-only tasks passed (tests, lint, debug build and Kover not run)"
fi
record "result: ${FAILED:-$PASSED_LINE}"

echo
cat "$RECORD"
echo
cat "$OUT/artifacts/SHA256SUMS"
cat "$OUT/reports/summary.txt"
echo
if [ "$ARTIFACTS_ONLY" -eq 1 ]; then
  echo "Artifacts-only build, not a release candidate. Check its files with inspect_artifacts.py --apk, --aab,"
  echo "--mapping and --qa-apk."
else
  echo "Next: python3 -I $REPO/scripts/release-evidence/inspect_artifacts.py --candidate $OUT --evidence <new folder> --expect-commit $SHA --expect-deps <last reviewed dependency list>"
fi
echo "(This build's own dependency report: reports/releaseRuntimeClasspath.txt.)"
echo "Delete $CLONE when the evidence is copied."
[ -z "$FAILED" ] || { echo "FAILED:$FAILED" >&2; exit 1; }
