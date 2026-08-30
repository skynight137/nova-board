#!/usr/bin/env bash

set -euo pipefail

# ── Version config (single source of truth — change here) ─────────────────────
JAVA_MAJOR="24"
NODE_MAJOR="24"
PYTHON_VERSION="3.14"
ANDROID_PLATFORM="android-37.0"
ANDROID_BUILD_TOOLS="37.0.0"
CMDLINE_TOOLS_URL="https://dl.google.com/android/repository/commandlinetools-linux-11076708_latest.zip"
OPENCODE_PACKAGE="opencode-ai"
JAVA_TOOL_OPTS_VALUE="-XX:-UsePerfData --enable-native-access=ALL-UNNAMED"

# AI coding tools install URLs (use --version for checker)
CLAUDE_INSTALL_URL="https://claude.ai/install.sh"
HERMES_INSTALL_URL="https://hermes-agent.nousresearch.com/install.sh"
OPENCODE_INSTALL_URL="https://opencode.ai/install"

# ── Paths (all persistent: $HOME is wiped on restart, $WORKSPACE is not) ───────
WORKSPACE="$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$WORKSPACE"

# XDG Base Directory defaults — check if XDG_ is already set (outside Replit),
# fallback to $WORKSPACE (persistent), then $HOME (default XDG spec).
XDG_CONFIG_HOME="${XDG_CONFIG_HOME:-${WORKSPACE:-$HOME}/.config}"
XDG_DATA_HOME="${XDG_DATA_HOME:-${WORKSPACE:-$HOME}/.local/share}"
XDG_CACHE_HOME="${XDG_CACHE_HOME:-${WORKSPACE:-$HOME}/.cache}"
XDG_STATE_HOME="${XDG_STATE_HOME:-${WORKSPACE:-$HOME}/.local/state}"
export XDG_CONFIG_HOME XDG_DATA_HOME XDG_CACHE_HOME XDG_STATE_HOME

# Global install layout: binaries in .local/bin, payload in .local/share.
PREFIX="$WORKSPACE/.local"
BIN="$PREFIX/bin"
SHARE="$PREFIX/share"

JAVA_HOME="$SHARE/java"
SDK="$SHARE/android-sdk"
VENV="$SHARE/venv"                 # Python virtualenv, version = $PYTHON_VERSION (uv-managed)
NODE_DIR="$SHARE/node"             # Node.js (managed tarball)
UV_PYTHON_DIR="$SHARE/uv-python"   # uv-downloaded interpreters (persistent)
GRADLE_USER_HOME="$WORKSPACE/.gradle"
SKILL_ROOT="$WORKSPACE/.agents/skills"

# Official OpenCode config dir; honors an existing env var, otherwise the
# upstream default. NOTE: unlike everything else in .local/share, this lives
# under $HOME, so it does NOT survive a $HOME wipe (see path comment above).
OPENCODE_CONFIG_DIR="$XDG_CONFIG_HOME/opencode"

BASHRC="$WORKSPACE/.bashrc"
BASHRC_TEMPLATE="$HOME/.bashrc"

# Make our binaries discoverable for the rest of this script run. Tool bin dirs
# are added directly (not symlinked) since multi-binary tools resolve all their
# binaries without maintaining individual symlinks. $VENV/bin is included so
# python/pip resolve immediately.
export PATH="$BIN:$JAVA_HOME/bin:$SDK/cmdline-tools/bin:$SDK/platform-tools:$NODE_DIR/bin:$VENV/bin:$PATH"

# ── State flags ───────────────────────────────────────────────────────────────
INSTALL_ANDROID=false
INSTALL_PYTHON=false
INSTALL_NODE=false
INSTALL_OPENCODE=false
INSTALL_OLLAMA=false
INSTALL_CLAUDE=false
INSTALL_HERMES=false
INSTALL_ALL=false
DOCTOR=false
CLEAN=false
CLEAN_TARGET="all"
SKILL_REPOS=()
# Exit trap accumulator — multiple functions can register cleanup actions
# without overwriting each other's traps.
_EXIT_ACTIONS=()
add_exit_action() { _EXIT_ACTIONS+=("$1"); }
_run_exit_actions() {
  local rc=$?
  local action
  for action in "${_EXIT_ACTIONS[@]}"; do
    eval "$action" || true
  done
  exit $rc
}
trap '_run_exit_actions' EXIT

# ── Helpers ───────────────────────────────────────────────────────────────────
COL_GREEN="\033[0;32m"
COL_YELLOW="\033[1;33m"
COL_RED="\033[0;31m"
COL_RESET="\033[0m"
COL_BOLD="\033[1m"

step() { echo -e "\n${COL_BOLD}▶ $*${COL_RESET}"; }
ok()   { echo -e "  ${COL_GREEN}✓${COL_RESET} $*"; }
skip() { echo -e "  ${COL_YELLOW}→ skip:${COL_RESET} $* (already installed)"; }
warn() { echo -e "  ${COL_YELLOW}⚠${COL_RESET}  $*"; }
die()  { echo -e "\n  ${COL_RED}✗ ERROR:${COL_RESET} $*\n"; exit 1; }

need_cmd() { command -v "$1" &>/dev/null || die "'$1' not found — required to continue"; }

wait_for_jobs() {
  local context="$1"
  shift
  local failed=0
  local pid
  for pid in "$@"; do
    if ! wait "$pid"; then
      failed=1
    fi
  done
  (( failed == 0 )) || die "$context failed"
}

