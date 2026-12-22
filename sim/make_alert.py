#!/usr/bin/env python3
"""Faux dongle (2.3) : musique 44,1 kHz stereo en continu (blocs de 20 ms, au rythme reel) et,
de 4 a 7 s, une ALERTE envoyee EN MEME TEMPS au meme format, comme le son d'un SMS ou le
declencheur de l'appareil photo de l'iPhone.

  make_alert.py sortie.bin [type_alerte] [secondes]
  type_alerte = 2 (defaut) : alerte dans son propre flux, comme CarPlay ;
  type_alerte = 1 : alerte melangee au flux musique = ce que faisait FK2Play jusqu'en 2.3-test
                    (sert de comparaison : la piste deborde, des blocs sont jetes).
"""
import math, struct, sys

MAGIC = 0x55AA55AA
PLUGGED, PHASE, AUDIO, SOFTWARE_VERSION = 0x02, 0x03, 0x07, 0xCC
NAVI_START, NAVI_STOP, MEDIA_START = 6, 7, 10

def msg(t, payload=b""):
    return struct.pack("<IIii", MAGIC, len(payload), t, ~t) + payload

def pcm(freq, n, phase0, amp):
    out = bytearray()
    for i in range(n):
        v = int(amp * math.sin(2 * math.pi * freq * (phase0 + i) / 44100))
        out += struct.pack("<hh", v, v)
    return bytes(out)

def main(out, alert_type=2, secs=12):
    recs = []
    def add(delay, m):
        recs.append(struct.pack(">ii", int(delay), len(m)) + m)
    add(300, msg(SOFTWARE_VERSION, b"2025.02.25.1521CAY\x00"))
    add(100, msg(PHASE, struct.pack("<i", 7)))
    add(500, msg(PLUGGED, struct.pack("<ii", 3, 1)))
    add(50, msg(AUDIO, struct.pack("<ifi", 1, 0.0, 1) + bytes([MEDIA_START])))
    n = 882  # 20 ms a 44,1 kHz
    pos = 0
    for k in range(int(secs * 50)):
        t = k * 0.02
        add(20, msg(AUDIO, struct.pack("<ifi", 1, 0.0, 1) + pcm(440, n, pos, 8000)))
        if 4.0 <= t < 7.0:
            if abs(t - 4.0) < 1e-6:
                add(0, msg(AUDIO, struct.pack("<ifi", 1, 0.0, alert_type) + bytes([NAVI_START])))
            add(0, msg(AUDIO, struct.pack("<ifi", 1, 0.0, alert_type) + pcm(1320, n, pos, 6000)))
        if abs(t - 7.0) < 1e-6:
            add(0, msg(AUDIO, struct.pack("<ifi", 1, 0.0, alert_type) + bytes([NAVI_STOP])))
        pos += n
    open(out, "wb").write(b"".join(recs))
    print(f"{len(recs)} messages, {secs} s, alerte dans le flux {alert_type}")

if __name__ == "__main__":
    main(sys.argv[1], int(sys.argv[2]) if len(sys.argv) > 2 else 2, int(sys.argv[3]) if len(sys.argv) > 3 else 12)
