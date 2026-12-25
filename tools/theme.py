#!/usr/bin/env python3
"""Put the screens of res/ into a fully decoded APK.

A file of res/ replaces every variant (screen size, density...) of the file with
the same name in the app; its resource id does not change. A value replaces the
value with the same name: a text only in its own language, the rest everywhere.

Usage: theme.py <decoded-apk-folder>
"""
import os
import re
import shutil
import sys
import xml.etree.ElementTree as ET

if len(sys.argv) != 2:
    sys.exit(__doc__)
APP = sys.argv[1]
OURS = os.path.join(os.path.dirname(os.path.dirname(os.path.abspath(__file__))), 'res')
THEIRS = os.path.join(APP, 'res')
ONE_NAME = {'download_files'}    # the name of the app, on the home screen: not translated

ANDROID = 'http://schemas.android.com/apk/res/android'
ET.register_namespace('android', ANDROID)


def kind(folder):
    return folder.split('-')[0]


def stem(name):
    return name.split('.')[0]


def write(tree, path):
    tree.write(path, encoding='utf-8', xml_declaration=True)


# --------------------------------------------------------------------------- files
replaced = added = 0
folders = sorted(os.listdir(OURS))
names = {(kind(d), stem(f)) for d in folders if kind(d) != 'values' for f in os.listdir(os.path.join(OURS, d))}
known = set()
for folder in os.listdir(THEIRS):
    if kind(folder) == 'values':
        continue
    for f in os.listdir(os.path.join(THEIRS, folder)):
        if (kind(folder), stem(f)) in names:
            os.remove(os.path.join(THEIRS, folder, f))
            known.add((kind(folder), stem(f)))
for folder in folders:
    if kind(folder) == 'values':
        continue
    os.makedirs(os.path.join(THEIRS, folder), exist_ok=True)
    for f in os.listdir(os.path.join(OURS, folder)):
        shutil.copy(os.path.join(OURS, folder, f), os.path.join(THEIRS, folder, f))

# -------------------------------------------------------------------------- values
texts, others = {}, set()
for folder in folders:
    if kind(folder) != 'values':
        continue
    for f in os.listdir(os.path.join(OURS, folder)):
        for e in ET.parse(os.path.join(OURS, folder, f)).getroot():
            if e.tag == 'string' and e.get('name') not in ONE_NAME:
                texts.setdefault(folder, set()).add(e.get('name'))
            else:
                others.add((e.tag, e.get('name')))
dropped = set()
for folder in sorted(os.listdir(THEIRS)):
    if kind(folder) != 'values':
        continue
    for f in sorted(os.listdir(os.path.join(THEIRS, folder))):
        if f == 'public.xml':
            continue
        path = os.path.join(THEIRS, folder, f)
        tree = ET.parse(path)
        root = tree.getroot()
        gone = [e for e in root if (e.tag, e.get('name')) in others
                or e.tag == 'string' and e.get('name') in texts.get(folder, ())]
        for e in gone:
            root.remove(e)
            dropped.add((e.tag, e.get('name')))
        if gone:
            write(tree, path)
for folder in folders:
    if kind(folder) != 'values':
        continue
    os.makedirs(os.path.join(THEIRS, folder), exist_ok=True)
    for f in os.listdir(os.path.join(OURS, folder)):
        shutil.copy(os.path.join(OURS, folder, f), os.path.join(THEIRS, folder, 'nx_' + f))

# ------------------------------------------- the viewfinder keeps its theme, except for its messages
path = os.path.join(THEIRS, 'values/styles.xml')
tree = ET.parse(path)
default = [e for e in tree.getroot() if e.get('name') == 'Theme.Default']
assert len(default) == 1
ET.SubElement(default[0], 'item', name='android:dialogTheme').text = '@style/Nx.Dialog'
write(tree, path)

# ------------------------------------------------------------------------ manifest
# The app declares "keyboardHidden|orientation|screenSize". On recent phones a rotation
# can also change the rest: Android then restarts the viewfinder in the middle of the stream.
CHANGES = 'keyboard|keyboardHidden|navigation|orientation|screenLayout|uiMode|screenSize|smallestScreenSize'
A = '{%s}' % ANDROID
path = os.path.join(APP, 'AndroidManifest.xml')
tree = ET.parse(path)
app = tree.getroot().find('application')
assert app.get(A + 'theme') == '@style/Theme.ShowWallpaper'
app.set(A + 'theme', '@style/Nx')
screens = app.findall('activity')
for a in screens:
    assert a.get(A + 'configChanges') == 'keyboardHidden|orientation|screenSize'
    a.set(A + 'configChanges', CHANGES)
    name = a.get(A + 'name').split('.')[-1]
    if name in ('LiveShutter', 'RemoteViewFinder'):
        a.set(A + 'theme', '@style/Theme.ShowWallpaper')
    elif name == 'LicenseDialog':
        a.set(A + 'theme', '@style/Nx.Page')
write(tree, path)

print('theme: %d files replaced, %d added, %d values replaced, %d screens' % (
    len(known), len(names - known), len(dropped), len(screens)))
