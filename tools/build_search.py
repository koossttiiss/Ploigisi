"""Builds search.db (places, streets, POIs, addresses) from an OSM extract."""
import sys, re, math, sqlite3, unicodedata
from collections import defaultdict
import osmium

SRC, OUT = sys.argv[1], sys.argv[2]
GL = {'α':'a','β':'v','γ':'g','δ':'d','ε':'e','ζ':'z','η':'i','θ':'th','ι':'i','κ':'k','λ':'l','μ':'m','ν':'n','ξ':'x','ο':'o','π':'p','ρ':'r','σ':'s','τ':'t','υ':'y','φ':'f','χ':'ch','ψ':'ps','ω':'o'}

def norm(s):
    s = unicodedata.normalize('NFD', s.lower())
    s = ''.join(c for c in s if unicodedata.category(c) != 'Mn').replace('ς', 'σ')
    return ' '.join(re.findall(r'\w+', s))

def latin(n):
    return ''.join(GL.get(c, c) for c in n.replace('ου', 'ou').replace('μπ', 'b').replace('ντ', 'nt'))

SOUND = (('ου','u'),('αι','e'),('ει','i'),('οι','i'),('αυ','av'),('ευ','ev'),('τζ','ts'),('μπ','b'),('ντ','d'),('γκ','g'),('γγ','g'),('ck','k'),('sh','s'),('ch','x'),('th','θ'),('ph','f'),('ou','u'),('oo','u'),('ee','i'),('ea','i'))
LETTER = dict(zip('αβγδεζηθικλμνξοπρστυφχψωabcdefghijklmnopqrstuvwxyz', ('a','v','k','t','e','s','i','θ','i','k','l','m','n','ks','o','p','r','s','t','i','f','x','ps','o') + tuple('apktefkxikklmnopkrstuvvxis')))
def sound(name):
    """How a name sounds, roughly. The app has the same function (Sound.kt); both must agree."""
    out = []
    for w in norm(name).split():
        for a, b in SOUND: w = w.replace(a, b)
        w = re.sub(r'(.)\1+', r'\1', ''.join(LETTER.get(c, c) for c in w))
        out.append(w[:-1] if len(w) > 3 and w[-1] in 'sn' else w)
    return ''.join(out)

