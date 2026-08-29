#!/usr/bin/env bash

set -euo pipefail

# ── Version config (single source of truth — change here) ─────────────────────
JAVA_MAJOR="24"
NODE_MAJOR="24"
PYTHON_VERSION="3.14"
ANDROID_PLATFORM="android-37.0"
ANDROID_BUILD_TOOLS="37.0.0"
CMDLINE_TOOLS_URL="https://dl.google.com/android/repository/commandlinetools-linux-11076708_latest.zip"

# ── Paths (all persistent: $HOME is wiped on restart, $WORKSPACE is not) ───────
WORKSPACE="$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$WORKSPACE"

# Global install layout: binaries in .local/bin, payload in .local/share.
PREFIX="$WORKSPACE/.local"
BIN="$PREFIX/bin"
SHARE="$PREFIX/share"

JAVA_HOME="$SHARE/java"
SDK="$SHARE/android-sdk"
VENV="$SHARE/venv"                 # Python 3.14 virtualenv (uv-managed)
NODE_DIR="$SHARE/node"             # Node.js (managed tarball)
UV_PYTHON_DIR="$SHARE/uv-python"   # uv-downloaded interpreters (persistent)
GRADLE_USER_HOME="$WORKSPACE/.gradle"
SKILL_ROOT="$WORKSPACE/.agents/skills"

BASHRC="$WORKSPACE/.bashrc"
BASHRC_TEMPLATE="$HOME/.bashrc"

# Make our binaries discoverable for the rest of this script run.
export PATH="$BIN:$PATH"

# ── State flags ───────────────────────────────────────────────────────────────
INSTALL_ANDROID=false
INSTALL_PYTHON=false
INSTALL_NODE=false
INSTALL_OPENCODE=false
INSTALL_OLLAMA=false
INSTALL_ALL=false
DOCTOR=false
CLEAN=false
CLEAN_TARGET="all"
SKILL_REPOS=()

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

