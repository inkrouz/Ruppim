#!/usr/bin/env python3
"""Converts Java Edition structure .nbt files + vanilla worldgen data into a Bedrock resource for Ruppim.

Usage: convert_structures.py <structure dir> <misode/mcmeta data branch> <minecraft-data blocksJ2B.json>
"""
import gzip, json, os, struct, sys, glob

def rd(b, p, t):
    if t == 1: return struct.unpack_from('>b', b, p)[0], p + 1
    if t in (2, 3, 4, 5, 6):
        f = {2: '>h', 3: '>i', 4: '>q', 5: '>f', 6: '>d'}[t]
        return struct.unpack_from(f, b, p)[0], p + struct.calcsize(f)
    if t == 8:
        n = struct.unpack_from('>H', b, p)[0]
        return b[p + 2:p + 2 + n].decode('utf8', 'replace'), p + 2 + n
    if t == 9:
        et = b[p]; n = struct.unpack_from('>i', b, p + 1)[0]; p += 5; out = []
        for _ in range(n):
            v, p = rd(b, p, et); out.append(v)
        return out, p
    if t == 10:
        d = {}
        while True:
            tt = b[p]; p += 1
            if tt == 0: return d, p
            k, p = rd(b, p, 8); d[k], p = rd(b, p, tt)
    if t in (7, 11, 12):
        n = struct.unpack_from('>i', b, p)[0]
        return None, p + 4 + n * {7: 1, 11: 4, 12: 8}[t]
    raise ValueError(t)

def load(path):
    b = open(path, 'rb').read()
    if b[:2] == b'\x1f\x8b': b = gzip.decompress(b)
    _, p = rd(b, 1, 8)
    return rd(b, p, 10)[0]

src, mc, j2b_path = sys.argv[1:4]
root = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
data = os.path.join(mc, 'data/minecraft')

bedrock = load(os.path.join(root, 'src/main/resources/internal/leveldb_palette.nbt'))['blocks']
by_name = {}
for i, s in enumerate(bedrock):
    by_name.setdefault(s['name'], []).append(i)

def parse(s):
    name, _, rest = s.partition('[')
    return name, dict(x.split('=') for x in rest.rstrip(']').split(',') if x)

j2b = {}
for k, v in json.load(open(j2b_path)).items():
    n, p = parse(k)
    j2b.setdefault(n, []).append((p, v))

# blocks newer than the mapping table
FALLBACK = {'straw_bed': 'red_bed', 'red_poplar_leaves': 'oak_leaves', 'poplar_log': 'birch_log',
            'poplar_fence': 'birch_fence', 'white_wool_stairs': 'birch_stairs'}
DIRS = ['north', 'east', 'south', 'west']

def rot_dir(d, r):
    return DIRS[(DIRS.index(d) + r) % 4] if d in DIRS else d

def rotate(props, r):
    out = {}
    for k, v in props.items():
        if k in DIRS: out[rot_dir(k, r)] = v
        elif k == 'facing': out[k] = rot_dir(v, r)
        elif k == 'axis' and r % 2 and v in ('x', 'z'): out[k] = 'z' if v == 'x' else 'x'
        elif k == 'rotation': out[k] = str((int(v) + 4 * r) % 16)
        elif k == 'orientation': out[k] = '_'.join(rot_dir(x, r) for x in v.split('_'))
        elif k == 'shape' and ('_' in v) and not v.startswith(('inner', 'outer')):
            if v.startswith('ascending_'): out[k] = 'ascending_' + rot_dir(v[10:], r)
            else:
                a, b = (rot_dir(x, r) for x in v.split('_'))
                if a in ('east', 'west') and b in ('north', 'south'): a, b = b, a
                if {a, b} == {'north', 'south'}: a, b = 'north', 'south'
                if {a, b} == {'east', 'west'}: a, b = 'east', 'west'
                out[k] = a + '_' + b
        else: out[k] = v
    return out

missing = set()

def to_bedrock(name, props):
    """returns index in the Bedrock palette"""
    short = name.split(':')[1]
    if short in FALLBACK:
        name = 'minecraft:' + FALLBACK[short]
    cands = j2b.get(name)
    if not cands:
        missing.add(name); return by_name['minecraft:air'][0]
    best = max(cands, key=lambda c: sum(1 if props.get(k) == v else -1 for k, v in c[0].items() if k in props))
    bname, bprops = parse(best[1])
    if bname not in by_name:
        missing.add(bname); return by_name['minecraft:air'][0]
    def score(i):
        st = bedrock[i]['states']; n = 0
        for k, v in bprops.items():
            have = st.get(k)
            want = {'true': '1', 'false': '0'}.get(v, v)
            n += 10 if str(have) == want else -10
        return n
    return max(by_name[bname], key=score)

palette, palette_ids = [], {}

def state_id(name, props):
    key = (name, tuple(sorted(props.items())))
    if key not in palette_ids:
        entry = [to_bedrock(name, rotate(props, r)) for r in range(4)]
        entry.append(1 if props.get('waterlogged') == 'true' or name.endswith(('seagrass', 'kelp', 'kelp_plant')) else 0)
        palette_ids[key] = len(palette)
        palette.append(entry)
    return palette_ids[key]