# (key, value) -> (label, extra words people type, base score)
P = {
 ('amenity','fuel'):('Βενζινάδικο','βενζίνη πρατήριο καύσιμα',30), ('amenity','charging_station'):('Φόρτιση αυτοκινήτου','φορτιστής ρεύμα',26),
 ('amenity','parking'):('Πάρκινγκ','parking στάθμευση',24), ('amenity','hospital'):('Νοσοκομείο','',42), ('amenity','clinic'):('Κλινική','ιατρείο',28),
 ('amenity','doctors'):('Ιατρείο','γιατρός',24), ('amenity','dentist'):('Οδοντίατρος','',22), ('amenity','pharmacy'):('Φαρμακείο','',28),
 ('amenity','police'):('Αστυνομία','αστυνομικό τμήμα',32), ('amenity','fire_station'):('Πυροσβεστική','',32), ('amenity','restaurant'):('Εστιατόριο','ταβέρνα φαγητό',26),
 ('amenity','fast_food'):('Φαγητό','σουβλάκι πίτσα fast food',24), ('amenity','cafe'):('Καφέ','καφετέρια',24), ('amenity','bar'):('Μπαρ','',22), ('amenity','pub'):('Μπαρ','',22),
 ('amenity','bank'):('Τράπεζα','',26), ('amenity','atm'):('ΑΤΜ','ανάληψη',22), ('amenity','post_office'):('Ταχυδρομείο','ελτα',26), ('amenity','school'):('Σχολείο','',26),
 ('amenity','kindergarten'):('Νηπιαγωγείο','',20), ('amenity','university'):('Πανεπιστήμιο','',36), ('amenity','college'):('Σχολή','',28), ('amenity','townhall'):('Δημαρχείο','δήμος',30),
 ('amenity','courthouse'):('Δικαστήριο','',28), ('amenity','place_of_worship'):('Εκκλησία','ναός',22), ('amenity','theatre'):('Θέατρο','',28), ('amenity','cinema'):('Κινηματογράφος','σινεμά',28),
 ('amenity','bus_station'):('Σταθμός λεωφορείων','κτελ',34), ('amenity','ferry_terminal'):('Λιμάνι','πλοία',34), ('amenity','car_rental'):('Ενοικίαση αυτοκινήτων','',22),
 ('amenity','car_wash'):('Πλυντήριο αυτοκινήτων','',22), ('amenity','marketplace'):('Αγορά','λαϊκή',26), ('amenity','library'):('Βιβλιοθήκη','',26), ('amenity','veterinary'):('Κτηνίατρος','',22),
 ('amenity','toilets'):('Τουαλέτες','wc',16), ('amenity','drinking_water'):('Πόσιμο νερό','βρύση',14),
 ('tourism','hotel'):('Ξενοδοχείο','',30), ('tourism','apartment'):('Διαμονή','διαμερίσματα',22), ('tourism','guest_house'):('Ξενώνας','διαμονή',24), ('tourism','hostel'):('Ξενώνας','hostel',24),
 ('tourism','motel'):('Ξενοδοχείο','',24), ('tourism','camp_site'):('Κάμπινγκ','camping',30), ('tourism','museum'):('Μουσείο','',34), ('tourism','attraction'):('Αξιοθέατο','',34),
 ('tourism','viewpoint'):('Θέα','',24), ('tourism','resort'):('Ξενοδοχείο','resort',30), ('tourism','zoo'):('Ζωολογικός κήπος','',30), ('tourism','theme_park'):('Λούνα παρκ','',28),
 ('historic','*'):('Μνημείο','αρχαιολογικός χώρος',28), ('leisure','resort'):('Ξενοδοχείο','resort',30), ('leisure','park'):('Πάρκο','',28), ('leisure','stadium'):('Γήπεδο','στάδιο',34),
 ('leisure','sports_centre'):('Αθλητικό κέντρο','γυμναστήριο',26), ('leisure','marina'):('Μαρίνα','σκάφη',30), ('leisure','fitness_centre'):('Γυμναστήριο','',22), ('leisure','beach_resort'):('Παραλία','',28),
 ('natural','beach'):('Παραλία','θάλασσα',32), ('natural','peak'):('Κορυφή','βουνό',28), ('natural','cave_entrance'):('Σπηλιά','σπήλαιο',26), ('natural','spring'):('Πηγή','',18),
 ('aeroway','aerodrome'):('Αεροδρόμιο','airport',46), ('railway','station'):('Σταθμός τρένου','μετρό οσε',36), ('railway','halt'):('Σταθμός τρένου','οσε',24),
 ('shop','supermarket'):('Σούπερ μάρκετ','supermarket',28), ('shop','mall'):('Εμπορικό κέντρο','mall',34), ('shop','car_repair'):('Συνεργείο','μηχανικός',24), ('shop','bakery'):('Φούρνος','αρτοποιείο ψωμί',22),
 ('shop','convenience'):('Μίνι μάρκετ','',20), ('shop','kiosk'):('Περίπτερο','',18), ('shop','*'):('Κατάστημα','μαγαζί',20), ('healthcare','*'):('Υγεία','ιατρείο',22), ('office','*'):('Γραφείο','εταιρεία',18),
 ('highway','services'):('ΣΕΑ','σταθμός εξυπηρέτησης αυτοκινητιστών',32), ('highway','rest_area'):('Χώρος στάθμευσης','ανάπαυση',22),
}
ORDER = ['aeroway','railway','amenity','tourism','leisure','natural','historic','shop','healthcare','highway','office']
UNNAMED = {('amenity','fuel'),('amenity','charging_station'),('amenity','pharmacy'),('amenity','parking'),('amenity','atm'),('amenity','toilets'),('amenity','drinking_water'),('highway','rest_area')}
PLACE = {'city':('Πόλη',100,12),'town':('Πόλη',78,5),'suburb':('Περιοχή',62,2),'village':('Χωριό',56,3),'quarter':('Συνοικία',48,1.5),'neighbourhood':('Γειτονιά',44,1),'hamlet':('Οικισμός',42,1.5),'island':('Νησί',74,0),'islet':('Νησίδα',30,0),'locality':('Τοποθεσία',24,0)}

places, streets, pois, addrs = [], defaultdict(list), [], []
posts, lights = defaultdict(list), []

# Main roads come before side streets of the same name.
ROAD = {'motorway': 8, 'trunk': 8, 'primary': 8, 'secondary': 6, 'tertiary': 3}

def names(t):
    n = t.get('name:el') or t.get('name') or t.get('brand') or t.get('operator')
    alts = {t.get(k) for k in ('name','name:en','int_name','alt_name','old_name','short_name','loc_name','brand','brand:en')} - {None}
    return n, ' '.join(alts)

