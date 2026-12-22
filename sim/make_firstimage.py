#!/usr/bin/env python3
"""Faux dongle « premiere image » (3.0) : reproduit l'ecran noir vu en voiture au demarrage.

  make_firstimage.py long_gop.h264 tout_idr.h264 sortie.bin

- dongle pret tout de suite, iPhone connecte 5 s plus tard (comme dans le journal du 20 dec.) ;
- video 30 i/s en images P seulement : une image complete (IDR) n'arrive que si FK2Play la
  demande (fichier sortie.bin.idr, lu par SimTransport), et les demandes faites avant la connexion
  de l'iPhone sont perdues.
Videos : ffmpeg ... -profile:v baseline -g 9999 (long_gop) et -g 1 (tout_idr), meme source.
"""
import struct, sys
from make_stream import msg, split_access_units, video, PHASE, PLUGGED, SOFTWARE_VERSION, HEARTBEAT

def main(long_gop, all_idr, out):
    p_aus = split_access_units(open(long_gop, "rb").read())
    i_aus = split_access_units(open(all_idr, "rb").read())
    n = min(len(p_aus), len(i_aus), 15 * 30)
    recs = []
    def add(d, m): recs.append(struct.pack(">ii", int(d), len(m)) + m)
    add(300, msg(SOFTWARE_VERSION, b"2025.02.25.1521CAY\x00"))
    add(100, msg(PHASE, struct.pack("<i", 7)))
    for _ in range(5):
        add(1000, msg(HEARTBEAT))
    add(0, msg(PLUGGED, struct.pack("<ii", 3, 1)))
    side = []
    for k in range(1, n):                 # on saute l'IDR initiale : images P seulement
        add(200 if k == 1 else 33, video(p_aus[k]))
        side.append(struct.pack(">ii", k, len(i_aus[k])) + i_aus[k])   # index video 1..n-1
        if k % 60 == 0:
            add(0, msg(HEARTBEAT))
    open(out, "wb").write(b"".join(recs))
    open(out + ".idr", "wb").write(b"".join(side))
    print(f"{len(recs)} messages, {n - 1} images P, iPhone a +5 s")

if __name__ == "__main__":
    main(*sys.argv[1:4])