# Link a binary (or any file) into .local/bin under an optional alias name.
link_bin() {
  local src="$1" name="${2:-$(basename "$1")}"
  if [[ ! -e "$src" ]]; then
    warn "skip link $name (missing $src)"
    return 0
  fi
  ln -sfn "$src" "$BIN/$name"
  ok "linked $name -> $src"
}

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
  --doctor             Verify the toolchain (no install) — prints versions + flags
  --clean [target]     Remove installed toolchain artifacts.
                        --clean (or --clean all) removes everything;
                         --clean node|python|android-tools|oc|ollama|skills removes one.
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
     ! $INSTALL_OPENCODE && ! $INSTALL_OLLAMA && ((${#SKILL_REPOS[@]} == 0)) && ! $DOCTOR; then
    INSTALL_ALL=true
  fi

  if $INSTALL_ALL; then
    INSTALL_ANDROID=true
    INSTALL_PYTHON=true
    INSTALL_NODE=true
    INSTALL_OPENCODE=true
    INSTALL_OLLAMA=true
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
  printf '{"name":"auto-click-skill-stage","private":true}\n' > "$stage/package.json"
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
  ((${#SKILL_REPOS[@]} > 0)) || return 0

  need_cmd npx
  need_cmd rsync
  mkdir -p "$SKILL_ROOT"
  SKILL_STAGE="$(mktemp -d "${TMPDIR:-/tmp}/auto-click-skills.XXXXXX")"
  trap 'rm -rf -- "${SKILL_STAGE:-}"' EXIT

  for repository in "${SKILL_REPOS[@]}"; do
    install_skill_repo "$repository"
  done
}

# ── Editable .bashrc (replaces the old per-shell env.sh) ──────────────────────
# The managed block is PREPENDED (not appended): the Replit base script does an
# early `return` in agent/workflow shells, so an appended block would never run
# there. Prepending guarantees the toolchain is on PATH in every shell mode.
emit_managed_block() {
  cat <<EOF
# >>> toolchain >>>
export PATH="$BIN:$VENV/bin:$WORKSPACE/node_modules/.bin:\$PATH"
export JAVA_HOME="$JAVA_HOME"
export ANDROID_HOME="$SDK"
export GRADLE_USER_HOME="$GRADLE_USER_HOME"
export JAVA_TOOL_OPTIONS="-XX:-UsePerfData --enable-native-access=ALL-UNNAMED"
export UV_PYTHON_INSTALL_DIR="$UV_PYTHON_DIR"
export VIRTUAL_ENV="$VENV"
export CLAUDE_PLUGIN_ROOT="${OPENCODE_CONFIG_DIR:-$WORKSPACE/.opencode}"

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
    printf '[env]\nREPLIT_BASHRC = "/home/runner/workspace/.bashrc"\n' > "$replit"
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

  # Key absent — add it. If there is an [env] section, insert just after it;
  # otherwise append a fresh [env] section (handles an empty/legacy .replit).
  if grep -q '^\[env\]' "$replit"; then
    sed -i '/^\[env\]/a REPLIT_BASHRC = "/home/runner/workspace/.bashrc"' "$replit"
  else
    printf '\n[env]\nREPLIT_BASHRC = "/home/runner/workspace/.bashrc"\n' >> "$replit"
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
  check_tool "OpenCode" opencode
  check_tool "Ollama" ollama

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
        JAVA_TOOL_OPTIONS="-XX:-UsePerfData" \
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
    JAVA_TOOL_OPTIONS="-XX:-UsePerfData" \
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

  step "Linking Android binaries into .local/bin"
  link_bin "$JAVA_HOME/bin/java" java
  link_bin "$JAVA_HOME/bin/javac" javac
  link_bin "$JAVA_HOME/bin/jar" jar
  link_bin "$JAVA_HOME/bin/javadoc" javadoc
  link_bin "$JAVA_HOME/bin/keytool" keytool
  link_bin "$SDK/cmdline-tools/bin/sdkmanager" sdkmanager
  link_bin "$SDK/cmdline-tools/bin/avdmanager" avdmanager
  link_bin "$SDK/platform-tools/adb" adb
  link_bin "$SDK/platform-tools/fastboot" fastboot
  link_bin "$SDK/emulator/emulator" emulator

  step "Writing local.properties"
  cat > "$WORKSPACE/local.properties" <<EOF
sdk.dir=$SDK
EOF
  ok "local.properties written → local.properties"

  step "Verification"
  export JAVA_HOME="$JAVA_HOME"
  export ANDROID_HOME="$SDK"
  export PATH="$BIN:$PATH"
  if "java" --version &>/dev/null; then
    ok "Java $JAVA_MAJOR: $("$JAVA_HOME/bin/java" --version 2>&1 | grep -v '^Picked up' | head -1)"
  else
    warn "Java $JAVA_MAJOR — verification failed"
  fi
  if "adb" --version &>/dev/null; then
    ok "Android SDK: $ANDROID_HOME"
  else
    warn "Android SDK — adb not found"
  fi
}

# ── Python 3.14 (uv) ───────────────────────────────────────────────────────────
ensure_uv() {
  if command -v uv &>/dev/null || [[ -x "$BIN/uv" ]]; then
    return 0
  fi
  need_cmd curl
  step "Installing uv"
  export UV_INSTALL_DIR="$BIN"
  curl -LsSf https://astral.sh/uv/install.sh | sh || die "uv install failed"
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

  link_bin "$VENV/bin/python" python
  link_bin "$VENV/bin/python" python3
  link_bin "$VENV/bin/pip" pip
  link_bin "$VENV/bin/pip" pip3
  ok "Python $PYTHON_VERSION venv → $VENV"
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

  link_bin "$NODE_DIR/bin/node" node
  link_bin "$NODE_DIR/bin/npm" npm
  link_bin "$NODE_DIR/bin/npx" npx
  link_bin "$NODE_DIR/bin/corepack" corepack
  ok "Node.js → $NODE_DIR ($("$NODE_DIR/bin/node" --version))"
}

# ── OpenCode (ECC) ─────────────────────────────────────────────────────────────
ensure_node_for_opencode() {
  if command -v node &>/dev/null && command -v npm &>/dev/null; then
    return 0
  fi
  step "Node.js/npm required for OpenCode — installing managed Node.js first"
  install_node
  export PATH="$NODE_DIR/bin:$BIN:$PATH"
}

install_opencode() {
  step "Setup OpenCode (ECC)"
  export PATH="$BIN:$PATH"
  ensure_node_for_opencode
  # Install ECC/OpenCode state into the OpenCode config dir. Honor OPENCODE_CONFIG_DIR
  # from the environment (the user sets it); default to a persistent project-local
  # .opencode so state survives $HOME wipes. This is the env var opencode (and the ECC
  # installer) use to resolve the config root.
  export OPENCODE_CONFIG_DIR="${OPENCODE_CONFIG_DIR:-$WORKSPACE/.opencode}"

  echo "  npm i opencode-ai"
  npm i opencode-ai --no-save || { echo "  ✗ npm i opencode-ai failed" >&2; exit 1; }    
  
  git clone --depth=1 --filter=blob:none -q https://github.com/affaan-m/ECC
  (
    cd ECC
    echo "  npm i --include=dev"
    npm i --include=dev || { echo "  ✗ npm i --include=dev failed" >&2; exit 1; }
    echo "  npm run build:opencode"
    npm run build:opencode || { echo "  ✗ npm run build:opencode failed" >&2; exit 1; }
    echo "  ./install.sh --profile full --target opencode"
    ./install.sh --profile full --target opencode || { echo "  ✗ ECC install.sh failed" >&2; exit 1; }
  )
  local ecc_rc=$?
  rm -rf ECC
  (( ecc_rc == 0 )) || die "ECC/OpenCode build failed"

  step "Linking ECC home to persistent storage"
  # $HOME is wiped on restart, so back ECC/OpenCode state with a symlink into
  # the persistent workspace .opencode.
  if [[ -L "$HOME/.opencode" ]]; then
    if [[ "$(readlink -f "$HOME/.opencode")" == "$(readlink -f "$OPENCODE_CONFIG_DIR")" ]]; then
      skip "~/.opencode -> $(readlink -f "$HOME/.opencode")"
    else
      ln -sfn "$OPENCODE_CONFIG_DIR" "$HOME/.opencode"
      ok "Repointed ~/.opencode -> $OPENCODE_CONFIG_DIR"
    fi
  else
    if [[ -e "$HOME/.opencode" ]]; then
      cp -rn "$HOME/.opencode/." "$OPENCODE_CONFIG_DIR/" 2>/dev/null || true
      rm -rf "$HOME/.opencode"
      ok "Migrated ~/.opencode -> $OPENCODE_CONFIG_DIR"
    fi
    ln -sfn "$OPENCODE_CONFIG_DIR" "$HOME/.opencode"
    ok "Symlinked ~/.opencode -> $OPENCODE_CONFIG_DIR"
  fi

  if [[ -L "$HOME/.claude" ]]; then
    skip "~/.claude -> $(readlink -f "$HOME/.claude")"
  else
    if [[ -e "$HOME/.claude" ]]; then
      cp -rn "$HOME/.claude/." "$OPENCODE_CONFIG_DIR/" 2>/dev/null || true
      rm -rf "$HOME/.claude"
    fi
    ln -sfn "$HOME/.opencode" "$HOME/.claude"
    ok "Symlinked ~/.claude -> ~/.opencode"
  fi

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

  step "Linking ECC binaries into .local/bin"
  if [[ -d "$OPENCODE_CONFIG_DIR/bin" ]]; then
    for b in "$OPENCODE_CONFIG_DIR/bin"/*; do
      [[ -e "$b" ]] || continue
      link_bin "$b" "$(basename "$b")"
    done
  else
    warn "no ECC binaries found at $OPENCODE_CONFIG_DIR/bin"
  fi
}

# ── Ollama (LLM runtime) ──────────────────────────────────────────────────────
install_ollama() {
  step "Ollama (LLM runtime)"
  if [[ -x "$BIN/ollama" ]]; then
    skip "ollama — $("$BIN/ollama" --version 2>&1 | grep -v '^Picked up' | head -1)"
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

  OLLAMA_INSTALL_DIR="$SHARE" OLLAMA_BIN_DIR="$BIN" sh "$installer" \
    || die "ollama installer failed"
  rm -f "$installer"
  # Payload binary lands at $PREFIX/share/bin/ollama; symlink it into .local/bin.
  [[ -x "$SHARE/bin/ollama" ]] \
    || die "ollama binary not found at $SHARE/bin/ollama"
  link_bin "$SHARE/bin/ollama" ollama
  ok "ollama → $BIN/ollama (payload in $SHARE/bin/ollama)"
}

# ── Cleanup (removes installed toolchain artifacts) ────────────────────────────
rm_bin() { for b in "$@"; do rm -f "$BIN/$b"; done; }
rm_dir() { for d in "$@"; do rm -rf "$d"; done; }

clean_android() {
  step "Removing Android toolchain (Java $JAVA_MAJOR + SDK)"
  rm_bin java javac jar javadoc keytool sdkmanager avdmanager adb fastboot emulator
  rm_dir "$JAVA_HOME" "$SDK"
  ok "Android toolchain removed"
}

clean_python() {
  step "Removing Python $PYTHON_VERSION virtualenv"
  rm_bin python python3 pip pip3
  rm_dir "$VENV" "$UV_PYTHON_DIR"
  ok "Python environment removed (uv binary preserved)"
}

clean_node() {
  step "Removing Node.js"
  rm_bin node npm npx corepack
  rm_dir "$NODE_DIR"
  ok "Node.js removed"
}

clean_opencode() {
  step "Removing OpenCode (ECC)"
  rm_bin opencode
  rm_dir "$OPENCODE_CONFIG_DIR"
  [[ -L "$HOME/.opencode" ]] && rm -f "$HOME/.opencode"
  [[ -L "$HOME/.claude" ]] && rm -f "$HOME/.claude"
  ok "OpenCode removed (node_modules/.bin/opencode, if present, is left intact)"
}

clean_ollama() {
  step "Removing Ollama"
  rm_bin ollama
  rm_dir "$PREFIX/lib/ollama"
  ok "Ollama removed"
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
      clean_node
      clean_opencode
      clean_skills
      if [[ -f "$BASHRC" ]]; then
        sed -i '/# >>> novaboard toolchain >>>/,/# <<< novaboard toolchain <<</d' "$BASHRC"
        sed -i '/# >>> toolchain >>>/,/# <<< toolchain <<</d' "$BASHRC"
        ok "Stripped managed block from $BASHRC"
      fi
      ok "Full toolchain cleanup complete"
      ;;
    android-tools) clean_android ;;
    python)        clean_python ;;
    node)          clean_node ;;
    oc|opencode)   clean_opencode ;;
    ollama)        clean_ollama ;;
    skills)        clean_skills ;;
    *)
      die "Unknown --clean target '$CLEAN_TARGET'. Valid: all, android-tools, python, node, oc, skills"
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
  trap 'write_bashrc; update_replit_bashrc' EXIT

  mkdir -p "$BIN" "$SHARE" "$SKILL_ROOT"

  $INSTALL_ANDROID && install_android_tools
  $INSTALL_PYTHON && install_python
  $INSTALL_NODE && install_node
  install_skills
  $INSTALL_OPENCODE && install_opencode
  $INSTALL_OLLAMA && install_ollama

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
       node --version · opencode · ollama
━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━
SUMMARY
}

bash -n "$0"
main "$@"
