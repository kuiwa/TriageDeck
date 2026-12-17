#!/usr/bin/env python3
"""Fetch latest Gitee Go pipeline build status and failed logs."""
import argparse
import json
import pathlib
import sys
import urllib.request

REPO_ROOT = pathlib.Path(__file__).resolve().parents[4]
COOKIE_FILE = REPO_ROOT / '.local' / 'gitee-cookie.txt'
BASE = 'https://go-api.gitee.com/altitude2021/TriageDeck/gitee-go/ipipe/rest/v5'


def cookie_header():
    if not COOKIE_FILE.exists():
        raise SystemExit(f"missing cookie file: {COOKIE_FILE}")
    return COOKIE_FILE.read_text().strip()


def get(path_or_url, raw=False):
    url = path_or_url if raw else BASE + path_or_url
    req = urllib.request.Request(url)
    req.add_header('Cookie', cookie_header())
    req.add_header('Accept', 'application/json')
    with urllib.request.urlopen(req, timeout=20) as resp:
        data = json.load(resp)
    if isinstance(data, dict) and data.get('code') not in (0, 200, None):
        msg = data.get('msg') or data.get('message')
        raise SystemExit(f"Gitee Go API error on {url}: {msg}")
    return data


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument('--build-id', type=int, default=0)
    parser.add_argument('--tail', type=int, default=200)
    parser.add_argument('--logs-all', action='store_true')
    parser.add_argument('--branch', default='main')
    args = parser.parse_args()

    if args.build_id:
        build_id = args.build_id
        number = '?'
    else:
        hist = get(f'/pipelines/builds/history?ref={args.branch}&pageIndex=1&pageSize=5')['data']['data']
        if not hist:
            print('no builds')
            return
        latest = hist[0]
        build_id, number = latest['id'], latest['buildNumber']

    detail = get(f'/pipelines/builds/{build_id}')['data']
    src = (detail.get('sources') or [{}])[0].get('source') or {}
    print(f"build #{detail.get('buildNumber', number)} id={build_id} status={detail.get('status')} "
          f"start={detail.get('startTime')} end={detail.get('endTime')}")
    rev = src.get('revision')
    msg = (src.get('message') or '').splitlines()
    print(f"revision={rev} {msg[0] if msg else ''}")

    for stage in detail.get('stages', []) or []:
        print(f"STAGE {stage.get('name')}: {stage.get('status')}")
        for group in stage.get('jobs', []) or []:
            for job in (group if isinstance(group, list) else [group]):
                message = (job.get('message') or '')[:160]
                print(f"  JOB {job.get('name')} ({job.get('identifier')}): {job.get('status')} msg={message}")
                for logger in (job.get('record') or {}).get('loggers', []) or []:
                    status = logger.get('status')
                    if args.logs_all or status in ('FAILED', 'FAILURE', 'failure'):
                        print(f"  --- log step={logger.get('name')} status={status} ---")
                        try:
                            logs = get(logger.get('logger'), raw=True).get('data', {}).get('logs', [])
                        except Exception as exc:  # noqa: BLE001
                            print(f'  (log fetch failed: {exc})')
                            continue
                        print(''.join(logs[-args.tail:]))
    return 0


if __name__ == '__main__':
    sys.exit(main())
