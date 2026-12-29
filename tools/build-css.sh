#!/usr/bin/env bash
set -euo pipefail

repo_root="$(cd "$(dirname "$0")/.." && pwd)"
cd "$repo_root"

check_only=false
with_htmx=false
for arg in "$@"; do
    case "$arg" in
        --check) check_only=true ;;
        --with-htmx) with_htmx=true ;;
        *)
            echo "Usage: bash tools/build-css.sh [--check] [--with-htmx]" >&2
            exit 2
            ;;
    esac
done

cache_dir="${TAILWIND_CACHE_DIR:-.gradle/tailwind-4.3.5}"
case "$cache_dir" in
    /*) abs_cache_dir="$cache_dir" ;;
    *)  abs_cache_dir="$repo_root/$cache_dir" ;;
esac

tailwind_cli="$abs_cache_dir/node_modules/.bin/tailwindcss"
needs_install=false
if [ ! -x "$tailwind_cli" ]; then
    needs_install=true
fi
if [ "$with_htmx" = true ] && [ ! -f "$abs_cache_dir/node_modules/htmx.org/dist/htmx.min.js" ]; then
    needs_install=true
fi

if [ "$needs_install" = true ]; then
    mkdir -p "$abs_cache_dir"
    packages=(tailwindcss@4.3.5 @tailwindcss/cli@4.3.5)
    if [ "$with_htmx" = true ]; then
        packages+=(htmx.org@2.0.11)
    fi
    npm install --prefix "$abs_cache_dir" --no-audit --no-fund --prefer-offline "${packages[@]}"
fi

tmp_dir="$(mktemp -d)"
trap 'rm -rf "$tmp_dir"' EXIT

assets="src/main/resources/static/assets"
tailwind_input="src/main/frontend/tailwind.input.css"

NODE_PATH="$abs_cache_dir/node_modules" "$tailwind_cli" \
    --input "$tailwind_input" --output "$tmp_dir/tailwind-first.css" --minify
NODE_PATH="$abs_cache_dir/node_modules" "$tailwind_cli" \
    --input "$tailwind_input" --output "$tmp_dir/tailwind-second.css" --minify

if ! cmp -s "$tmp_dir/tailwind-first.css" "$tmp_dir/tailwind-second.css"; then
    echo "Tailwind CSS build is not deterministic (two passes differed)." >&2
    exit 1
fi

if [ "$check_only" = true ]; then
    if ! cmp -s "$tmp_dir/tailwind-first.css" "$assets/tailwind.css"; then
        echo "Compiled CSS is stale ($assets/tailwind.css). Run: bash tools/build-css.sh" >&2
        exit 1
    fi
    echo "Tailwind CSS parity OK ($assets/tailwind.css)."
    exit 0
fi

cp "$tmp_dir/tailwind-first.css" "$assets/tailwind.css"
if [ "$with_htmx" = true ]; then
    cp "$abs_cache_dir/node_modules/htmx.org/dist/htmx.min.js" "$assets/"
    cp "$abs_cache_dir/node_modules/htmx.org/LICENSE" "$assets/htmx.LICENSE"
    cp "$abs_cache_dir/node_modules/tailwindcss/LICENSE" "$assets/tailwind.LICENSE"
fi
echo "Rebuilt $assets/tailwind.css (two-pass byte-identical)."
