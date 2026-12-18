#!/usr/bin/env bash
#
# Reproducible source build of the libbox AAR bundled by the tunnel engine
# (`native/libbox/libbox.aar`, consumed through `:core:tunnel` as a local AAR
# file dependency). CI re-runs this script with --verify and compares the
# rebuilt AAR's sha256 against the committed checksum file.
#
# The engine is the sing-box-lx fork (Leadaxe/sing-box-lx, a thin downstream
# of upstream sing-box kept rebaseable on upstream tags). Upstream sing-box
# refuses the XHTTP transport (its VLESS transports are only
# `http, ws, quic, grpc, httpupgrade`), so subscription nodes with
# `type=xhttp` fail at engine start on the vanilla engine; the fork adds
# XHTTP (`with_xhttp`) plus the REALITY post-quantum key share required by
# Xray >= v26.9.8 servers. The fork's own Android AAR build omits
# `with_clash_api` (its app drives the core over the native CommandClient),
# but this repository probes readiness and traffic through the Clash REST
# API, so the tag set here adds `with_clash_api` back — it is the same code
# path the fork's desktop binaries ship.
#
# Pinned inputs:
#   sing-box-lx v1.14.9-lx.56 (base: upstream sing-box v1.14.9),
#               module ./experimental/libbox; four go.mod submodules are
#               mandatory source replaces (wireguard-go, sing-tun, gvisor,
#               utls) and must be checked out with --recurse-submodules
#   gomobile   v0.1.13 (SagerNet fork), the version the fork's `lib_install`
#               target pins:
#               go install github.com/sagernet/gomobile/cmd/gomobile@v0.1.13
#               go install github.com/sagernet/gomobile/cmd/gobind@v0.1.13
#   Go         1.27.5 or newer (the fork's pinned go.version)
#   Android NDK 27.1.12297006 (ANDROID_NDK_HOME)
#   Android SDK with platforms;android-24 (ANDROID_SDK_ROOT)
#   JDK 17     (JAVA_HOME)
#
# Build procedure (exact flags used for the committed AAR): one gomobile bind
# per ABI followed by sing-box's merge_aar, so the output is byte-reproducible:
#   gomobile bind \
#     -v \
#     -o <work>/libbox-<abi>.aar \
#     -target=android/<abi> \
#     -androidapi 24 \
#     -javapkg=io.nekohasekai \
#     -libname=box \
#     -trimpath \
#     -buildvcs=false \
#     -ldflags '-X github.com/sagernet/sing-box/constant.Version=1.14.9-lx.56 -X runtime.godebugDefault=multipathtcp=0,tlssha1=1 -checklinkname=0 -s -w -buildid=' \
#     -tags 'with_gvisor,with_utls,with_clash_api,with_xhttp,badlinkname,tfogo_checklinkname0' \
#     ./experimental/libbox
#   go run ./cmd/internal/merge_aar -output <out> <per-abi inputs>
#
# <abis> is `android/arm64` for the current arm64-v8a-only AAR (checksum
# native/libbox/libbox.arm64.sha256) or a comma list such as
# `android/arm64,android/amd64` for the 2-ABI variant (checksum
# native/libbox/libbox.sha256). Override with --abis.
#
# Environment used by the build: JAVA_HOME (JDK 17), ANDROID_SDK_ROOT
# (Android SDK), ANDROID_NDK_HOME, GOFLAGS="-p=1", GOGC=40.
#
# Usage:
#   tools/build-libbox.sh                 rebuild android/native/libbox/libbox.aar
#                                         from source, print its sha256 and
#                                         update the matching .sha256 file
#   tools/build-libbox.sh --verify        rebuild to a temp path and compare
#                                         the sha256 with the committed
#                                         checksum file (prefers
#                                         libbox.sha256 when present)
#   tools/build-libbox.sh --abis arm64    override the ABIs (arm64, 386,
#                                         amd64); comma-separated
#
# The 32-bit armeabi-v7a (arm) ABI was dropped: release APKs ship arm64-v8a
# only and the AAR carries no 32-bit ARM library.
#
# Set LIBBOX_ALLOW_NDK_MISMATCH=1 to skip the exact NDK revision check.

