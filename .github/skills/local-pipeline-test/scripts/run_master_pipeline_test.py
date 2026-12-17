#!/usr/bin/env python3
"""Run the MasterPipeline test stage locally before pushing to Gitee/GitHub.

Reads .workflow/MasterPipeline.yml, finds the test stage, extracts the gradle test
command and executes it in the repository root. Falls back to
`./gradlew test --no-daemon` when the test stage is absent (e.g. removed later to
save Gitee Go build minutes).
"""
import argparse
import pathlib
import re
import shlex
import subprocess
import sys

REPO_ROOT = pathlib.Path(__file__).resolve().parents[4]
PIPELINE = REPO_ROOT / ".workflow" / "MasterPipeline.yml"
DEFAULT_COMMAND = ["./gradlew", "test", "--no-daemon"]


def extract_test_commands(text):
    """Extract shell commands from the stage named test (best-effort YAML-lite)."""
    lines = text.splitlines()
    in_test_stage = False
    commands = []
    i = 0
    while i < len(lines):
        line = lines[i]
        if re.match(r"^\s*-\s*name:\s*test\s*$", line) or re.match(
            r"^\s*name:\s*test\s*$", line
        ):
            in_test_stage = True
            i += 1
            continue
        if in_test_stage and re.match(r"^\s*-\s*name:\s*\S+\s*$", line):
            # next stage started
            if not re.match(r"^\s*-\s*name:\s*test\s*$", line):
                break
        if in_test_stage and re.match(r"^\s*-\s*\|?\s*$", line) is not None and i + 1 < len(lines):
            # block scalar command
            blocks = []
            j = i + 1
            indent = len(line) - len(line.lstrip())
            while j < len(lines):
                nxt = lines[j]
                if nxt.strip() and (len(nxt) - len(nxt.lstrip())) <= indent:
                    break
                blocks.append(nxt.strip())
                j += 1
            commands.append("\n".join(blocks).strip())
            i = j
            continue
        m = re.match(r"^\s*-\s+(.+)$", line)
        if in_test_stage and m and not m.group(1).startswith(("name:", "displayName:", "jdkVersion:", "gradleVersion:", "step:")):
            command = m.group(1).strip().strip("'\"")
            if command:
                commands.append(command)
        i += 1
    return commands


def gradle_command(commands):
    for command in commands:
        for raw_line in command.splitlines():
            line = raw_line.strip()
            if re.match(r"^\./gradlew\s+test\b", line):
                try:
                    return shlex.split(line)
                except ValueError:
                    return line.split()
    if commands:
        joined = "\n".join(commands)
        m = re.search(r"\./gradlew\s+test[^\n]*", joined)
        if m:
            return m.group(0).split()
    return None


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--dry-run", action="store_true")
    parser.add_argument("extra", nargs=argparse.REMAINDER)
    args = parser.parse_args()

    command = None
    source = "fallback"
    if PIPELINE.exists():
        commands = extract_test_commands(PIPELINE.read_text())
        command = gradle_command(commands)
        if command:
            source = "MasterPipeline test stage"
    if not command:
        command = list(DEFAULT_COMMAND)
    extra = [item for item in args.extra if item != "--"]
    full = command + extra

    print(f"[local-pipeline-test] source={source}")
    print(f"[local-pipeline-test] command={' '.join(full)}")
    if args.dry_run:
        return 0
    try:
        completed = subprocess.run(full, cwd=REPO_ROOT)
    except FileNotFoundError as exc:
        print(f"[local-pipeline-test] failed to start: {exc}", file=sys.stderr)
        return 127
    if completed.returncode != 0:
        print("[local-pipeline-test] FAILED: fix tests before pushing", file=sys.stderr)
    else:
        print("[local-pipeline-test] PASSED")
    return completed.returncode


if __name__ == "__main__":
    sys.exit(main())
