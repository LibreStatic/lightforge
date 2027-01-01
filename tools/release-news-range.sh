#!/usr/bin/env bash
# Review the two verified Play endpoints, including divergent release branches.
set -euo pipefail
if [[ $# != 2 ]]; then
    echo "Usage: bash tools/release-news-range.sh PREVIOUS_PLAY_PRODUCTION_REF NEW_PLAY_CANDIDATE_REF" >&2
    exit 2
fi
base=$(git rev-parse --verify --end-of-options "$1^{commit}")
candidate=$(git rev-parse --verify --end-of-options "$2^{commit}")
if [[ "$base" == "$candidate" ]]; then
    echo "The candidate is the previous production commit." >&2
    exit 1
fi
printf 'Previous Play production %s\nNew Play candidate %s\n' "$base" "$candidate"
printf '\nCandidate changes excluding equivalent patches (review reverts before writing news)\n'
git log --no-color --right-only --cherry-pick --no-merges --oneline "$base...$candidate"
printf '\nProduction-only changes to reconcile\n'
git log --no-color --left-only --cherry-pick --no-merges --oneline "$base...$candidate"
printf '\nEquivalent patches on divergent branches\n'
git log --no-color --cherry-mark --no-merges --oneline "$base...$candidate" | sed -n '/^=/p'
printf '\nNet tree changes including merges and reverts\n'
git diff --stat "$base" "$candidate"
