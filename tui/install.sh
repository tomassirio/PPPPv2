#!/bin/sh
# Installs pppp, the PPPPv2 terminal client.
#
#   curl -fsSL https://raw.githubusercontent.com/tomassirio/PPPPv2/main/tui/install.sh | sh
#   tui/install.sh            (from a checkout)
#   tui/install.sh --source   (build this checkout with Go instead of downloading)
#
# Downloads the newest release's binary for this machine (macOS or Linux, arm64 or amd64) into $PPPP_INSTALL_DIR
# (default ~/.local/bin). PPPP_VERSION=v2.2.49 picks a release. Run from a checkout with Go installed, it builds
# the code there when asked (--source) or when the release has no binary.
set -eu

repo=tomassirio/PPPPv2
dir=${PPPP_INSTALL_DIR:-$HOME/.local/bin}
here=$(cd "$(dirname "$0")" 2>/dev/null && pwd || true)

say() { printf '%s\n' "$*" >&2; }
die() { say "pppp install: $*"; exit 1; }

case $(uname -s) in
  Darwin) os=darwin ;;
  Linux) os=linux ;;
  *) die "only macOS and Linux are supported" ;;
esac
case $(uname -m) in
  arm64 | aarch64) arch=arm64 ;;
  x86_64 | amd64) arch=amd64 ;;
  *) die "unsupported CPU $(uname -m)" ;;
esac

mkdir -p "$dir"
tmp=$(mktemp "${TMPDIR:-/tmp}/pppp.XXXXXX")
trap 'rm -f "$tmp"' EXIT

from_source() {
  [ -n "$here" ] && [ -f "$here/go.mod" ] || die "no release binary for $os-$arch, and not run from a checkout to build"
  command -v go >/dev/null || die "building needs Go (https://go.dev/dl)"
  version=$(git -C "$here" describe --tags --always 2>/dev/null || echo dev)
  say "Building pppp $version from $here"
  (cd "$here" && go build -ldflags "-s -w -X main.version=$version" -o "$tmp" .)
}

if [ "${1:-}" = "--source" ]; then
  from_source
else
  if [ -n "${PPPP_VERSION:-}" ]; then
    url="https://github.com/$repo/releases/download/$PPPP_VERSION/pppp-$os-$arch"
  else
    url="https://github.com/$repo/releases/latest/download/pppp-$os-$arch"
  fi
  say "Downloading $url"
  if ! curl -fsL -o "$tmp" "$url"; then
    say "No binary there"
    from_source
  fi
fi

chmod +x "$tmp"
mv "$tmp" "$dir/pppp"
trap - EXIT
say "Installed $("$dir/pppp" version) to $dir/pppp"

case ":$PATH:" in
  *":$dir:"*) ;;
  *) say "" ; say "$dir is not on your PATH. Add this to your shell's profile (~/.zshrc, ~/.bashrc):"
     say "  export PATH=\"$dir:\$PATH\"" ;;
esac
say ""
say "Next: pppp login, then pppp"