set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
ANDROID_DIR="$(cd "${SCRIPT_DIR}/.." && pwd)"
AAR_DIR="${ANDROID_DIR}/native/libbox"
AAR_RELATIVE="android/native/libbox/libbox.aar"
AAR_PATH="${AAR_DIR}/libbox.aar"

FORK_REPO="https://github.com/Leadaxe/sing-box-lx.git"
FORK_TAG="v1.14.9-lx.56"
GOMOBILE_VERSION="v0.1.13"
BUILD_TAGS="with_gvisor,with_utls,with_clash_api,with_xhttp,badlinkname,tfogo_checklinkname0"
VERSION_STRING="1.14.9-lx.56"
ANDROID_API=24
MIN_GO_VERSION="1.27.5"
NDK_REVISION="27.1.12297006"

MODE="build"
ABIS=""
while [ $# -gt 0 ]; do
    case "$1" in
        --verify)
            MODE="verify"
            shift
            ;;
        --abis)
            ABIS="${2:?--abis requires a comma-separated value}"
            shift 2
            ;;
        *)
            echo "unknown argument: $1" >&2
            exit 2
            ;;
    esac
done

# The 2-ABI checksum file switches the default target; the current committed
# variant is arm64-v8a + x86_64.
if [ -z "${ABIS}" ] && [ -f "${AAR_DIR}/libbox.sha256" ]; then
    ABIS="arm64,amd64"
fi
if [ -z "${ABIS}" ]; then
    ABIS="arm64"
fi
for abi in ${ABIS//,/ }; do
    case "${abi}" in
        arm64 | 386 | amd64) ;;
        *)
            echo "unsupported ABI: ${abi} (use arm64, 386 or amd64)" >&2
            exit 2
            ;;
    esac
done
GOMOBILE_TARGET="android/${ABIS//,/,android/}"

if [ -n "${JAVA_HOME:-}" ] && "${JAVA_HOME}/bin/java" -version 2>&1 | grep -q 'version "17'; then
    export JAVA_HOME
    export PATH="${JAVA_HOME}/bin:${PATH}"
else
    echo "JAVA_HOME must point to a JDK 17 installation" >&2
    exit 1
fi

SDK_DIR="${ANDROID_SDK_ROOT:-${ANDROID_SDK_HOME:-${ANDROID_HOME:-}}}"
if [ -z "${SDK_DIR}" ]; then
    echo "ANDROID_SDK_ROOT (or ANDROID_SDK_HOME / ANDROID_HOME) must point to the Android SDK" >&2
    exit 1
fi
export ANDROID_SDK_ROOT="${SDK_DIR}"
export ANDROID_SDK_HOME="${SDK_DIR}"
# gomobile itself only honours ANDROID_HOME.
export ANDROID_HOME="${SDK_DIR}"

if [ -n "${ANDROID_NDK_HOME:-}" ] && [ -f "${ANDROID_NDK_HOME}/source.properties" ]; then
    FOUND_NDK="$(grep '^Pkg.Revision' "${ANDROID_NDK_HOME}/source.properties" | cut -d= -f2 | tr -d ' \r')"
    if [ "${FOUND_NDK}" != "${NDK_REVISION}" ] && [ "${LIBBOX_ALLOW_NDK_MISMATCH:-0}" != "1" ]; then
        echo "Android NDK ${NDK_REVISION} is required (found ${FOUND_NDK}); set LIBBOX_ALLOW_NDK_MISMATCH=1 to override" >&2
        exit 1
    fi
else
    echo "ANDROID_NDK_HOME must point to Android NDK ${NDK_REVISION}" >&2
    exit 1
fi

