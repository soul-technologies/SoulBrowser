#!/usr/bin/env python3
"""Compile EasyList + EasyPrivacy into SoulBrowser's own compact filter format.

Format (line based, sections marked with [name]):
  [hosts]                 host            block on every party
  [thirdparty]            host            block only when the page is on another site
  [exceptions]            host            never block this host
  [paths]                 host|/path/     block when the request path starts with /path/
  [path-exceptions]       host|/path/
  [cosmetic]              selector        generic element rule
  [cosmetic-domain]       domain|selector  element rule for that site only
"""
import re, sys, os, collections

GENERIC_CAP = 1200
DOMAIN_CAP = 9000
MIN_SELECTOR_LEN = 3

host_re = re.compile(r'^[a-z0-9]([a-z0-9\-\.]*[a-z0-9])?$')
valid_selector = re.compile(r'^[^{}<>]+$')

def parse_network(line):
    """Return (kind, host, path) for a network rule, or None."""
    body = line
    options = ''
    if '$' in body:
        body, options = body.split('$', 1)
    opts = [o.strip().lower() for o in options.split(',') if o.strip()]
    third_party = False
    for o in opts:
        if o == 'third-party':
            third_party = True
        elif o.startswith('~third-party') or o.startswith('domain=') or o.startswith('~domain='):
            # first-party-only or site-scoped rules: skip, we do not model them
            return None
        elif o in ('document', 'subdocument', 'script', 'image', 'stylesheet', 'xmlhttprequest',
                   'object', 'media', 'font', 'other', 'websocket', 'popup', 'ping', 'generichide',
                   'elemhide', 'specifichide', 'important', 'all'):
            continue
        else:
            # unknown or risky option (rewrite=, csp=, redirect=, removeparam=, ...)
            return None
    exception = body.startswith('@@')
    if exception:
        body = body[2:]
    if not body.startswith('||'):
        return None            # only domain-anchored rules are modelled
    rest = body[2:]
    # cut at the first separator
    cut = len(rest)
    for ch in ('^', '/', '*', '|'):
        i = rest.find(ch)
        if i != -1 and i < cut:
            cut = i
    host = rest[:cut].lower().strip('.')
    if not host or not host_re.match(host):
        return None
    path = rest[cut:]
    if path.startswith('^'):
        path = path[1:]
    path = path.split('^')[0]
    if '*' in path:
        path = path.split('*')[0]
    if '|' in path:
        path = path.split('|')[0]
    path = path.strip()
    if not path.startswith('/'):
        path = ''
    if len(path) > 80:
        path = path[:80]
    if exception:
        return ('exception', host, path)
    if path:
        return ('path', host, path)
    return ('thirdparty' if third_party else 'host', host, '')

def main(sources, out_path):
    hosts, thirdparty, exceptions = set(), set(), set()
    paths = collections.defaultdict(set)
    path_exceptions = collections.defaultdict(set)
    generic = []
    domain_cosmetic = collections.defaultdict(list)
    seen_generic = set()
    for src in sources:
        with open(src, encoding='utf-8', errors='ignore') as fh:
            for raw in fh:
                line = raw.strip()
                if not line or line.startswith('!') or line.startswith('['):
                    continue
                if '##' in line or '#@#' in line or '#?#' in line or '#$#' in line:
                    if '#@#' in line or '#?#' in line or '#$#' in line:
                        continue
                    dom, sel = line.split('##', 1)
                    sel = sel.strip()
                    if not sel or len(sel) < MIN_SELECTOR_LEN or not valid_selector.match(sel):
                        continue
                    if len(sel) > 200:
                        continue
                    if dom.strip() == '':
                        if sel not in seen_generic and len(generic) < GENERIC_CAP:
                            seen_generic.add(sel)
                            generic.append(sel)
                    else:
                        for d in dom.split(','):
                            d = d.strip().lower()
                            if not d or d.startswith('~') or '*' in d:
                                continue
                            if len(domain_cosmetic) >= DOMAIN_CAP and d not in domain_cosmetic:
                                continue
                            if len(domain_cosmetic[d]) < 12:
                                domain_cosmetic[d].append(sel)
                    continue
                parsed = parse_network(line)
                if not parsed:
                    continue
                kind, host, path = parsed
                if kind == 'exception':
                    if path:
                        path_exceptions[host].add(path)
                    else:
                        exceptions.add(host)
                elif kind == 'path':
                    paths[host].add(path)
                elif kind == 'thirdparty':
                    thirdparty.add(host)
                else:
                    hosts.add(host)

    hosts -= exceptions
    thirdparty -= exceptions
    os.makedirs(os.path.dirname(out_path), exist_ok=True)
    with open(out_path, 'w', encoding='utf-8') as out:
        out.write('# SoulBrowser filter data. Built from EasyList and EasyPrivacy (CC BY-SA 3.0).\n')
        out.write('[hosts]\n')
        for h in sorted(hosts):
            out.write(h + '\n')
        out.write('[thirdparty]\n')
        for h in sorted(thirdparty):
            out.write(h + '\n')
        out.write('[exceptions]\n')
        for h in sorted(exceptions):
            out.write(h + '\n')
        out.write('[paths]\n')
        for h in sorted(paths):
            for p in sorted(paths[h]):
                out.write(h + '|' + p + '\n')
        out.write('[path-exceptions]\n')
        for h in sorted(path_exceptions):
            for p in sorted(path_exceptions[h]):
                out.write(h + '|' + p + '\n')
        out.write('[cosmetic]\n')
        for s in generic:
            out.write(s + '\n')
        out.write('[cosmetic-domain]\n')
        for d in sorted(domain_cosmetic):
            for s in domain_cosmetic[d]:
                out.write(d + '|' + s + '\n')
    print('hosts', len(hosts), 'thirdparty', len(thirdparty), 'exceptions', len(exceptions),
          'path-hosts', len(paths), 'cosmetic', len(generic), 'cosmetic-domains', len(domain_cosmetic))

if __name__ == '__main__':
    main(sys.argv[2:], sys.argv[1])
