"""Writes every traffic light of an OSM extract as [lat, lon] pairs."""
import sys, json
import osmium

out = [(round(o.location.lat, 7), round(o.location.lon, 7)) for o in osmium.FileProcessor(sys.argv[1], osmium.osm.NODE).with_filter(osmium.filter.TagFilter(('highway', 'traffic_signals')))]
print(len(out), 'traffic lights'); assert len(out) > 2000
json.dump(out, open(sys.argv[2], 'w'))