usage() {
  cat <<USAGE
Usage: bash scripts/setup.sh [options]

Provision a persistent local development toolchain under the workspace
(.local/bin for binaries, .local/share for payload). Everything is wired into
the workspace .bashrc so commands run directly — no 'source env.sh' needed.

Options:
  --all                Install every component below (default when no flag given)
  --android-tools      Install Java $JAVA_MAJOR and the Android SDK build toolchain
  --python             Install Python $PYTHON_VERSION (via uv) into a managed virtualenv
  --node               Install a managed Node.js (tarball) into .local/share/node
  --oc                 Install OpenCode via ECC into .opencode
  --ollama             Install Ollama (LLM runtime) into .local
  --claude             Install Claude Code AI coding tool (curl -fsSL $CLAUDE_INSTALL_URL)
  --hermes             Install Hermes Agent AI assistant (curl -fsSL $HERMES_INSTALL_URL)
  --doctor             Verify the toolchain (no install) — prints versions + flags
  --clean [target]     Remove installed toolchain artifacts.
                        --clean (or --clean all) removes everything;
                         --clean node|python|uv|android-tools|oc|ollama|claude|hermes|skills removes one.
  --skills <repositories>
                        Install one or more skill repositories into
                        .agents/skills/<owner>/<skill-name>/
                        Stop the list before the next option.
  -h, --help           Show this help

Examples:
  bash scripts/setup.sh                  # full provisioning
  bash scripts/setup.sh --android-tools
  bash scripts/setup.sh --python --node
  bash scripts/setup.sh --skills mattpocock-skills coreyhaines31/marketingskills
  bash scripts/setup.sh --clean          # remove the entire toolchain
  bash scripts/setup.sh --clean node     # remove just Node.js

After setup, every new shell sources the generated .bashrc automatically, so
'java', 'python', 'node', 'adb', and 'opencode' are on PATH directly.
USAGE
}

