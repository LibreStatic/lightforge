#!/usr/bin/env bash
# Renders Compose Driver previews across a fixed variant matrix and writes a contact sheet.
#
#   scripts/screenshot-matrix.sh [--core | --all | <PreviewName>...] [--variants a,b,...] [--resume]
#
# Output: build/screenshot-matrix/<preview>/<variant>.png and build/screenshot-matrix/index.html.
# Sequential by design: one driver (Gradle + Robolectric) at a time, started once; variants switch
# with `variant` and previews with `reset`, so nothing is rebuilt in between. Not committed; see
# tools/compose-driver/README.md ("Screenshot matrix script").
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
DRIVER="$ROOT/scripts/compose-driver.sh"
OUT="$ROOT/build/screenshot-matrix"
MIN_AVAIL_GB="${MATRIX_MIN_AVAILABLE_GB:-6}"

# Screens covered by the 2026-11-09 UI/UX report that render headlessly (core set).
CORE=(
    PhotosTimelinePreview PhotosSelectionPreview GalleryCreateMenuPreview SettingsPreview
    CleanupPreview TrashPreview MemoryControlsPreview PetIdentityPreview
    SmartAlbumsHomePreview RemoteBackupPreview VideoSpeedControlsPreview SearchInitialPreview
)

# name|compose-driver start/variant options. Qualifiers layer over the default 412x915dp phone; Arabic with
# ldrtl is the RTL probe; night follows the locale/direction in canonical order.
declare -A FLAGS=(
    [light-fs10-ltr]=""
    [light-fs13-ltr]="--font-scale 1.3"
    [light-fs20-ltr]="--font-scale 2.0"
    [dark-fs10-ltr]="--dark"
    [dark-fs13-ltr]="--dark --font-scale 1.3"
    [dark-fs20-ltr]="--dark --font-scale 2.0"
    [light-fs10-rtl]="--qualifiers ar-ldrtl"
    [light-fs13-rtl]="--qualifiers ar-ldrtl --font-scale 1.3"
    [light-fs20-rtl]="--qualifiers ar-ldrtl --font-scale 2.0"
    [dark-fs10-rtl]="--qualifiers ar-ldrtl --dark"
    [dark-fs13-rtl]="--qualifiers ar-ldrtl --dark --font-scale 1.3"
    [dark-fs20-rtl]="--qualifiers ar-ldrtl --dark --font-scale 2.0"
    [tablet-light-fs10-ltr]="--qualifiers w1280dp-h800dp"
)
ALL_VARIANTS=(
    light-fs10-ltr light-fs13-ltr light-fs20-ltr dark-fs10-ltr dark-fs13-ltr dark-fs20-ltr
    light-fs10-rtl light-fs13-rtl light-fs20-rtl dark-fs10-rtl dark-fs13-rtl dark-fs20-rtl
    tablet-light-fs10-ltr
)

die() { echo "screenshot-matrix: $*" >&2; exit 1; }

usage() {
    sed -n '2,9p' "${BASH_SOURCE[0]}" | sed 's/^# \{0,1\}//'
    echo "Variants: ${ALL_VARIANTS[*]}"
    echo "Env: COMPOSE_DRIVER_PORT, COMPOSE_DRIVER_GRADLE_ARGS, MATRIX_MIN_AVAILABLE_GB (default 6)"
}

previews=() variants=() resume=""
while (($#)); do
    case "$1" in
        --core) previews+=("${CORE[@]}") ;;
        --all) mapfile -t all < <("$DRIVER" list | sed 's/.*\.//'); previews+=("${all[@]}") ;;
        --variants) IFS=, read -r -a variants <<<"$2"; shift ;;
        --resume) resume=1 ;;
        -h | --help) usage; exit 0 ;;
        -*) usage >&2; die "unknown option '$1'" ;;
        *) previews+=("$1") ;;
    esac
    shift
done
((${#previews[@]})) || previews=("${CORE[@]}")
((${#variants[@]})) || variants=("${ALL_VARIANTS[@]}")
for v in "${variants[@]}"; do [[ -v "FLAGS[$v]" ]] || die "unknown variant '$v'"; done

wait_for_memory() {
    local avail
    while :; do
        avail="$(awk '/MemAvailable/ {printf "%d", $2 / 1048576}' /proc/meminfo)"
        ((avail >= MIN_AVAIL_GB)) && return
        echo "MemAvailable ${avail} GB < ${MIN_AVAIL_GB} GB; waiting 30 s" >&2
        sleep 30
    done
}

trap '"$DRIVER" stop >/dev/null 2>&1 || true' EXIT

# Shows preview $1 under variant $2 on the running server, starting one when there is none or it
# stopped answering.
started="" current=""
show() {
    local p="$1" variant="$2"
    if [[ -n "$started" ]]; then
        if [[ "$current" != "$variant" ]]; then
            # shellcheck disable=SC2086
            if "$DRIVER" variant ${FLAGS[$variant]} >/dev/null 2>&1; then current="$variant"; else started=""; fi
        fi
        [[ -n "$started" ]] && "$DRIVER" reset "$p" >/dev/null 2>&1 && return 0
    fi
    # shellcheck disable=SC2086
    "$DRIVER" start "$p" ${FLAGS[$variant]} >/dev/null 2>&1 || { started=""; return 1; }
    started=1 current="$variant"
}

mkdir -p "$OUT"
failed=()
for variant in "${variants[@]}"; do
    pending=()
    for p in "${previews[@]}"; do
        [[ -n "$resume" && -s "$OUT/$p/$variant.png" ]] || pending+=("$p")
    done
    ((${#pending[@]})) || continue
    echo "== $variant (${#pending[@]} previews)"
    wait_for_memory
    for p in "${pending[@]}"; do
        mkdir -p "$OUT/$p"
        show "$p" "$variant" || { failed+=("$p/$variant: start"); continue; }
        "$DRIVER" idle >/dev/null 2>&1 || true
        if "$DRIVER" shot "matrix-tmp" >/dev/null 2>&1; then
            mv "$ROOT/build/compose-driver/screenshots/matrix-tmp.png" "$OUT/$p/$variant.png"
            echo "   $p/$variant.png"
        else
            failed+=("$p/$variant: shot"); started=""
        fi
    done
done

# Contact sheet from whatever is on disk, so partial and resumed runs still render.
{
    echo '<!doctype html><meta charset="utf-8"><title>Screenshot matrix</title>'
    echo '<style>body{font:14px sans-serif;margin:16px}.row{display:flex;gap:8px;overflow-x:auto;margin-bottom:24px}'
    echo 'figure{margin:0;flex:none}img{height:420px;display:block;border:1px solid #888}figcaption{font-size:12px}</style>'
    echo '<h1>Screenshot matrix</h1>'
    for dir in "$OUT"/*/; do
        [[ -d "$dir" ]] || continue
        name="$(basename "$dir")"
        echo "<h2>$name</h2><div class=\"row\">"
        for v in "${ALL_VARIANTS[@]}"; do
            [[ -s "$dir/$v.png" ]] && echo "<figure><a href=\"$name/$v.png\"><img loading=\"lazy\" src=\"$name/$v.png\"></a><figcaption>$v</figcaption></figure>"
        done
        echo '</div>'
    done
} >"$OUT/index.html"

echo "Contact sheet: $OUT/index.html"
if ((${#failed[@]})); then
    printf 'FAILED: %s\n' "${failed[@]}" >&2
    exit 1
fi