def point(t, lat, lon):
    if 'place' in t and t['place'] in PLACE and ('name' in t or 'name:el' in t):
        n, a = names(t); places.append((n, a, t['place'], lat, lon, 1 if 'wikidata' in t else 0))
    code = re.sub(r'\D', '', t.get('addr:postcode') or (t.get('postal_code') if t.get('boundary') == 'postal_code' else '') or '')
    if len(code) == 5: posts[code].append((lat, lon))
    street, num = t.get('addr:street'), t.get('addr:housenumber')
    if street and num: addrs.append((street, num, lat, lon))
    for k in ORDER:
        v = t.get(k)
        if not v: continue
        hit = P.get((k, v)) or P.get((k, '*'))
        if not hit or v in ('no','vacant'): continue
        n, a = names(t)
        if not n:
            if (k, v) not in UNNAMED or t.get('access') in ('private','no'): continue
            n = hit[0]
        elif k == 'amenity' and v == 'parking' and t.get('access') == 'private': continue
        pois.append((n, a, hit[0], hit[1], hit[2] + (18 if ('wikidata' in t or 'wikipedia' in t) else 0) + (25 if 'iata' in t else 0), lat, lon))
        break

fp = osmium.FileProcessor(SRC).with_locations().with_areas()
for o in fp:
    if not len(o.tags): continue
    if o.is_node():
        if o.tags.get('highway') == 'traffic_signals': lights.append((round(o.location.lat, 6), round(o.location.lon, 6)))
        point(dict((x.k, x.v) for x in o.tags), o.location.lat, o.location.lon)
    elif o.is_way():
        t = o.tags
        if 'highway' in t and ('name' in t or 'name:el' in t) and t['highway'] not in ('services','rest_area','bus_stop'):
            pts = [(n.location.lat, n.location.lon) for n in o.nodes if n.location.valid()]
            if pts:
                n, a = names(t)
                streets[n].append((pts[len(pts)//2], a, len(pts), ROAD.get(t['highway'].replace('_link', ''), 0)))
    elif o.is_area():
        t = dict((x.k, x.v) for x in o.tags)
        if not (any(k in t for k in ORDER) or 'addr:housenumber' in t or 'addr:postcode' in t or t.get('boundary') == 'postal_code' or t.get('place') in ('island','islet')): continue
        r = next(iter(o.outer_rings()), None)
        if r is None: continue
        pts = [(n.lat, n.lon) for n in r]
        if pts: point(t, sum(p[0] for p in pts)/len(pts), sum(p[1] for p in pts)/len(pts))

print('raw', len(places), len(streets), len(pois), len(addrs), flush=True)

# nearest-place lookup on a 0.1 degree grid
grid = defaultdict(list)
for p in places:
    if PLACE[p[2]][2]: grid[(int(p[3]*10), int(p[4]*10))].append(p)
def km(a, b, c, d): return math.hypot((a-c)*111.2, (b-d)*111.2*math.cos(math.radians(a)))
def area(lat, lon, skip=None):
    best, city, bs, cs = None, None, 9, 14
    gy, gx = int(lat*10), int(lon*10)
    for y in range(gy-2, gy+3):
        for x in range(gx-2, gx+3):
            for p in grid.get((y, x), ()):
                if p[0] == skip: continue
                d = km(lat, lon, p[3], p[4]); s = d / PLACE[p[2]][2]
                if s < bs: best, bs = p[0], s
                if p[2] in ('city','town') and d < cs * (1 if p[2] == 'city' else .5) and (city is None or p[2] == 'city'): city, cs = p[0], d
    return ', '.join(dict.fromkeys(x for x in (best, city) if x))

rows = []
def add(name, alt, kind, words, score, lat, lon, ar):
    n = norm(' '.join((name, alt)))
    rows.append((name, kind, ar, round(lat, 6), round(lon, 6), score, norm(name), ' '.join(dict.fromkeys((n + ' ' + latin(n) + ' ' + norm(kind + ' ' + words + ' ' + ar)).split()))))

seen = set()
for n, a, k, lat, lon, w in sorted(places, key=lambda p: -PLACE[p[2]][1]):
    key = (n, round(lat, 1), round(lon, 1))
    if key in seen: continue
    seen.add(key)
    add(n, a, PLACE[k][0], '', PLACE[k][1] + 4*w, lat, lon, '' if k == 'city' else area(lat, lon, n))
for n, segs in streets.items():
    g = defaultdict(list)
    for (pt, a, c, r) in segs: g[area(*pt)].append((pt, a, c, r))
    for ar, s in g.items():
        s.sort(key=lambda x: (x[0][0], x[0][1])); m = s[len(s)//2]
        add(n, m[1], 'Δρόμος', 'οδός', 40 + min(8, len(s)//4) + max(x[3] for x in s), m[0][0], m[0][1], ar)
seen = set()
for n, a, k, w, sc, lat, lon in pois:
    key = (n, k, round(lat, 3), round(lon, 3))
    if key in seen: continue
    seen.add(key); add(n, a, k, w, sc, lat, lon, area(lat, lon))
seen = set()
for s, h, lat, lon in addrs:
    key = (s, h, round(lat, 3), round(lon, 3))
    if key in seen: continue
    seen.add(key); add(f'{s} {h}', '', 'Διεύθυνση', '', 30, lat, lon, area(lat, lon))

# Postal codes: the middle of the addresses that carry each one.
codes = {}
for c, l in posts.items():
    la = sorted(x[0] for x in l)[len(l)//2]; lo = sorted(x[1] for x in l)[len(l)//2]
    codes[c] = (la, lo, len(l))
print('postcodes from OSM', len(codes), 'with 3 or more addresses', sum(v[2] > 2 for v in codes.values()))
assert len(codes) > 800

db = sqlite3.connect(OUT)
db.executescript('''PRAGMA page_size=4096;
CREATE TABLE item(id INTEGER PRIMARY KEY,name TEXT,kind TEXT,area TEXT,lat REAL,lon REAL,score INTEGER,nn TEXT,ph TEXT);
CREATE TABLE post(code TEXT PRIMARY KEY,lat REAL,lon REAL,n INTEGER,area TEXT) WITHOUT ROWID;
CREATE TABLE light(lat REAL,lon REAL);
CREATE VIRTUAL TABLE fts USING fts4(content="",norm,prefix="2,3,4",tokenize=simple);''')
db.executemany('INSERT INTO item VALUES(?,?,?,?,?,?,?,?,?)', ((i, *r[:7], None if r[1] == 'Διεύθυνση' else sound(r[0])) for i, r in enumerate(rows, 1)))
# People say "Tsimiski" for "Ioanni Tsimiski": streets are also known without their first word.
SAINT = {'αγιου', 'αγιασ', 'αγιων', 'αγ', 'οσιου', 'παροδοσ', 'νεα', 'νεασ', 'νεου', 'εθνικησ', 'εθνικη', 'επαρχιακη', 'παλαια', 'προσ'}
alias = []
for i, r in enumerate(rows, 1):
    w = r[6].split()
    if r[1] == 'Δρόμος' and 2 <= len(w) <= 4 and w[0] not in SAINT and not w[0][0].isdigit() and not w[1][0].isdigit() and len(w[-1]) > 3: alias.append((sound(' '.join(w[1:])), i))
print('short street names', len(alias))
db.execute('CREATE TABLE alias(ph TEXT, id INTEGER)'); db.executemany('INSERT INTO alias VALUES(?,?)', alias); db.execute('CREATE INDEX alias_ph ON alias(ph)')
db.executemany('INSERT INTO post VALUES(?,?,?,?,?)', ((c, round(v[0], 6), round(v[1], 6), v[2], area(v[0], v[1])) for c, v in sorted(codes.items())))
db.executemany('INSERT INTO light VALUES(?,?)', sorted(lights))
db.execute('CREATE INDEX light_at ON light(lat)'); db.execute('CREATE INDEX item_ph ON item(ph) WHERE ph IS NOT NULL')
db.executemany('INSERT INTO fts(docid,norm) VALUES(?,?)', ((i, r[7]) for i, r in enumerate(rows, 1)))
db.execute("INSERT INTO fts(fts) VALUES('optimize')")
db.commit(); db.execute('VACUUM'); db.close()
print('rows', len(rows))
db = sqlite3.connect(OUT)
for q in ('λευκοσ* πυργ*', 'τσιμισκη*', 'σανη*', 'leykos* pyrg*', 'χαλκη*'):
    print(q, db.execute('SELECT name,kind,area,lat,lon,score FROM fts JOIN item ON id=docid WHERE fts MATCH ? ORDER BY score DESC LIMIT 5', (q,)).fetchall())
