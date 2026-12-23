# Minimal Android hprof parser: per-class shallow sizes (app heap), dominator tree, retained sizes.
# usage: python3 -I hprof.py dump.hprof mapping.txt [topN]
import sys, struct, collections
path, mapping = sys.argv[1], sys.argv[2]
TOP = int(sys.argv[3]) if len(sys.argv) > 3 else 40
obf = {}
for line in open(mapping, encoding='utf-8', errors='replace'):
    if not line.startswith(' ') and ' -> ' in line and line.rstrip().endswith(':'):
        a, b = line.rstrip()[:-1].split(' -> ')
        obf[b] = a
data = open(path, 'rb').read()
p = data.index(b'\0') + 1
IDS = struct.unpack('>I', data[p:p+4])[0]; p += 12
assert IDS == 4
TS = {2: 4, 4: 1, 5: 2, 6: 4, 7: 8, 8: 1, 9: 2, 10: 4, 11: 8}
strings = {}; cname = {}
cls_super = {}; cls_isize = {}; cls_fields = {}; cls_statics = {}
obj_cls = {}; obj_size = {}; obj_heap = {}; obj_refs = {}; obj_raw = {}
roots = []
heapnames = {}
heap = 0
U4 = struct.Struct('>I').unpack_from
end = len(data)
while p < end:
    tag = data[p]; ln = U4(data, p + 5)[0]; p += 9; rend = p + ln
    if tag == 0x01:
        strings[U4(data, p)[0]] = data[p+4:rend].decode('utf-8', 'replace')
    elif tag == 0x02:
        cname[U4(data, p+4)[0]] = U4(data, p+12)[0]
    elif tag in (0x0C, 0x1C):
        while p < rend:
            st = data[p]; p += 1
            if st == 0xFF or st in (0x05, 0x07, 0x89, 0x8A, 0x8B, 0x8C, 0x8D, 0x90):
                if st != 0x90: roots.append(U4(data, p)[0])
                p += 4
            elif st == 0x01: roots.append(U4(data, p)[0]); p += 8
            elif st in (0x02, 0x03, 0x8E): roots.append(U4(data, p)[0]); p += 12
            elif st in (0x04, 0x06): roots.append(U4(data, p)[0]); p += 8
            elif st == 0x08: roots.append(U4(data, p)[0]); p += 12
            elif st == 0xFE:
                heap = U4(data, p)[0]; heapnames[heap] = strings.get(U4(data, p+4)[0]); p += 8
            elif st == 0x20:
                cid, = U4(data, p); sup = U4(data, p+8)[0]; isz = U4(data, p+32)[0]; p += 36
                n = struct.unpack_from('>H', data, p)[0]; p += 2
                for _ in range(n):
                    t = data[p+2]; p += 3 + TS[t]
                n = struct.unpack_from('>H', data, p)[0]; p += 2
                srefs = []; ssize = 0
                for _ in range(n):
                    nm = U4(data, p)[0]; t = data[p+4]; p += 5
                    if t == 2: srefs.append(U4(data, p)[0])
                    ssize += TS[t]; p += TS[t]
                n = struct.unpack_from('>H', data, p)[0]; p += 2
                fl = []
                for _ in range(n):
                    fl.append((strings.get(U4(data, p)[0]), data[p+4])); p += 5
                cls_super[cid] = sup; cls_isize[cid] = isz; cls_fields[cid] = fl
                obj_cls[cid] = 'CLASS'; obj_size[cid] = ssize; obj_heap[cid] = heap; obj_refs[cid] = srefs
            elif st == 0x21:
                oid, = U4(data, p); c = U4(data, p+8)[0]; n = U4(data, p+12)[0]
                obj_cls[oid] = c; obj_heap[oid] = heap; obj_raw[oid] = (p+16, n); p += 16 + n
            elif st == 0x22:
                oid, = U4(data, p); n = U4(data, p+8)[0]; c = U4(data, p+12)[0]
                obj_cls[oid] = ('OARR', c); obj_heap[oid] = heap; obj_size[oid] = 12 + 4*n
                obj_refs[oid] = [x for x in struct.unpack_from('>%dI' % n, data, p+16) if x]
                p += 16 + 4*n
            elif st == 0x23:
                oid, = U4(data, p); n = U4(data, p+8)[0]; t = data[p+12]
                obj_cls[oid] = ('PARR', t); obj_heap[oid] = heap; obj_size[oid] = 16 + TS[t]*n
                p += 13 + TS[t]*n
            elif st == 0xC3:
                oid, = U4(data, p); n = U4(data, p+8)[0]; t = data[p+12]
                obj_cls[oid] = ('PARR', t); obj_heap[oid] = heap; obj_size[oid] = 16 + TS[t]*n; p += 13
            else:
                raise SystemExit('unknown subtag %x at %d' % (st, p))
    p = rend

def deob(n):
    n = n.replace('/', '.')
    base = n.rstrip('[]'); suf = n[len(base):]
    return obf.get(base, base) + suf
cnames = {cid: deob(strings.get(sid, '?')) for cid, sid in cname.items()}
PT = {4: 'boolean[]', 5: 'char[]', 6: 'float[]', 7: 'double[]', 8: 'byte[]', 9: 'short[]', 10: 'int[]', 11: 'long[]'}
def label(o):
    c = obj_cls[o]
    if c == 'CLASS': return 'class ' + cnames.get(o, '?')
    if isinstance(c, tuple): return PT[c[1]] if c[0] == 'PARR' else cnames.get(c[1], '?')
    return cnames.get(c, '?')