parse_args() {
  while (($# > 0)); do
    case "$1" in
      --all) INSTALL_ALL=true ;;
      --android-tools) INSTALL_ANDROID=true ;;
      --python) INSTALL_PYTHON=true ;;
      --node) INSTALL_NODE=true ;;
      --oc) INSTALL_OPENCODE=true ;;
      --ollama) INSTALL_OLLAMA=true ;;
      --claude) INSTALL_CLAUDE=true ;;
      --hermes) INSTALL_HERMES=true ;;
      --doctor) DOCTOR=true ;;
      --clean)
        CLEAN=true
        CLEAN_TARGET="all"
        if (($# > 1)) && [[ "$2" != --* ]]; then
          CLEAN_TARGET="$2"
          shift
        fi
        ;;
      --skills)
        shift
        (($# > 0)) || die "--skills requires at least one repository"
        local found_skill=false
        while (($# > 0)) && [[ "$1" != --* ]]; do
          SKILL_REPOS+=("$1")
          found_skill=true
          shift
        done
        $found_skill || die "--skills requires at least one repository"
        continue
        ;;
      -h|--help)
        usage
        exit 0
        ;;
      *)
        die "Unknown option '$1'. Use --help for usage."
        ;;
    esac
    shift
  done

  # Default to a full provisioning when nothing specific was requested.
  if ! $CLEAN && ! $INSTALL_ANDROID && ! $INSTALL_PYTHON && ! $INSTALL_NODE && \
     ! $INSTALL_OPENCODE && ! $INSTALL_OLLAMA && ! $INSTALL_CLAUDE && ! $INSTALL_HERMES && \
     [[ ! ${SKILL_REPOS[*]+${SKILL_REPOS[*]}} ]] && ! $DOCTOR; then
    INSTALL_ALL=true
  fi

  if $INSTALL_ALL; then
    INSTALL_ANDROID=true
    INSTALL_PYTHON=true
    INSTALL_NODE=true
    INSTALL_OPENCODE=true
    INSTALL_OLLAMA=true
    INSTALL_CLAUDE=true
    INSTALL_HERMES=true
  fi
}

assert_non_empty_tree() {
  local root="$1"
  local label="$2"
  [[ -n "$(find "$root" -type f -print -quit)" ]] \
    || die "$label produced no files: $root"
}

# ── Skills ───────────────────────────────────────────────────────────────────
install_skill_repo() {
  local repository="$1"
  local source="$repository"
  if [[ "$source" == "mattpocock-skills" ]]; then
    source="mattpocock/skills"
  fi
  local owner="${source%%/*}"
  local repository_name="${source##*/}"
  local stage="$SKILL_STAGE/$owner/$repository_name"

  step "Installing skills from $source"
  mkdir -p "$stage"
  printf '{"name":"skill-stage","private":true}\n' > "$stage/package.json"
  (
    cd "$stage"
    npx -y skills add "$source" --agent codex --skill '*' --yes --copy
  )

  [[ -d "$stage/.agents/skills" ]] \
    || die "Skill installer produced no .agents/skills directory for $source"
  assert_non_empty_tree "$stage/.agents/skills" "$source installer"

  mkdir -p "$SKILL_ROOT/$owner"
  rsync -a "$stage/.agents/skills/" "$SKILL_ROOT/$owner/"
  assert_non_empty_tree "$SKILL_ROOT/$owner" "$source synchronization"
  ok "Synchronized $source → .agents/skills/$owner"
}

install_skills() {
  [[ ${SKILL_REPOS[*]+${SKILL_REPOS[*]}} ]] || return 0

  need_cmd npx
  need_cmd rsync
  mkdir -p "$SKILL_ROOT"
  SKILL_STAGE="$(mktemp -d "${TMPDIR:-/tmp}/skills.XXXXXX")"
  add_exit_action 'rm -rf -- "${SKILL_STAGE:-}"'

  for repository in ${SKILL_REPOS[@]+"${SKILL_REPOS[@]}"}; do
    install_skill_repo "$repository"
  done
}

# ── Editable .bashrc (replaces the old per-shell env.sh) ──────────────────────
# The managed block is PREPENDED (not appended): the Replit base script does an
# early `return` in agent/workflow shells, so an appended block would never run
# there. Prepending guarantees the toolchain is on PATH in every shell mode.
emit_managed_block() {
  # Build PATH from known tool locations. Each dir is added only if it exists,
  # so the bashrc adapts to whatever was actually installed.
  local path_entries="\$BIN:\$VENV/bin"
  [[ -d "$JAVA_HOME/bin" ]]              && path_entries="$path_entries:$JAVA_HOME/bin"
  [[ -d "$SDK/cmdline-tools/bin" ]]      && path_entries="$path_entries:$SDK/cmdline-tools/bin"
  [[ -d "$SDK/platform-tools" ]]         && path_entries="$path_entries:$SDK/platform-tools"
  [[ -d "$SDK/emulator" ]]               && path_entries="$path_entries:$SDK/emulator"
  [[ -d "$NODE_DIR/bin" ]]               && path_entries="$path_entries:$NODE_DIR/bin"
  [[ -d "$SHARE/opencode/bin" ]]         && path_entries="$path_entries:$SHARE/opencode/bin"
  [[ -d "$SHARE/claude/bin" ]]           && path_entries="$path_entries:$SHARE/claude/bin"
  [[ -d "$SHARE/hermes/hermes-agent/venv/bin" ]] && path_entries="$path_entries:$SHARE/hermes/hermes-agent/venv/bin"
  [[ -d "$SHARE/ollama/bin" ]]           && path_entries="$path_entries:$SHARE/ollama/bin"
  # Add npm global prefix so `npm i -g` binaries are on PATH.
  local npm_prefix
  npm_prefix="$(npm prefix -g 2>/dev/null || echo "$WORKSPACE/.npm-global")"
  path_entries="$path_entries:$npm_prefix/bin"

  cat <<EOF
# >>> toolchain >>>
export JAVA_HOME="$JAVA_HOME"
export ANDROID_HOME="$SDK"
export GRADLE_USER_HOME="$GRADLE_USER_HOME"
export JAVA_TOOL_OPTIONS="$JAVA_TOOL_OPTS_VALUE"
export UV_PYTHON_INSTALL_DIR="$UV_PYTHON_DIR"
export UV_PYTHON_PREFERENCE="managed"
export UV_PYTHON_DOWNLOADS="auto"
export UV_PROJECT_ENVIRONMENT=".venv"
export VIRTUAL_ENV="$VENV"
export OPENCODE_CONFIG_DIR="$OPENCODE_CONFIG_DIR"
export OLLAMA_MODELS="$SHARE/ollama/models"

# XDG Base Directory — relocates config/data/cache/state under \$WORKSPACE
# (persistent) instead of \$HOME (wiped on restart). Every XDG-aware tool's
# state survives resets. Set all four together: partial overrides are silent
# bugs. Check with: \`opencode debug paths\`.
export XDG_CONFIG_HOME="$XDG_CONFIG_HOME"
export XDG_DATA_HOME="$XDG_DATA_HOME"
export XDG_CACHE_HOME="$XDG_CACHE_HOME"
export XDG_STATE_HOME="$XDG_STATE_HOME"

# Path additions — each tool's own bin dir is added directly (not symlinked
# into .local/bin) so multi-binary tools (java, android, node, ...) resolve
# all their binaries without maintaining individual symlinks. \$BIN holds
# explicit links for small single-binary tools; \$VENV/bin is the python
# venv; npm global prefix covers \`npm i -g\` installs.
# NB: \$PATH is intentionally escaped so it resolves against *each new
# shell's own* PATH — unescaped bakes this script's transient PATH in.
export PATH="$path_entries:\$PATH"

# Project shortcuts — defined as FUNCTIONS (not aliases) so they also work in
# non-interactive/agent shells, where alias expansion is disabled.
gw()      { ./gradlew "\$@"; }
nb-test() { ./gradlew :android:testDebugUnitTest "\$@"; }
nb-build() { ./gradlew :android:assembleDebug "\$@"; }
nb-fmt()  { ./gradlew spotlessApply "\$@"; }
nb-check() { ./gradlew spotlessCheck "\$@"; }

# alias
alias c='clear'
alias q='exit'
alias oc='opencode'
alias off='replit shutdown'

# <<< toolchain <<<
EOF
}

write_bashrc() {
  step "Configuring workspace .bashrc"
  if [[ ! -f "$BASHRC" ]]; then
    if [[ -f "$BASHRC_TEMPLATE" ]]; then
      cp "$BASHRC_TEMPLATE" "$BASHRC"
      ok "Created editable .bashrc from template"
    else
      printf '# Managed .bashrc (base template unavailable)\n' > "$BASHRC"
      warn "base template missing; wrote minimal .bashrc"
    fi
  fi
  # The template may be read-only; ensure we can edit it.
  chmod u+rw "$BASHRC" 2>/dev/null || true

  # Strip any prior managed block (old or new markers) so re-runs stay clean.
  sed -i '/# >>> toolchain >>>/,/# <<< toolchain <<</d' "$BASHRC"

  # Prepend a fresh managed block ahead of the (preserved) base + user blocks.
  local tmp
  tmp="$(mktemp)"
  { emit_managed_block; cat "$BASHRC"; } > "$tmp"
  mv "$tmp" "$BASHRC"
  ok ".bashrc updated → $BASHRC (toolchain prepended; user block preserved)"
}

update_replit_bashrc() {
  local replit="$WORKSPACE/.replit"
  if [[ ! -f "$replit" ]]; then
    printf '[userenv.shared]\nREPLIT_BASHRC = "/home/runner/workspace/.bashrc"\n' > "$replit"
    ok "Created $replit with REPLIT_BASHRC -> /home/runner/workspace/.bashrc"
    return 0
  fi

  if grep -q 'REPLIT_BASHRC' "$replit"; then
    if grep -q 'REPLIT_BASHRC = "/home/runner/workspace/.bashrc"' "$replit"; then
      skip "REPLIT_BASHRC already points to workspace/.bashrc"
    else
      sed -i 's#^[[:space:]]*REPLIT_BASHRC[[:space:]]*=[[:space:]]*".*"#REPLIT_BASHRC = "/home/runner/workspace/.bashrc"#' "$replit"
      ok "Updated REPLIT_BASHRC -> /home/runner/workspace/.bashrc"
    fi
    return 0
  fi

  # Key absent — add it. If there is a [userenv.shared] section, insert just
  # after it; otherwise append a fresh [userenv.shared] section.
  if grep -q '^\[userenv.shared\]' "$replit"; then
    sed -i '/^\[userenv.shared\]/a REPLIT_BASHRC = "/home/runner/workspace/.bashrc"' "$replit"
  else
    printf '\n[userenv.shared]\nREPLIT_BASHRC = "/home/runner/workspace/.bashrc"\n' >> "$replit"
  fi
  ok "Added REPLIT_BASHRC -> /home/runner/workspace/.bashrc"
}

# ── Doctor (no-install self-check) ─────────────────────────────────────────────
doctor() {
  step "Environment doctor"
  local fail=0
  local name cmd ver

  check_tool() {
    name="$1"; cmd="$2"
    if command -v "$cmd" &>/dev/null; then
      ver="$("$cmd" --version 2>&1 | grep -v '^Picked up' | head -1)"
      ok "$name: $ver"
    else
      warn "$name: NOT FOUND ($cmd)"
      fail=1
    fi
  }

  check_tool "Java" java
  check_tool "Android SDK (adb)" adb
  check_tool "Python" python
  check_tool "pip" pip
  check_tool "Node" node
  check_tool "npm" npm
  check_tool "OpenCode" "$SHARE/opencode/bin/opencode"
  check_tool "Ollama" ollama
  check_tool "Claude" "$SHARE/claude/bin/claude"
  check_tool "Hermes" "$SHARE/hermes/hermes-agent/venv/bin/hermes"

  if [[ -x "$WORKSPACE/gradlew" ]]; then
    ok "gradlew present"
  else
    warn "gradlew missing in $WORKSPACE"
    fail=1
  fi

  case ":$PATH:" in
    *":$BIN:"*)   ok ".local/bin on PATH" ;;
    *)            warn ".local/bin NOT on PATH (open a new shell)" ; fail=1 ;;
  esac
  case ":$PATH:" in
    *":$VENV/bin:"*) ok "venv bin on PATH" ;;
    *)                warn "venv bin NOT on PATH (open a new shell)" ; fail=1 ;;
  esac

  if (( fail == 0 )); then
    ok "All checks passed"
  else
    warn "Some checks failed — re-run: bash scripts/setup.sh"
  fi
  return $fail
}