command -v go > /dev/null 2>&1 || {
    echo "Go ${MIN_GO_VERSION} or newer is required" >&2
    exit 1
}
GO_VERSION="$(go version | cut -d' ' -f3)"
GO_VERSION="${GO_VERSION#go}"
if ! printf '%s\n' "${MIN_GO_VERSION}" "${GO_VERSION}" | sort -V -c 2> /dev/null; then
    echo "Go ${MIN_GO_VERSION} or newer is required (found ${GO_VERSION})" >&2
    exit 1
fi

# Parallelism: -p=1 keeps the local build within small-memory sandboxes
# (7 GB). It does not affect the emitted bytes (Go's -p only schedules
# package builds), so CI may override it for speed:
#   LIBBOX_GOFLAGS="-p=4" tools/build-libbox.sh --verify
if [ -n "${LIBBOX_GOFLAGS:-}" ]; then
    export GOFLAGS="${LIBBOX_GOFLAGS}"
else
    export GOFLAGS="-p=1"
fi
export GOGC="40"

echo "==> Installing gomobile ${GOMOBILE_VERSION}"
go install "github.com/sagernet/gomobile/cmd/gomobile@${GOMOBILE_VERSION}"
# gomobile bind shells out to gobind from the same fork.
go install "github.com/sagernet/gomobile/cmd/gobind@${GOMOBILE_VERSION}"
GOPATH_BIN="$(go env GOPATH)/bin"
export PATH="${GOPATH_BIN}:${PATH}"

WORK_DIR="$(mktemp -d "${TMPDIR:-/tmp}/libbox-build.XXXXXX")"
trap 'rm -rf "${WORK_DIR}"' EXIT

echo "==> Cloning sing-box-lx at ${FORK_TAG} (with submodules)"
git clone --quiet --depth 1 --branch "${FORK_TAG}" --recurse-submodules "${FORK_REPO}" "${WORK_DIR}/sing-box"

OUTPUT="${WORK_DIR}/libbox.aar"
cd "${WORK_DIR}/sing-box"
# One bind per ABI, then merge: a single multi-target bind is not guaranteed
# to produce the same bytes as the per-ABI bind + merge_aar procedure used for
# the committed artifact.
INPUTS=""
for abi in ${ABIS//,/ }; do
    ABI_AAR="${WORK_DIR}/libbox-${abi}.aar"
    echo "==> Running gomobile bind (android/${abi})"
    rm -rf build
    gomobile bind \
        -v \
        -o "${ABI_AAR}" \
        -target="android/${abi}" \
        -androidapi "${ANDROID_API}" \
        -javapkg=io.nekohasekai \
        -libname=box \
        -trimpath \
        -buildvcs=false \
        -ldflags "-X github.com/sagernet/sing-box/constant.Version=${VERSION_STRING} -X runtime.godebugDefault=multipathtcp=0,tlssha1=1 -checklinkname=0 -s -w -buildid=" \
        -tags "${BUILD_TAGS}" \
        ./experimental/libbox
    INPUTS="${INPUTS} ${ABI_AAR}"
done
echo "==> Merging ABIs (${GOMOBILE_TARGET})"
go run ./cmd/internal/merge_aar -output "${OUTPUT}" ${INPUTS}

AAR_HASH="$(sha256sum "${OUTPUT}" | cut -d' ' -f1)"

# ABI name -> jni directory inside the AAR.
jni_dir() {
    case "$1" in
        arm64) printf 'arm64-v8a' ;;
        386) printf 'x86' ;;
        amd64) printf 'x86_64' ;;
    esac
}

# Prints a deterministic API summary of a classes.jar: every class with its
# member signatures, one declaration per line, sorted. Bytecode member order
# is not reproducible (gobind generates sources in randomized Go map order),
# so the verify step compares this normalized view instead of class bytes.
jar_api_summary() {
    jar_file="$1"
    summary_dir="$(mktemp -d "${TMPDIR:-/tmp}/libbox-api.XXXXXX")"
    unzip -q -o "${jar_file}" -d "${summary_dir}"
    (
        cd "${summary_dir}"
        find . -name '*.class' | sort | while read -r class_file; do
            binary_name="${class_file#./}"
            binary_name="${binary_name%.class}"
            binary_name="${binary_name//\//.}"
            "${JAVA_HOME}/bin/javap" -p -classpath "${summary_dir}" "${binary_name}"
        done
    ) | sort
    rm -rf "${summary_dir}"
}

