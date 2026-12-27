#!/usr/bin/env python3
"""Tram dung nghi (highway=services|rest_area) Viet Nam tu OSM -> vn-rest.json: [[lat, lon], ...] (app Nav: nhan TRAM DUNG khi offline)."""
import json
import sys

import osmium


class H(osmium.SimpleHandler):
    def __init__(self):
        super().__init__()
        self.out = []

    def node(self, n):
        if n.tags.get("highway") in ("services", "rest_area") and n.location.valid():
            self.out.append([round(n.location.lat, 6), round(n.location.lon, 6)])

    def way(self, w):
        if w.tags.get("highway") not in ("services", "rest_area"):
            return
        la = lo = k = 0
        for nd in w.nodes:
            if nd.location.valid():
                la += nd.location.lat; lo += nd.location.lon; k += 1
        if k:
            self.out.append([round(la / k, 6), round(lo / k, 6)])


h = H()
h.apply_file(sys.argv[1], locations=True)
json.dump(h.out, open(sys.argv[2], "w"))
print(len(h.out), "tram dung nghi")