# ── Android toolchain ─────────────────────────────────────────────────────────
accept_licenses() {
  mkdir -p "$SDK/licenses"
  printf "\n8933bad161af4178b1185d1a37fbf41ea5269c55\n"          > "$SDK/licenses/android-sdk-license"
  printf "\n84831b9409646a918e30573bab4c9c91346d8abd\n"          >> "$SDK/licenses/android-sdk-license"
  printf "\nd56f5187479451eabf01fb78af6dfcb131a6481e\n"          >> "$SDK/licenses/android-sdk-license"
  printf "\n601085b94cd77f0b54ff86406957099ebe79c4d7\n"          >> "$SDK/licenses/android-sdk-license"
  printf "\n33b6a2b64607f11b759f320ef9dff4ae5c47d97a\n"           > "$SDK/licenses/google-gdk-license"
  printf "\nd56f5187479451eabf01fb78af6dfcb131a6481e\n"           > "$SDK/licenses/android-googletv-license"
  printf "\n601085b94cd77f0b54ff86406957099ebe79c4d7\n"           > "$SDK/licenses/android-sdk-preview-license"
  ok "SDK license files written"

  echo "  Running sdkmanager --licenses (auto-accepting all)..."
  local log_file
  local -a pipeline_status
  log_file="$(mktemp)"
  set +e
  yes | ANDROID_HOME="$SDK" \
        JAVA_HOME="$JAVA_HOME" \
        JAVA_TOOL_OPTIONS="$JAVA_TOOL_OPTS_VALUE" \
        "$SDK/cmdline-tools/bin/sdkmanager" \
          --sdk_root="$SDK" --licenses >"$log_file" 2>&1
  pipeline_status=("${PIPESTATUS[@]}")
  set -e
  if (( pipeline_status[1] != 0 )); then
    cat "$log_file" >&2
    rm -f "$log_file"
    die "sdkmanager license acceptance failed"
  fi
  grep -v "^$" "$log_file" | grep -v "^-" | grep -v "^Terms" | tail -5 || true
  rm -f "$log_file"
  ok "Licenses accepted"
}

install_cmdline_tools() {
  if [[ -x "$SDK/cmdline-tools/bin/sdkmanager" ]]; then
    skip "cmdline-tools"
    return
  fi

  TMP_ZIP="$SHARE/_cmdline-tools.zip"
  TMP_DIR="$SHARE/_cmdline-tools-extract"
  echo "  Downloading cmdline-tools..."
  wget -q --show-progress -O "$TMP_ZIP" "$CMDLINE_TOOLS_URL" \
    || die "cmdline-tools download failed"
  echo "  Extracting cmdline-tools..."
  mkdir -p "$TMP_DIR"
  unzip -q "$TMP_ZIP" -d "$TMP_DIR"
  mv "$TMP_DIR/cmdline-tools" "$SDK/cmdline-tools"
  rm -rf "$TMP_DIR" "$TMP_ZIP"
  chmod +x "$SDK/cmdline-tools/bin/sdkmanager"
  ok "cmdline-tools installed → $SDK/cmdline-tools"
}

