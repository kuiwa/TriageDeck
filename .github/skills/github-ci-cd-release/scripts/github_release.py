#!/usr/bin/env python3
"""GitHub PR / CI / CD helpers for the github-ci-cd-release skill.

Reads GITHUB_TOKEN from the environment or repo .env (never prints it).
"""
import argparse
import json
import os
import pathlib
import re
import subprocess
import sys
import time
import urllib.error
import urllib.request

REPO_ROOT = pathlib.Path(__file__).resolve().parents[4]
ENV_FILE = REPO_ROOT / ".env"
API = "https://api.github.com"


def repo_slug():
    try:
        url = subprocess.check_output(
            ["git", "remote", "get-url", "github"], cwd=REPO_ROOT, text=True
        ).strip()
    except Exception:
        return "kuiwa/TriageDeck"
    match = re.search(r"github\.com[:/]([^/]+/[^/]+?)(?:\.git)?$", url)
    return match.group(1) if match else "kuiwa/TriageDeck"


def github_token():
    token = (os.environ.get("GITHUB_TOKEN") or "").strip()
    if token:
        return token
    if ENV_FILE.exists():
        for line in ENV_FILE.read_text().splitlines():
            if line.startswith("GITHUB_TOKEN="):
                return line.split("=", 1)[1].strip()
    raise SystemExit("GITHUB_TOKEN not found in env or .env")


def api(method, path, body=None):
    token = github_token()
    data = None if body is None else json.dumps(body).encode("utf-8")
    req = urllib.request.Request(API + path, data=data, method=method)
    req.add_header("Authorization", "Bearer " + token)
    req.add_header("Accept", "application/vnd.github+json")
    if data is not None:
        req.add_header("Content-Type", "application/json")
    try:
        with urllib.request.urlopen(req, timeout=30) as resp:
            raw = resp.read().decode("utf-8")
            return json.loads(raw) if raw.strip() else None
    except urllib.error.HTTPError as exc:
        detail = exc.read().decode("utf-8", "replace")[:800]
        raise SystemExit(f"GitHub API {method} {path} failed: {exc.code} {detail}")


def find_open_pr(repo, branch):
    head = f"{repo.split('/')[0]}:{branch}"
    prs = api("GET", f"/repos/{repo}/pulls?head={head}&state=open")
    return prs[0] if prs else None


def cmd_ensure_pr(args):
    repo = repo_slug()
    branch = args.branch
    existing = find_open_pr(repo, branch)
    if existing:
        print(f"existing PR #{existing['number']}: {existing['html_url']}")
        patch = {}
        if args.title and existing.get("title") != args.title:
            patch["title"] = args.title
        body = args.body
        if args.body_file:
            body = pathlib.Path(args.body_file).read_text()
        if body and existing.get("body") != body:
            patch["body"] = body
        if patch:
            api("PATCH", f"/repos/{repo}/pulls/{existing['number']}", patch)
        return 0
    body = args.body
    if args.body_file:
        body = pathlib.Path(args.body_file).read_text()
    title = args.title or branch
    pr = api(
        "POST",
        f"/repos/{repo}/pulls",
        {"title": title, "head": branch, "base": args.base, "body": body or ""},
    )
    print(f"created PR #{pr['number']}: {pr['html_url']}")
    return 0


def cmd_wait_checks(args):
    repo = repo_slug()
    branch = args.branch
    deadline = time.time() + args.timeout
    while True:
        pr = find_open_pr(repo, branch)
        if not pr:
            raise SystemExit(f"no open PR for branch {branch}")
        sha = pr["head"]["sha"]
        runs = api("GET", f"/repos/{repo}/commits/{sha}/check-runs").get("check_runs", [])
        if not runs:
            state = "no checks yet"
        else:
            state = ", ".join(f"{r['name']}={r['status']}/{r.get('conclusion')}" for r in runs)
        print(f"[checks] PR #{pr['number']} sha={sha[:7]} {state}", flush=True)
        if runs and all(r["status"] == "completed" for r in runs):
            failed = [r for r in runs if r.get("conclusion") not in ("success", "neutral", "skipped")]
            if failed:
                for run in failed:
                    print(
                        f"FAILED check: {run['name']} conclusion={run.get('conclusion')} "
                        f"details={run.get('details_url')}"
                    )
                return 1
            print("all checks passed")
            return 0
        if time.time() > deadline:
            print("timeout waiting for checks")
            return 1
        time.sleep(args.interval)


