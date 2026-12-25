#!/usr/bin/env python3
"""Commit the working tree to soul-technologies/SoulBrowser through the GitHub git data API.

The workspace box does not allow git remotes, so the tree is sent file by file instead.
Usage: python3 tools/push.py "commit message"
"""
import base64, json, os, sys, urllib.request, urllib.error

T = open('/tmp/ghtok').read().strip()
REPO = 'soul-technologies/SoulBrowser'
HDR = {'Authorization': 'Bearer ' + T, 'Accept': 'application/vnd.github+json',
       'Content-Type': 'application/json', 'User-Agent': 'soulbrowser-build'}
SKIP_DIRS = {'.git', '.signing', '.gradle', 'build', 'filters_src', 'shots'}
EXTRA = ['filters_src/build_filters.py']


def api(method, path, data=None):
    body = json.dumps(data).encode() if data is not None else None
    req = urllib.request.Request('https://api.github.com' + path, method=method, data=body, headers=HDR)
    try:
        with urllib.request.urlopen(req) as r:
            raw = r.read().decode()
            return json.loads(raw) if raw.strip() else {}
    except urllib.error.HTTPError as e:
        print('HTTP', e.code, path, e.read().decode()[:400])
        raise


def main(message):
    files = []
    for root, dirs, names in os.walk('.'):
        dirs[:] = [d for d in dirs if d not in SKIP_DIRS]
        for n in names:
            files.append(os.path.relpath(os.path.join(root, n), '.'))
    files.extend(p for p in EXTRA if os.path.exists(p))
    files.sort()
    tree = []
    for p in files:
        content = open(p, 'rb').read()
        blob = api('POST', '/repos/%s/git/blobs' % REPO,
                   {'content': base64.b64encode(content).decode(), 'encoding': 'base64'})
        tree.append({'path': p.replace(os.sep, '/'), 'mode': '100644', 'type': 'blob', 'sha': blob['sha']})
    new_tree = api('POST', '/repos/%s/git/trees' % REPO, {'tree': tree})
    head = api('GET', '/repos/%s/git/ref/heads/main' % REPO)
    commit = api('POST', '/repos/%s/git/commits' % REPO,
                 {'message': message, 'tree': new_tree['sha'], 'parents': [head['object']['sha']]})
    api('PATCH', '/repos/%s/git/refs/heads/main' % REPO, {'sha': commit['sha'], 'force': True})
    print('commit', commit['sha'], len(files), 'files')


if __name__ == '__main__':
    main(sys.argv[1] if len(sys.argv) > 1 else 'update')
