"""Build the CanZE debug APK with Java 8 and install it on the connected phone.

Usage: python push.py

Gradle and adb write straight to this console, exactly as if they were run by hand.
The exit code is that of the first command that failed (0 when everything worked).
"""

import os
import shutil
import subprocess
import sys
from pathlib import Path

JAVA8_HOME = Path(r"C:\Users\Ozan\.jdks\corretto-1.8.0_362")
REPO_ROOT = Path(__file__).resolve().parent
GRADLEW = REPO_ROOT / ("gradlew.bat" if os.name == "nt" else "gradlew")
APK = REPO_ROOT / "app" / "build" / "outputs" / "apk" / "debug" / "app-debug.apk"
VERSION_CHECK_TIMEOUT_S = 30
EXIT_NOT_FOUND = 127
EXIT_INTERRUPTED = 130


def log(message):
    print(f"push: {message}", flush=True)


def error(message):
    print(f"push: {message}", file=sys.stderr, flush=True)


def java_executable(java_home):
    name = "java.exe" if os.name == "nt" else "java"
    return Path(java_home) / "bin" / name


def is_java8(java_home):
    """True when java_home contains a JDK whose 'java -version' reports 1.8."""
    if not java_home:
        return False
    java = java_executable(java_home)
    if not java.is_file():
        return False
    try:
        result = subprocess.run([str(java), "-version"], capture_output=True, text=True,
                                timeout=VERSION_CHECK_TIMEOUT_S)
    except (OSError, subprocess.SubprocessError) as problem:
        error(f"cannot run {java}: {problem}")
        return False
    return '"1.8' in (result.stderr + result.stdout)


def build_environment():
    """Copy of the current environment with Java 8 active, or None when none is available."""
    env = os.environ.copy()
    current = env.get("JAVA_HOME")
    if is_java8(current):
        log(f"using JAVA_HOME {current}")
        java_home = Path(current)
    elif is_java8(JAVA8_HOME):
        log(f"setting JAVA_HOME to {JAVA8_HOME}")
        java_home = JAVA8_HOME
    else:
        return None
    env["JAVA_HOME"] = str(java_home)
    env["PATH"] = str(java_home / "bin") + os.pathsep + env.get("PATH", "")
    return env


def run(command, env):
    """Runs a command in the repo root with its output going straight to this console."""
    log("> " + " ".join(command))
    try:
        return subprocess.run(command, cwd=REPO_ROOT, env=env).returncode
    except FileNotFoundError:
        error(f"'{command[0]}' was not found")
        return EXIT_NOT_FOUND
    except OSError as problem:
        error(f"cannot start '{command[0]}': {problem}")
        return EXIT_NOT_FOUND


def build(env):
    if not GRADLEW.is_file():
        error(f"{GRADLEW} does not exist")
        return EXIT_NOT_FOUND
    code = run([str(GRADLEW), ":app:assembleDebug"], env)
    if code != 0:
        error(f"build failed (exit code {code}), not installing")
    return code


def install(env):
    if not APK.is_file():
        error(f"build finished but {APK} is missing")
        return 1
    adb = shutil.which("adb", path=env.get("PATH"))
    if adb is None:
        error("adb was not found on PATH; install the Android platform-tools or add them to PATH")
        return EXIT_NOT_FOUND
    code = run([adb, "install", str(APK)], env)
    if code != 0:
        error(f"install failed (exit code {code})")
    return code


def main():
    env = build_environment()
    if env is None:
        error("no Java 8 found: set JAVA_HOME to a 1.8 JDK or update JAVA8_HOME in push.py")
        return 1
    code = build(env)
    if code != 0:
        return code
    code = install(env)
    if code == 0:
        log("done")
    return code


if __name__ == "__main__":
    try:
        sys.exit(main())
    except KeyboardInterrupt:
        error("interrupted")
        sys.exit(EXIT_INTERRUPTED)