def strip(s):
    return s[10:] if s.startswith('minecraft:') else s

COLORS = ['white', 'orange', 'magenta', 'light_blue', 'yellow', 'lime', 'pink', 'gray', 'light_gray', 'cyan',
          'purple', 'blue', 'brown', 'green', 'red', 'black']
templates = {}
for path in sorted(glob.glob(src + '/**/*.nbt', recursive=True)):
    name = os.path.relpath(path, src)[:-4].replace(os.sep, '/')
    d = load(path)
    pal = d.get('palette') or d['palettes'][0]
    blocks, jigsaws, loot = [], [], []
    for b in d['blocks']:
        s = pal[b['state']]; x, y, z = b['pos']; nbt = b.get('nbt', {})
        bname, props = s['id'], s.get('properties', {})
        if bname == 'minecraft:jigsaw':
            fname, fprops = parse(nbt.get('final_state', 'minecraft:air'))
            if ':' not in fname: fname = 'minecraft:' + fname
            final = -1 if fname == 'minecraft:structure_void' else state_id(fname, fprops)
            jigsaws.append([x, y, z, props.get('orientation', 'north_up'), strip(nbt.get('name', 'empty')),
                            strip(nbt.get('target', 'empty')), strip(nbt.get('pool', 'empty')), nbt.get('joint', 'rollable')])
            if final >= 0: blocks += [x, y, z, final]
            continue
        if bname == 'minecraft:structure_void': continue
        if bname == 'minecraft:structure_block':
            meta = nbt.get('metadata', '')
            if meta.startswith('Chest'): loot.append([x, y - 1, z, 'chests/shipwreck_supply'])
            blocks += [x, y, z, state_id('minecraft:air', {})]
            continue
        if 'LootTable' in nbt: loot.append([x, y, z, strip(nbt['LootTable'])])
        if bname.endswith('_bed') and bname.split(':')[1][:-4] in COLORS:
            # Bedrock stores the bed colour in the block entity
            loot.append([x, y, z, 'bed:%d' % COLORS.index(bname.split(':')[1][:-4])])
        blocks += [x, y, z, state_id(bname, props)]
    entities = [[e['blockPos'], e['nbt']['id']] for e in d['entities'] if 'id' in e['nbt']]
    templates[name] = {'s': d['size'], 'b': blocks, 'j': jigsaws, 'l': loot, 'e': entities}

def read_dir(sub):
    base = os.path.join(data, sub)
    return {os.path.relpath(p, base)[:-5]: json.load(open(p)) for p in glob.glob(base + '/**/*.json', recursive=True)}

pools = {}
for name, p in read_dir('worldgen/template_pool').items():
    elements = []
    def add(el, weight):
        t = strip(el['element_type'])
        if t == 'list_pool_element': add(el['elements'][0], weight)
        elif t in ('single_pool_element', 'legacy_single_pool_element'):
            loc = strip(el['location'])
            if loc in templates: elements.append([loc, weight, el.get('projection', 'rigid'), 1 if t.startswith('legacy') else 0])
        else: elements.append(['', weight, 'rigid', 0])
    for e in p['elements']: add(e['element'], e['weight'])
    pools[name] = {'f': strip(p.get('fallback', 'minecraft:empty')), 'e': elements}

tags = read_dir('tags/worldgen/biome')
def biomes(v):
    if isinstance(v, list): return sum((biomes(x) for x in v), [])
    if isinstance(v, dict): return biomes(v['id'])
    if v.startswith('#'): return biomes(tags[strip(v[1:])]['values'])
    return [strip(v)]

structures = {}
for name, s in read_dir('worldgen/structure').items():
    structures[name] = {'type': strip(s['type']), 'biomes': sorted(set(biomes(s['biomes']))),
                        'pool': strip(s.get('start_pool', '')), 'size': s.get('size', 0),
                        'max': s.get('max_distance_from_center', 80) if isinstance(s.get('max_distance_from_center', 80), int) else 80,
                        'anchor': strip(s.get('start_jigsaw_name', '')),
                        'surface': 'project_start_to_heightmap' in s, 'height': s.get('start_height', {})}

sets = {}
for name, s in read_dir('worldgen/structure_set').items():
    pl = s['placement']
    if strip(pl['type']) != 'random_spread': continue
    sets[name] = {'spacing': pl['spacing'], 'separation': pl['separation'], 'salt': pl['salt'],
                  'frequency': pl.get('frequency', 1.0),
                  'list': [[strip(x['structure']), x['weight']] for x in s['structures']]}

loot_tables = {'chests/' + k: v for k, v in read_dir('loot_table/chests').items()}
out = {'palette': palette, 'templates': templates, 'pools': pools, 'structures': structures,
       'sets': sets, 'loot': loot_tables}
target = os.path.join(root, 'src/main/resources/structures/vanilla_structures.json.gz')
with gzip.GzipFile(target, 'wb', mtime=0) as f:
    f.write(json.dumps(out, separators=(',', ':')).encode())
print('templates', len(templates), 'states', len(palette), 'pools', len(pools), 'missing', missing)
