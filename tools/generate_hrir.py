#!/usr/bin/env python3
"""Generate the compact Rusonix HRIR grid from MIT KEMAR normal-pinna SOFA."""
import argparse
import ctypes as c
import math
import struct
from pathlib import Path

RATE = 44100
TAPS = 192
AZIMUTHS = range(0, 360, 15)
ELEVATIONS = (-40, -30, -15, 0, 15, 30, 45, 60, 75, 90)


def generate(source, destination):
    library = c.CDLL("libmysofa.so.1")
    library.mysofa_open.argtypes = [c.c_char_p, c.c_float, c.POINTER(c.c_int), c.POINTER(c.c_int)]
    library.mysofa_open.restype = c.c_void_p
    library.mysofa_close.argtypes = [c.c_void_p]
    library.mysofa_getfilter_float.argtypes = [
        c.c_void_p, c.c_float, c.c_float, c.c_float,
        c.POINTER(c.c_float), c.POINTER(c.c_float), c.POINTER(c.c_float), c.POINTER(c.c_float),
    ]
    library.mysofa_getfilter_float.restype = None
    length, error = c.c_int(), c.c_int()
    handle = library.mysofa_open(bytes(source), RATE, c.byref(length), c.byref(error))
    if not handle:
        raise SystemExit(f"Could not load SOFA data (libmysofa error {error.value})")
    try:
        left, right = (c.c_float * length.value)(), (c.c_float * length.value)()
        left_delay, right_delay = c.c_float(), c.c_float()
        with destination.open("wb") as out:
            out.write(struct.pack(">4s4I", b"RHRI", RATE, TAPS, len(AZIMUTHS), len(ELEVATIONS)))
            out.write(struct.pack(f">{len(ELEVATIONS)}i", *ELEVATIONS))
            for elevation in ELEVATIONS:
                el = math.radians(elevation)
                for azimuth in AZIMUTHS:
                    az = math.radians(-azimuth)  # UI angle is clockwise from front.
                    library.mysofa_getfilter_float(
                        handle, 1.4 * math.cos(el) * math.cos(az),
                        1.4 * math.cos(el) * math.sin(az), 1.4 * math.sin(el),
                        left, right, c.byref(left_delay), c.byref(right_delay),
                    )
                    for ear, delay in ((left, left_delay), (right, right_delay)):
                        shift = round(delay.value * RATE)
                        if not 0 <= shift < TAPS:
                            raise ValueError("SOFA delay is outside the FIR window")
                        response = [ear[i - shift] if 0 <= i - shift < length.value else 0.0
                                    for i in range(TAPS)]
                        out.write(struct.pack(f">{TAPS}f", *response))
    finally:
        library.mysofa_close(handle)


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("source", type=Path)
    parser.add_argument("destination", type=Path)
    args = parser.parse_args()
    generate(args.source, args.destination)
