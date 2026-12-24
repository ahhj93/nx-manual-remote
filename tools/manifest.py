#!/usr/bin/env python3
"""Let the screens handle every kind of rotation themselves.

The app declares "keyboardHidden|orientation|screenSize". On recent phones a
rotation can also change screenLayout and smallestScreenSize: Android then
restarts the viewfinder in the middle of the video stream.

Usage: manifest.py <decoded-apk-folder>
"""
import os
import struct
import sys

if len(sys.argv) != 2:
    sys.exit(__doc__)

CONFIG_CHANGES = 0x0101001F
OLD = 0x4A0   # keyboardHidden | orientation | screenSize
NEW = 0xFF0   # + keyboard | navigation | screenLayout | uiMode | smallestScreenSize

path = os.path.join(sys.argv[1], 'AndroidManifest.xml')
data = bytearray(open(path, 'rb').read())
kind, _, size = struct.unpack_from('<HHI', data, 0)
assert kind == 3 and size == len(data), 'not a compiled manifest'

ids, count, pos = [], 0, 8
while pos < size:
    kind, header, length = struct.unpack_from('<HHI', data, pos)
    if kind == 0x0180:    # resource ids of the attribute names
        ids = struct.unpack_from('<%dI' % ((length - header) // 4), data, pos + header)
    elif kind == 0x0102:  # start of an element
        start, attr_size, attrs = struct.unpack_from('<HHH', data, pos + header + 8)
        for i in range(attrs):
            a = pos + header + start + i * attr_size
            name = struct.unpack_from('<I', data, a + 4)[0]
            if name < len(ids) and ids[name] == CONFIG_CHANGES:
                value = struct.unpack_from('<I', data, a + 16)[0]
                assert value == OLD, hex(value)
                struct.pack_into('<I', data, a + 16, NEW)
                count += 1
    pos += length
assert count, 'no activity found'
open(path, 'wb').write(data)
print('manifest: %d screens' % count)
