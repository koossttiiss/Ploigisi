"""Drops everything the app's map style never draws, and recompresses each tile harder."""
import sys, gzip
from multiprocessing import Pool
from deflate import gzip_compress
from pmtiles.reader import Reader, MmapSource, all_tiles
from pmtiles.writer import Writer
from pmtiles.tile import zxy_to_tileid, tileid_to_zxy
from mapbox_vector_tile.Mapbox import vector_tile_pb2 as pb

N = {'name', 'name:el'}
KEEP = {  # layer -> attributes the style reads
    'landcover': {'class', 'subclass'}, 'landuse': {'class'}, 'park': set(), 'waterway': {'intermittent'}, 'water': set(), 'aeroway': {'class'},
    'building': set(), 'transportation': {'class', 'brunnel'}, 'boundary': {'admin_level', 'maritime'}, 'housenumber': {'housenumber'},
    'transportation_name': N | {'class', 'ref'}, 'poi': N | {'class', 'subclass', 'rank'}, 'mountain_peak': N | {'rank'}, 'water_name': N, 'place': N | {'class'},
}
PLACES = {'city', 'town', 'village', 'suburb', 'quarter', 'neighbourhood', 'hamlet', 'island'}

COVER = {'wood', 'grass', 'wetland', 'sand'}
GREEN = {'park', 'garden', 'village_green', 'golf_course', 'recreation_ground'}
USE = {'residential', 'commercial', 'retail', 'industrial', 'suburb', 'neighbourhood', 'pitch', 'stadium', 'cemetery', 'playground', 'hospital', 'school', 'university', 'college'}
ROADS = {'minor', 'service', 'secondary', 'tertiary', 'primary', 'trunk', 'motorway', 'path', 'track', 'rail', 'transit', 'ferry'}

def slim(a):
    k, d = a; z = tileid_to_zxy(k)[0]
    t = pb.tile(); t.ParseFromString(gzip.decompress(d)); o = pb.tile()
    for l in t.layers:
        keep = KEEP.get(l.name)
        if keep is None or (z < 14 and l.name in ('building', 'poi')) or (z < 10 and l.name == 'mountain_peak'): continue
        keys, vals = list(l.keys), list(l.values); m = pb.tile.layer(); m.name = l.name; m.version = l.version; m.extent = l.extent
        ki, vi = {}, {}
        for f in l.features:
            a = {keys[f.tags[i]]: vals[f.tags[i + 1]] for i in range(0, len(f.tags), 2)}
            c = a['class'].string_value if 'class' in a else ''
            if l.name == 'boundary' and (a['admin_level'].int_value or a['admin_level'].uint_value or a['admin_level'].sint_value or a['admin_level'].double_value) != 2: continue
            if l.name == 'landcover' and c not in COVER and a['subclass'].string_value not in GREEN: continue
            if l.name == 'landuse' and c not in USE: continue
            if l.name == 'transportation' and (c not in ROADS or (z < 13 and c in ('path', 'track', 'service'))): continue
            if l.name == 'transportation_name' and (c in ('path', 'track', 'rail', 'transit', 'ferry') or (z < 11 and 'ref' not in a)): continue
            if l.name == 'place' and ((z < 11 and c in ('suburb', 'quarter', 'neighbourhood', 'hamlet')) or (z < 9 and c == 'village')): continue
            if l.name == 'waterway' and 'intermittent' in a and (a['intermittent'].int_value or a['intermittent'].uint_value or a['intermittent'].sint_value) == 1: continue
            if l.name == 'place' and c not in PLACES: continue
            if l.name == 'mountain_peak' and 'rank' in a and max(a['rank'].int_value, a['rank'].uint_value, a['rank'].sint_value) > 3: continue
            if 'name:el' in a and 'name' in a and a['name:el'].string_value == a['name'].string_value: del a['name:el']
            g = m.features.add(); g.type = f.type; g.geometry.extend(f.geometry)
            for q, v in a.items():
                if q not in keep: continue
                s = v.SerializeToString()
                if q not in ki: ki[q] = len(ki); m.keys.append(q)
                if s not in vi: vi[s] = len(vi); m.values.add().CopyFrom(v)
                g.tags.extend((ki[q], vi[s]))
        if m.features: o.layers.append(m)
    return k, bytes(gzip_compress(o.SerializeToString(), 12))

if __name__ == '__main__':
    src = MmapSource(open(sys.argv[1], 'rb')); r = Reader(src); h = r.header(); meta = r.metadata()
    tiles = sorted((zxy_to_tileid(*zxy), d) for zxy, d in all_tiles(src))
    print(len(tiles), 'tiles')
    with open(sys.argv[2], 'wb') as f, Pool() as p:
        w = Writer(f)
        for k, d in p.imap(slim, tiles, chunksize=64): w.write_tile(k, d)
        w.finalize(h, meta)