install_java() {
  if [[ -x "$JAVA_HOME/bin/java" ]]; then
    INSTALLED_JAVA_MAJOR="$("$JAVA_HOME/bin/java" --version 2>&1 |
      grep -oE '[0-9]+\.[0-9]+\.[0-9]+' | head -1 | cut -d. -f1)"
    [[ "$INSTALLED_JAVA_MAJOR" == "$JAVA_MAJOR" ]] ||
      die "Java at $JAVA_HOME is major version ${INSTALLED_JAVA_MAJOR:-unknown}; expected $JAVA_MAJOR"
    skip "Java — $("$JAVA_HOME/bin/java" --version 2>&1 | grep -v '^Picked up' | head -1)"
    return
  fi

  TMP_TGZ="$SHARE/_jdk$JAVA_MAJOR.tar.gz"
  TMP_DIR="$SHARE/_jdk$JAVA_MAJOR-extract"

  echo "  Downloading Eclipse Temurin JDK $JAVA_MAJOR (latest GA)..."
  wget -q --show-progress -L \
    --header="Accept: application/octet-stream" \
    "https://api.adoptium.net/v3/binary/latest/${JAVA_MAJOR}/ga/linux/x64/jdk/hotspot/normal/eclipse" \
    -O "$TMP_TGZ" \
    || die "JDK $JAVA_MAJOR download failed. Check https://adoptium.net for manual download."

  echo "  Extracting Java..."
  mkdir -p "$TMP_DIR"
  tar -xzf "$TMP_TGZ" -C "$TMP_DIR"

  EXTRACTED=$(ls "$TMP_DIR")
  [[ -n "$EXTRACTED" ]] || die "JDK extraction produced empty directory"
  mv "$TMP_DIR/$EXTRACTED"/* "$JAVA_HOME/"
  rm -rf "$TMP_DIR" "$TMP_TGZ"

  ok "Java installed → $JAVA_HOME  ($("$JAVA_HOME/bin/java" --version 2>&1 | grep -v '^Picked up' | head -1))"
}

install_sdk_pkg() {
  local pkg="$1"
  local check_path="$2"
  local label="$3"

  if [[ -e "$SDK/$check_path" ]]; then
    skip "$label"
    return
  fi
  echo "  Installing $label..."
  local log_file
  log_file="$(mktemp)"
  if ! ANDROID_HOME="$SDK" \
    JAVA_HOME="$JAVA_HOME" \
    JAVA_TOOL_OPTIONS="$JAVA_TOOL_OPTS_VALUE" \
      "$SDK/cmdline-tools/bin/sdkmanager" \
      --sdk_root="$SDK" "$pkg" >"$log_file" 2>&1; then
    cat "$log_file" >&2
    rm -f "$log_file"
    die "Android SDK package installation failed: $pkg"
  fi
  grep -Ev "^$|^\[=|Preparing|Unzipping|Warning: File|^Done" "$log_file" |
    tail -5 || true
  rm -f "$log_file"
  ok "$label installed"
}

install_android_tools() {
  step "Android toolchain preflight"
  need_cmd wget
  need_cmd unzip
  need_cmd tar
  need_cmd curl
  AVAIL_GB=$(df --output=avail -BG "$WORKSPACE" | tail -1 | tr -d 'G' | xargs)
  echo "  Workspace disk: ${AVAIL_GB} GB available (need ~5 GB)"
  [[ "$AVAIL_GB" -ge 5 ]] || die "Need at least 5 GB free on $WORKSPACE. Currently ${AVAIL_GB} GB."

  step "Creating persistent toolchain directories"
  mkdir -p "$SDK" "$JAVA_HOME" "$GRADLE_USER_HOME" "$BIN" "$SHARE"
  ok "Created: $SHARE/{android-sdk, java} and $GRADLE_USER_HOME"

  step "Android cmdline-tools and Java prerequisites"
  install_cmdline_tools &
  cmdline_tools_pid=$!
  install_java &
  java_pid=$!
  wait_for_jobs "Android prerequisite installation" "$cmdline_tools_pid" "$java_pid"

  step "SDK licenses"
  accept_licenses

  step "Android SDK packages"
  install_sdk_pkg "platform-tools" "platform-tools/adb" "platform-tools"
  install_sdk_pkg "platforms;$ANDROID_PLATFORM" "platforms/$ANDROID_PLATFORM/android.jar" "Android platform $ANDROID_PLATFORM"
  install_sdk_pkg "build-tools;$ANDROID_BUILD_TOOLS" "build-tools/$ANDROID_BUILD_TOOLS/aapt2" "Android build tools $ANDROID_BUILD_TOOLS"

  step "Adding Android toolchain bin dirs to PATH"
  ok "Android bin dirs registered"

  step "Writing local.properties"
  cat > "$WORKSPACE/local.properties" <<EOF
sdk.dir=$SDK
EOF
  ok "local.properties written → local.properties"

  step "Verification"
  export JAVA_HOME="$JAVA_HOME"
  export ANDROID_HOME="$SDK"
  export PATH="$JAVA_HOME/bin:$SDK/platform-tools:$BIN:$PATH"
  if "$JAVA_HOME/bin/java" --version &>/dev/null; then
    ok "Java $JAVA_MAJOR: $("$JAVA_HOME/bin/java" --version 2>&1 | grep -v '^Picked up' | head -1)"
  else
    warn "Java $JAVA_MAJOR — verification failed"
  fi
  if "$SDK/platform-tools/adb" --version &>/dev/null; then
    ok "Android SDK: $ANDROID_HOME"
  else
    warn "Android SDK — adb not found"
  fi
}

# ── Python (uv-managed — see PYTHON_VERSION at top) ─────────────────────────────
ensure_uv() {
  if command -v uv &>/dev/null || [[ -x "$BIN/uv" ]]; then
    return 0
  fi
  need_cmd curl
  step "Installing uv"
  local installer="$SHARE/_uv-install.sh"
  curl -LsSf https://astral.sh/uv/install.sh -o "$installer" \
    || die "uv installer download failed"
  chmod +x "$installer"
  UV_INSTALL_DIR="$BIN" bash "$installer" || die "uv install failed"
  rm -f "$installer"
  [[ -x "$BIN/uv" ]] || die "uv install did not produce $BIN/uv"
  ok "uv installed → $BIN/uv"
}

install_python() {
  step "Python $PYTHON_VERSION via uv"
  mkdir -p "$BIN" "$SHARE" "$UV_PYTHON_DIR"
  ensure_uv
  export UV_PYTHON_INSTALL_DIR="$UV_PYTHON_DIR"

  UV_BIN="$(command -v uv || true)"
  [[ -x "$BIN/uv" ]] && UV_BIN="$BIN/uv"
  [[ -n "$UV_BIN" ]] || die "uv not found; ensure .local/bin/uv exists before --python"

  if [[ -x "$VENV/bin/python" ]]; then
    skip "Python — $("$VENV/bin/python" --version 2>&1)"
  else
    "$UV_BIN" python install "$PYTHON_VERSION" || die "uv python $PYTHON_VERSION install failed"
    "$UV_BIN" venv --seed --python "$PYTHON_VERSION" "$VENV" || die "venv creation failed"
  fi

  # Repair environments created without pip (e.g. an older, unseeded venv).
  if [[ ! -x "$VENV/bin/pip" ]]; then
    "$UV_BIN" pip install --python "$VENV" pip setuptools wheel \
      || warn "pip seed failed; uv pip still works in $VENV"
  fi

  ok "Python venv → $VENV ($("$VENV/bin/python" --version 2>&1))"
}

# ── Node.js (managed tarball) ──────────────────────────────────────────────────
install_node() {
  step "Node.js (managed tarball)"
  mkdir -p "$BIN" "$SHARE"

  if [[ -x "$NODE_DIR/bin/node" ]]; then
    skip "Node.js — $("$NODE_DIR/bin/node" --version 2>&1)"
    return
  fi

  need_cmd wget
  need_cmd curl
  local idx="https://nodejs.org/dist/latest-v${NODE_MAJOR}.x/"
  local tar
  tar=$(curl -fsSL "$idx" | grep -oE "node-v[0-9]+\.[0-9]+\.[0-9]+-linux-x64\.tar\.xz" | head -1)
  [[ -n "$tar" ]] || die "Could not resolve Node.js tarball from $idx"
  local url="$idx$tar"
  local tmp="$SHARE/_node.tar.xz"

  echo "  Downloading $tar..."
  wget -q --show-progress -O "$tmp" "$url" || die "Node.js download failed"

  mkdir -p "$NODE_DIR"
  tar -xJf "$tmp" -C "$SHARE"
  # Derive the extracted top-level directory from the archive itself rather
  # than guessing its name (it keeps the -linux-x64 suffix).
  local extracted="$SHARE/$(tar -tf "$tmp" | head -1 | cut -d/ -f1)"
  [[ -n "$extracted" && -d "$extracted" ]] || die "Node.js extraction produced no directory"
  cp -a "$extracted"/. "$NODE_DIR"/
  rm -rf "$tmp" "$extracted"

  ok "Node.js → $NODE_DIR ($("$NODE_DIR/bin/node" --version))"
}

# ── OpenCode (curl installer — not npm) ──────────────────────────────────────
install_opencode() {
  step "OpenCode (curl installer)"
  if [[ -x "$SHARE/opencode/bin/opencode" ]]; then
    skip "opencode — $("$SHARE/opencode/bin/opencode" --version 2>&1 | grep -v '^Picked up' | head -1)"
    return
  fi

  need_cmd curl
  mkdir -p "$SHARE/opencode"
  local installer="$SHARE/_opencode-install.sh"
  curl -fsSL "$OPENCODE_INSTALL_URL" -o "$installer" \
    || die "could not download OpenCode installer from $OPENCODE_INSTALL_URL"
  chmod +x "$installer"

  # Installer hardcodes INSTALL_DIR=$HOME/.opencode/bin — patch it to use our
  # persistent share dir so the binary survives $HOME wipes.
  local opencode_bin_dir="$SHARE/opencode/bin"
  mkdir -p "$opencode_bin_dir"
  sed -i "s|^INSTALL_DIR=.*|INSTALL_DIR=\"$opencode_bin_dir\"|" "$installer"

  bash "$installer" --no-modify-path \
    || die "OpenCode installer failed"
  rm -f "$installer"

  [[ -x "$opencode_bin_dir/opencode" ]] \
    || die "OpenCode binary not found at $opencode_bin_dir/opencode"

  ok "opencode → $opencode_bin_dir"

  # Surface project-level agent docs to OpenCode: when the repo ships AGENTS.md and
  # CONTRIBUTING.md, link them into the persistent OpenCode config dir so OpenCode
  # reads the project's own instructions from $OPENCODE_CONFIG_DIR.
  if [[ -f "$WORKSPACE/AGENTS.md" && -f "$WORKSPACE/CONTRIBUTING.md" ]]; then
    for doc in AGENTS.md CONTRIBUTING.md; do
      if [[ -L "$OPENCODE_CONFIG_DIR/$doc" ]]; then
        skip "$OPENCODE_CONFIG_DIR/$doc -> $(readlink -f "$OPENCODE_CONFIG_DIR/$doc")"
      else
        if [[ -e "$OPENCODE_CONFIG_DIR/$doc" ]]; then
          mv "$OPENCODE_CONFIG_DIR/$doc" "$OPENCODE_CONFIG_DIR/$doc.bak"
          warn "moved existing $OPENCODE_CONFIG_DIR/$doc to $doc.bak"
        fi
        ln -sfn "$WORKSPACE/$doc" "$OPENCODE_CONFIG_DIR/$doc"
        ok "Symlinked $OPENCODE_CONFIG_DIR/$doc -> $WORKSPACE/$doc"
      fi
    done
  else
    warn "skipping AGENTS.md/CONTRIBUTING.md link (both not present in project root)"
  fi
}

# ── Ollama (LLM runtime) ──────────────────────────────────────────────────────
install_ollama() {
  step "Ollama (LLM runtime)"
  if [[ -x "$SHARE/ollama/bin/ollama" ]]; then
    skip "ollama — $("$SHARE/ollama/bin/ollama" --version 2>&1 | grep -v '^Picked up' | head -1)"
    return
  fi

  # The official Ollama installer needs zstd to decompress the release archive.
  # On Replit, apt is blocked but zstd ships in the Nix store — surface it on PATH.
  if ! command -v zstd >/dev/null; then
    local zstd_bin
    zstd_bin="$(ls -d /nix/store/*zstd-*-bin/bin 2>/dev/null | head -1)"
    if [[ -n "$zstd_bin" ]]; then
      export PATH="$zstd_bin:$PATH"
    fi
  fi

  # The official Ollama installer hardcodes /usr/local/bin, insists on `sudo`,
  # and ignores OLLAMA_INSTALL_DIR. Download it, patch it to install into our
  # toolchain layout (payload in .local/share, symlink in .local/bin) without
  # sudo/root, then run the patched script.
  need_cmd curl
  mkdir -p "$SHARE" "$BIN"
  local installer="$SHARE/_ollama-install.sh"
  curl -fsSL https://ollama.com/install.sh -o "$installer" \
    || die "could not download the Ollama installer"
  chmod +x "$installer"

  # Patch:
  #  - never invoke sudo (we install into our writable .local prefix)
  #  - drop the `-o0 -g0` install flags (cannot chown as a non-root user)
  #  - honor OLLAMA_INSTALL_DIR (payload -> .local/share) and OLLAMA_BIN_DIR
  #    (PATH symlink -> .local/bin) instead of the hardcoded /usr/local paths
  #  - neutralize the `OLLAMA_INSTALL_DIR=$(dirname $BINDIR)` recompute so our
  #    explicit data dir is preserved
  #  - the upstream archive lays the binary down at $OLLAMA_INSTALL_DIR/bin/ollama
  #    (not $OLLAMA_INSTALL_DIR/ollama); point the PATH symlink at the right file
  sed -i \
    -e 's/^SUDO="sudo"/SUDO=""/' \
    -e 's/ -o0 -g0//g' \
    -e 's#^OLLAMA_INSTALL_DIR=$(dirname ${BINDIR})#:#' \
    -e 's#\$OLLAMA_INSTALL_DIR/ollama" "$BINDIR/ollama"#$OLLAMA_INSTALL_DIR/bin/ollama" "$BINDIR/ollama"#' \
    -e "s#for BINDIR in /usr/local/bin /usr/bin /bin; do#OLLAMA_INSTALL_DIR=\"\${OLLAMA_INSTALL_DIR:-/usr/local}\"; OLLAMA_BIN_DIR=\"\${OLLAMA_BIN_DIR:-\$OLLAMA_INSTALL_DIR/bin}\"; for BINDIR in \"\$OLLAMA_BIN_DIR\"; do#" \
    "$installer"

  # Verify critical patch applied — if sudo is still present, upstream changed.
  if grep -q '^SUDO="sudo"' "$installer"; then
    rm -f "$installer"
    die "Ollama installer patch failed (sudo still present) — upstream may have changed. Report: https://github.com/ollama/ollama/releases"
  fi

  OLLAMA_INSTALL_DIR="$SHARE/ollama" OLLAMA_BIN_DIR="$SHARE/ollama/bin" bash "$installer" \
    || die "ollama installer failed"
  rm -f "$installer"
  # Payload binary lands at $SHARE/ollama/bin/ollama.
  [[ -x "$SHARE/ollama/bin/ollama" ]] \
    || die "ollama binary not found at $SHARE/ollama/bin/ollama"
  ok "ollama → $SHARE/ollama/bin/ollama"
}

# ── Claude Code (AI coding tool) ──────────────────────────────────────────────
install_claude() {
  step "Claude Code (AI coding tool)"
  if [[ -x "$SHARE/claude/bin/claude" ]]; then
    skip "claude — $("$SHARE/claude/bin/claude" --version 2>&1 | grep -v '^Picked up' | head -1)"
    return
  fi

  need_cmd curl
  mkdir -p "$SHARE/claude/bin"
  local installer="$SHARE/_claude-install.sh"
  curl -fsSL "$CLAUDE_INSTALL_URL" -o "$installer" \
    || die "could not download Claude installer from $CLAUDE_INSTALL_URL"
  chmod +x "$installer"

  # Installer hardcodes $HOME/.claude and $HOME/.local/bin. Run with HOME
  # pointed to our share dir so everything lands under $SHARE/claude/.
  HOME="$SHARE/claude" bash "$installer" \
    || die "Claude installer failed"
  rm -f "$installer"

  # Binary lands at $SHARE/claude/.local/bin/claude — move to $SHARE/claude/bin/.
  if [[ -x "$SHARE/claude/.local/bin/claude" ]]; then
    mv "$SHARE/claude/.local/bin/claude" "$SHARE/claude/bin/claude"
    rm -rf "$SHARE/claude/.local"
  fi

  [[ -x "$SHARE/claude/bin/claude" ]] \
    || die "Claude binary not found at $SHARE/claude/bin/claude"

  ok "claude → $SHARE/claude/bin/claude"
}

# ── Hermes Agent (AI agent assistant) ─────────────────────────────────────────
install_hermes() {
  step "Hermes Agent (AI agent assistant)"
  if [[ -x "$SHARE/hermes/hermes-agent/venv/bin/hermes" ]]; then
    skip "hermes — $("$SHARE/hermes/hermes-agent/venv/bin/hermes" --version 2>&1 | grep -v '^Picked up' | head -1)"
    return
  fi

  need_cmd curl
  mkdir -p "$SHARE/hermes"

  # The Hermes installer's own Python scripts need the `yaml` module (PyYAML)
  # at parse-time. Ensure it is present in the venv before invoking the installer.
  if [[ -x "$VENV/bin/pip" ]]; then
    "$VENV/bin/pip" install -q pyyaml \
      || warn "Could not pip-install pyyaml; Hermes installer may fail"
  elif command -v pip &>/dev/null; then
    pip install -q pyyaml \
      || warn "Could not pip-install pyyaml; Hermes installer may fail"
  fi

  local installer="$SHARE/_hermes-install.sh"
  curl -fsSL "$HERMES_INSTALL_URL" -o "$installer" \
    || die "could not download Hermes installer from $HERMES_INSTALL_URL"
  chmod +x "$installer"

  # Hermes installer supports HERMES_HOME env var for custom install location.
  HERMES_HOME="$SHARE/hermes" bash "$installer" --no-venv \
    || die "Hermes installer failed"
  rm -f "$installer"

  # Detect where the binary landed — HERMES_HOME/bin, HERMES_HOME/hermes-agent/venv/bin, etc.
  local hermes_bin=""
  if [[ -x "$SHARE/hermes/bin/hermes" ]]; then
    hermes_bin="$SHARE/hermes/bin"
  elif [[ -x "$SHARE/hermes/hermes-agent/venv/bin/hermes" ]]; then
    hermes_bin="$SHARE/hermes/hermes-agent/venv/bin"
  elif [[ -x "$SHARE/hermes/hermes-agent/hermes" ]]; then
    hermes_bin="$SHARE/hermes/hermes-agent"
  elif [[ -x "$SHARE/hermes/.venv/bin/hermes" ]]; then
    hermes_bin="$SHARE/hermes/.venv/bin"
  elif [[ -x "$SHARE/hermes/hermes" ]]; then
    hermes_bin="$SHARE/hermes"
  else
    hermes_bin="$(cd "$SHARE/hermes" && find . -name hermes -type f -executable -printf '%h' 2>/dev/null | head -1)"
    [[ -n "$hermes_bin" ]] || die "Hermes binary not found after install in $SHARE/hermes"
    hermes_bin="$SHARE/hermes/$hermes_bin"
  fi

  ok "hermes → $hermes_bin"
}

# ── Cleanup (removes installed toolchain artifacts) ────────────────────────────
rm_bin() { for b in "$@"; do rm -f "$BIN/$b"; done; }
rm_dir() { for d in "$@"; do rm -rf "$d"; done; }

# rm_tool removes an install dir and legacy symlinks.
rm_tool() {
  local tool="$1" dir="$2"
  rm -rf "$dir"
  rm_bin "$tool"
}

clean_android() {
  step "Removing Android toolchain (Java $JAVA_MAJOR + SDK)"
  rm_tool android "$JAVA_HOME"
  rm -rf "$SDK"
  ok "Android toolchain removed"
}

clean_python() {
  step "Removing Python $PYTHON_VERSION virtualenv"
  rm_dir "$VENV" "$UV_PYTHON_DIR"
  ok "Python environment removed (uv binary preserved)"
}

clean_uv() {
  step "Removing uv"
  rm -f "$BIN/uv"
  rm -rf "$HOME/.local/bin/uv" "$HOME/.cargo/bin/uv"
  ok "uv removed"
}

clean_node() {
  step "Removing Node.js"
  rm_tool node "$NODE_DIR"
  ok "Node.js removed"
}

clean_opencode() {
  step "Removing OpenCode"
  rm_tool opencode "$SHARE/opencode"
  # Also clean up any legacy npm-installed opencode.
  if command -v npm &>/dev/null && [[ -d "$WORKSPACE/node_modules/$OPENCODE_PACKAGE" ]]; then
    (cd "$WORKSPACE" && npm uninstall "$OPENCODE_PACKAGE") \
      || warn "npm uninstall $OPENCODE_PACKAGE failed — remove $WORKSPACE/node_modules/$OPENCODE_PACKAGE manually"
  fi
  rm -rf "$OPENCODE_CONFIG_DIR"
  ok "OpenCode removed"
}

clean_ollama() {
  step "Removing Ollama"
  rm_tool ollama "$SHARE/ollama"
  ok "Ollama removed"
}

clean_claude() {
  step "Removing Claude Code"
  rm_tool claude "$SHARE/claude"
  ok "Claude Code removed"
}

clean_hermes() {
  step "Removing Hermes Agent"
  rm_tool hermes "$SHARE/hermes"
  ok "Hermes Agent removed"
}

clean_skills() {
  step "Removing installed skills"
  rm_dir "$SKILL_ROOT"
  ok "Skills removed"
}

clean() {
  mkdir -p "$BIN"
  case "$CLEAN_TARGET" in
    all)
      step "Cleaning entire toolchain"
      clean_android
      clean_python
      clean_uv
      clean_node
      clean_opencode
      clean_ollama
      clean_claude
      clean_hermes
      clean_skills
      if [[ -f "$BASHRC" ]]; then
        sed -i '/# >>> toolchain >>>/,/# <<< toolchain <<</d' "$BASHRC"
        ok "Stripped managed block from $BASHRC"
      fi
      ok "Full toolchain cleanup complete"
      ;;
    android-tools) clean_android ;;
    python)        clean_python ;;
    uv)            clean_uv ;;
    node)          clean_node ;;
    oc|opencode)   clean_opencode ;;
    ollama)        clean_ollama ;;
    claude)        clean_claude ;;
    hermes)        clean_hermes ;;
    skills)        clean_skills ;;
    *)
      die "Unknown --clean target '$CLEAN_TARGET'. Valid: all, android-tools, python, uv, node, oc, ollama, claude, hermes, skills"
      ;;
  esac
  cat <<CLEANMSG
━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━
  Cleanup complete for: $CLEAN_TARGET

  Reinstall:  bash scripts/setup.sh --$CLEAN_TARGET
  (or --all to restore everything)
━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━
CLEANMSG
}

# ── Main ───────────────────────────────────────────────────────────────────────
main() {
  parse_args "$@"

  if $CLEAN; then
    clean
    exit 0
  fi

  # Always (re)wire the shell environment on exit — even if an install step
  # fails — so the toolchain portions that DID succeed remain usable in new
  # shells (e.g. running --all where one component errors out).
  add_exit_action 'write_bashrc; update_replit_bashrc'

  mkdir -p "$BIN" "$SHARE" "$SKILL_ROOT"

  $INSTALL_ANDROID && install_android_tools
  $INSTALL_PYTHON && install_python
  $INSTALL_NODE && install_node
  install_skills
  $INSTALL_OPENCODE && install_opencode
  $INSTALL_OLLAMA && install_ollama
  $INSTALL_CLAUDE && install_claude
  $INSTALL_HERMES && install_hermes

  if $DOCTOR; then
    doctor || true
  fi

  if $INSTALL_ANDROID; then
    USED=$(du -sh "$SHARE" 2>/dev/null | cut -f1 || echo "?")
    echo ""
    echo "  Android toolchain size: $USED"
  fi

  cat <<SUMMARY
━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━
  Setup complete!

  • Toolchain lives in: $PREFIX
      binaries → $BIN
      payload  → $SHARE
  • Shell env written to: $BASHRC
      (already wired via REPLIT_BASHRC — open a new shell)

  Run directly, no sourcing needed:
      java --version · adb --version · python --version
       node --version · opencode · ollama · claude · hermes
━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━
SUMMARY
}

if ! bash -n "$0"; then
  die "Script has syntax errors — refusing to run"
fi
main "$@"