def cmd_merge(args):
    repo = repo_slug()
    pr = find_open_pr(repo, args.branch)
    if not pr:
        raise SystemExit(f"no open PR for branch {args.branch}")
    number = pr["number"]
    body = {"merge_method": args.method}
    if args.title:
        body["commit_title"] = args.title
    res = api("PUT", f"/repos/{repo}/pulls/{number}/merge", body)
    print(f"merge PR #{number}: merged={res.get('merged')} sha={res.get('sha')} msg={res.get('message')}")
    if not res.get("merged"):
        return 1
    if args.delete_branch:
        try:
            api("DELETE", f"/repos/{repo}/git/refs/heads/{args.branch}")
        except SystemExit as exc:
            print(f"note: branch delete skipped: {exc}")
    return 0


def workflow_id(repo, name):
    workflows = api("GET", f"/repos/{repo}/actions/workflows").get("workflows", [])
    for workflow in workflows:
        if (
            workflow.get("path") == name
            or workflow.get("name") == name
            or name in workflow.get("path", "")
        ):
            return workflow["id"]
    raise SystemExit(f"workflow not found: {name}")


def cmd_trigger_cd(args):
    repo = repo_slug()
    wid = workflow_id(repo, args.workflow)
    api("POST", f"/repos/{repo}/actions/workflows/{wid}/dispatches", {"ref": args.ref})
    print(f"triggered workflow {args.workflow} on {args.ref}")
    return 0


def cmd_wait_run(args):
    repo = repo_slug()
    wid = workflow_id(repo, args.workflow)
    deadline = time.time() + args.timeout
    run_id = args.run_id
    if not run_id:
        time.sleep(args.startup_delay)
        runs = api("GET", f"/repos/{repo}/actions/workflows/{wid}/runs?per_page=5").get(
            "workflow_runs", []
        )
        run_id = runs[0]["id"] if runs else None
    while True:
        if run_id:
            run = api("GET", f"/repos/{repo}/actions/runs/{run_id}")
            jobs = api("GET", f"/repos/{repo}/actions/runs/{run_id}/jobs").get("jobs", [])
            states = "; ".join(
                f"{j['name']}={j['status']}/{j.get('conclusion')}" for j in jobs
            )
            print(f"[run {run_id}] {run['status']}/{run.get('conclusion')} {states}", flush=True)
            if run["status"] == "completed":
                conclusion = run.get("conclusion")
                if conclusion == "success":
                    print(f"run success: {run['html_url']}")
                    return 0
                print(f"run failed: {run['html_url']}")
                if args.log_failed:
                    for job in jobs:
                        if job.get("conclusion") in ("success", "skipped", "neutral"):
                            continue
                        print(f"--- failed job {job['name']} ---")
                        for step in job.get("steps", []):
                            if step.get("conclusion") not in ("success", "skipped", "neutral", None):
                                print(f"  step {step['name']} conclusion={step.get('conclusion')}")
                return 1
        if time.time() > deadline:
            print("timeout waiting for run")
            return 1
        time.sleep(args.interval)


def main():
    parser = argparse.ArgumentParser()
    sub = parser.add_subparsers(dest="command", required=True)

    p = sub.add_parser("ensure-pr")
    p.add_argument("--branch", required=True)
    p.add_argument("--base", default="main")
    p.add_argument("--title")
    p.add_argument("--body", default="")
    p.add_argument("--body-file")
    p.set_defaults(func=cmd_ensure_pr)

    p = sub.add_parser("wait-checks")
    p.add_argument("--branch", required=True)
    p.add_argument("--timeout", type=int, default=3600)
    p.add_argument("--interval", type=int, default=30)
    p.set_defaults(func=cmd_wait_checks)

    p = sub.add_parser("merge")
    p.add_argument("--branch", required=True)
    p.add_argument("--method", default="squash")
    p.add_argument("--title")
    p.add_argument("--delete-branch", action="store_true")
    p.set_defaults(func=cmd_merge)

    p = sub.add_parser("trigger-cd")
    p.add_argument("--workflow", default="cd.yml")
    p.add_argument("--ref", default="main")
    p.set_defaults(func=cmd_trigger_cd)

    p = sub.add_parser("wait-run")
    p.add_argument("--workflow", default="cd.yml")
    p.add_argument("--run-id", type=int)
    p.add_argument("--timeout", type=int, default=3600)
    p.add_argument("--interval", type=int, default=30)
    p.add_argument("--startup-delay", type=int, default=10)
    p.add_argument("--log-failed", action="store_true")
    p.set_defaults(func=cmd_wait_run)

    args = parser.parse_args()
    sys.exit(args.func(args))


if __name__ == "__main__":
    main()
