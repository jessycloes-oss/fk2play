#!/usr/bin/env python3
"""Faux dongle SANS iPhone (2.3) : le dongle demarre puis n'envoie que des battements de coeur
pendant N secondes. Sert a tester la « Surveillance de CarPlay » (nouvelle demande de
connexion, puis relance de la session). Usage : make_nophone.py sortie.bin [secondes]"""
import struct, sys
MAGIC = 0x55AA55AA
PHASE, SOFTWARE_VERSION, HEARTBEAT = 0x03, 0xCC, 0xAA

def msg(t, payload=b""):
    return struct.pack("<IIii", MAGIC, len(payload), t, ~t) + payload

def main(out, secs):
    recs = []
    def add(delay, m):
        recs.append(struct.pack(">ii", int(delay), len(m)) + m)
    add(300, msg(SOFTWARE_VERSION, b"2025.02.25.1521CAY\x00"))
    add(100, msg(PHASE, struct.pack("<i", 7)))
    for _ in range(int(secs) // 2):
        add(2000, msg(HEARTBEAT))
    open(out, "wb").write(b"".join(recs))
    print(f"{len(recs)} messages, {secs} s sans iPhone")

if __name__ == "__main__":
    main(sys.argv[1], int(sys.argv[2]) if len(sys.argv) > 2 else 200)
