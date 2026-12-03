#!/usr/bin/env bash
# Rust workspace 检查：check + fmt + clippy + test（sodam-core + sodam-ffi）。
#
# 用法：
#   scripts/check.sh             完整检查（编译 + fmt + clippy + test）
#   scripts/check.sh --fmt-only  只检查格式
set -euo pipefail
cd "$(dirname "$0")/.."

if [[ "${1:-}" == "--fmt-only" ]]; then
    cargo fmt --all -- --check
    echo "格式化检查通过 ✅"
    exit 0
fi

if [[ $# -gt 0 ]]; then
    echo "用法：$0 [--fmt-only]" >&2
    exit 2
fi

JOBS="${SODAM_BUILD_JOBS:-4}"

echo "== cargo check（jobs=${JOBS}）=="
CARGO_BUILD_JOBS="${JOBS}" cargo check --offline --workspace

echo "== cargo fmt --check =="
cargo fmt --all -- --check

echo "== cargo clippy（-D warnings）=="
CARGO_BUILD_JOBS="${JOBS}" cargo clippy --offline --workspace --all-targets -- -D warnings

echo "== cargo test =="
CARGO_BUILD_JOBS="${JOBS}" cargo test --offline --workspace

echo "全部通过 ✅"