# instance refs; skip Reference.referent (weak/soft)
reftypes = set()
for cid in cls_super:
    k = cid
    while k:
        if cnames.get(k) == 'java.lang.ref.Reference': reftypes.add(cid); break
        k = cls_super.get(k)
layout = {}
def lay(c):
    if c in layout: return layout[c]
    fs = []; k = c
    while k:
        fs += cls_fields.get(k, []); k = cls_super.get(k)
    offs = []; o = 0
    for nm, t in fs:
        if t == 2 and not (c in reftypes and nm == 'referent'): offs.append(o)
        o += TS[t]
    layout[c] = offs; return offs
for oid, (s, n) in obj_raw.items():
    c = obj_cls[oid]
    obj_size[oid] = cls_isize.get(c, n)
    obj_refs[oid] = [r for r in (U4(data, s+o)[0] for o in lay(c)) if r]
for oid in obj_cls:
    if obj_cls[oid] not in ('CLASS',) and not isinstance(obj_cls[oid], tuple):
        pass
app = {h for h, n in heapnames.items() if n == 'app'}
print('heaps', heapnames)
# shallow per class, app heap
sh = collections.Counter(); cnt = collections.Counter()
for o, h in obj_heap.items():
    if h in app: sh[label(o)] += obj_size.get(o, 0); cnt[label(o)] += 1
tot = sum(sh.values())
print('app heap objects %d, shallow total %.2f MB' % (sum(cnt.values()), tot/1e6))
print('--- top shallow classes (app heap)')
for k, v in sh.most_common(TOP): print('%9.1f KB %7d  %s' % (v/1e3, cnt[k], k))
# dominators (Cooper-Harvey-Kennedy) over reachable graph
ROOT = 0
nodes = [ROOT]; idx = {ROOT: 0}; succ = [[]]
rootset = [r for r in dict.fromkeys(roots) if r in obj_cls]
# also classes are roots (loaded classes)
rootset += [c for c in cls_super if c not in set(rootset)]
order = []; stack = [(ROOT, iter(rootset))]; seen = {ROOT}
preds = collections.defaultdict(list)
for r in rootset: preds[r].append(ROOT)
while stack:
    n, it = stack[-1]
    nxt = next(it, None)
    if nxt is None:
        stack.pop(); order.append(n); continue
    if nxt in seen or nxt not in obj_cls: continue
    seen.add(nxt)
    ch = [x for x in obj_refs.get(nxt, []) if x in obj_cls]
    for x in ch: preds[x].append(nxt)
    stack.append((nxt, iter(ch)))
po = {n: i for i, n in enumerate(order)}
rpo = order[::-1]
idom = {ROOT: ROOT}
def inter(a, b):
    while a != b:
        while po[a] < po[b]: a = idom[a]
        while po[b] < po[a]: b = idom[b]
    return a
changed = True
while changed:
    changed = False
    for n in rpo[1:]:
        new = None
        for pr in preds[n]:
            if pr in idom and pr in po:
                new = pr if new is None else inter(pr, new)
        if new is not None and idom.get(n) != new: idom[n] = new; changed = True
ret = collections.Counter()
for n in order:  # postorder: children before parents
    if n == ROOT: continue
    if obj_heap.get(n) in app: ret[n] += obj_size.get(n, 0)
    ret[idom[n]] += ret[n]
print('reachable app-heap retained total %.2f MB' % (ret[ROOT]/1e6))
unreach = sum(obj_size.get(o, 0) for o, h in obj_heap.items() if h in app and o not in seen)
print('unreachable (garbage) app-heap %.2f MB' % (unreach/1e6))
print('--- top retained objects')
for o, v in sorted(((o, v) for o, v in ret.items() if o != ROOT), key=lambda x: -x[1])[:TOP]:
    print('%9.1f KB  %s  idom=%s' % (v/1e3, label(o), label(idom[o]) if idom[o] else 'ROOT'))
# retained by class, counting only outermost instances of each class
print('--- retained by class (outermost instances)')
rc = collections.Counter(); rn = collections.Counter()
for o, v in ret.items():
    if o == ROOT or not v: continue
    l = label(o); k = idom[o]; outer = True
    while k:
        if label(k) == l: outer = False; break
        k = idom[k]
    if outer: rc[l] += v; rn[l] += 1
for k, v in rc.most_common(TOP * 2): print('%9.1f KB %6d  %s' % (v/1e3, rn[k], k))
import os
pc = os.environ.get('PATH_CLASS')
if pc:
    from collections import deque
    par = {}; q = deque()
    rootkind = set(dict.fromkeys(roots))
    for r in rootset: par[r] = None; q.append(r)
    while q:
        n = q.popleft()
        for x in obj_refs.get(n, []):
            if x in obj_cls and x not in par: par[x] = n; q.append(x)
    for o in obj_cls:
        if label(o) == pc:
            chain = []; k = o
            while k is not None: chain.append(label(k) + ('(gcroot)' if k in rootkind else '')); k = par.get(k)
            print('PATH', ' <- '.join(chain[:14]))