if [ "${MODE}" = "verify" ]; then
    # The AAR zip container itself is not byte-reproducible across machines
    # (zip entry order and metadata vary with absolute build paths, and the
    # gobind-compiled class bytes depend on randomized Go map order), so the
    # check compares what the engine actually consumes: sha256 of the
    # manifest, proguard rules and native libraries, plus the normalized
    # API surface of the generated Java bindings.
    VERIFY_STATUS=0
    VERIFY_ENTRIES="AndroidManifest.xml R.txt proguard.txt classes.jar"
    for abi in ${ABIS//,/ }; do
        VERIFY_ENTRIES="${VERIFY_ENTRIES} jni/$(jni_dir "${abi}")/libbox.so"
    done
    for entry in ${VERIFY_ENTRIES}; do
        if [ "${entry}" = "classes.jar" ]; then
            BUILT_JAR="$(mktemp -d "${TMPDIR:-/tmp}/libbox-b.XXXXXX")/classes.jar"
            COMMITTED_JAR="$(mktemp -d "${TMPDIR:-/tmp}/libbox-c.XXXXXX")/classes.jar"
            unzip -q -o -j "${OUTPUT}" "${entry}" -d "$(dirname "${BUILT_JAR}")"
            unzip -q -o -j "${AAR_PATH}" "${entry}" -d "$(dirname "${COMMITTED_JAR}")"
            jar_api_summary "${BUILT_JAR}" > "${BUILT_JAR}.api"
            jar_api_summary "${COMMITTED_JAR}" > "${COMMITTED_JAR}.api"
            if diff "${BUILT_JAR}.api" "${COMMITTED_JAR}.api" > /dev/null 2>&1; then
                echo "ok        ${entry} (api surface)"
                rm -rf "$(dirname "${BUILT_JAR}")" "$(dirname "${COMMITTED_JAR}")"
            else
                echo "mismatch  ${entry}: api surface differs" >&2
                diff "${BUILT_JAR}.api" "${COMMITTED_JAR}.api" | head -20 >&2 || true
                VERIFY_STATUS=1
            fi
        else
            BUILT_HASH="$(unzip -p "${OUTPUT}" "${entry}" | sha256sum | cut -d' ' -f1)"
            COMMITTED_HASH="$(unzip -p "${AAR_PATH}" "${entry}" | sha256sum | cut -d' ' -f1)"
            if [ "${BUILT_HASH}" != "${COMMITTED_HASH}" ]; then
                echo "mismatch  ${entry}: built ${BUILT_HASH}, committed ${COMMITTED_HASH}" >&2
                VERIFY_STATUS=1
            else
                echo "ok        ${entry} ${BUILT_HASH}"
            fi
        fi
    done
    if [ "${VERIFY_STATUS}" != "0" ]; then
        echo "libbox AAR content verification failed" >&2
        exit 1
    fi
    echo "==> libbox AAR content verified against ${AAR_RELATIVE}"
else
    cp "${OUTPUT}" "${AAR_PATH}"
    if [ "${ABIS}" = "arm64" ]; then
        CHECKSUM_FILE="${AAR_DIR}/libbox.arm64.sha256"
    else
        CHECKSUM_FILE="${AAR_DIR}/libbox.sha256"
    fi
    echo "${AAR_HASH}  ${AAR_RELATIVE}" > "${CHECKSUM_FILE}"
    echo "==> Wrote ${AAR_PATH}"
    echo "==> Updated $(basename "${CHECKSUM_FILE}")"
    echo "${AAR_HASH}  ${AAR_RELATIVE}"
fi
