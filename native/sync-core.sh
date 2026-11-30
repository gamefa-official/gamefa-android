#!/usr/bin/env bash
# gamefa (owner 2026-11-25: "our own core for Android, but one that can be updated: if VI Translator gives a good update,
# we check it and update too"): ONE core for Gamefa PC and Android = the PC repository's (gamefa-translator-pc, a fork of
# vi-translator-desktop with VI Translator as its `upstream`). A VI Translator update is merged and tested in the PC repo
# first; then this copies that core here (its commit in native/gamefa-core/FROM), and CI builds the phone library from it.
#   native/sync-core.sh [path to gamefa-translator-pc]   (default ~/gamefa-translator-pc, its committed HEAD)
set -euo pipefail
cd "$(dirname "$0")"
PC="${1:-$HOME/gamefa-translator-pc}"
SHA=$(git -C "$PC" rev-parse HEAD)
OUT=gamefa-core
rm -rf "$OUT.new" && mkdir -p "$OUT.new"
# (the committed files only: no build output, nothing uncommitted)
# (and the files of ui/ the core builds in: the TV and live pages, their scripts, fonts and words)
git -C "$PC" archive "$SHA" Cargo.lock core ui/common.js ui/fonts ui/fonts.css ui/i18n ui/i18n.js ui/live.html ui/snapshot.js ui/tv.html | tar -x -C "$OUT.new"
# the workspace: the core and its phone library only (the desktop app is not built here)
cat > "$OUT.new/Cargo.toml" <<'TOML'
[workspace]
resolver = "3"
members = ["core", "core/ffi"]

[workspace.package]
version = "1.3.9"

[profile.dev.package."*"]
opt-level = 2

[profile.dev]
opt-level = 1
TOML
grep -A3 '^\[profile.release' "$PC/Cargo.toml" >> "$OUT.new/Cargo.toml" || true
echo "$SHA" > "$OUT.new/FROM"
rm -rf "$OUT" && mv "$OUT.new" "$OUT"
echo "core from gamefa-translator-pc $SHA -> native/$OUT ($(du -sh "$OUT" | cut -f1))"
