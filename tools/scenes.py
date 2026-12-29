"""Draws landscapes for the fake camera, for the pictures of the README: tools/scenes.py folder/

Makes live.h264, photo.jpg, thumb.jpg and card/00.jpg to card/11.jpg. Needs rsvg-convert and ffmpeg.
"""
import math, os, random, subprocess, sys

W, H = 1536, 1024
# the sky from top to bottom, then three hills from far to near
COLORS = [
    ('#183c6e #fab46e', '#463c5a #28263e #141422'),
    ('#5a96d2 #d7e8f0', '#6e8c78 #466950 #223c2a'),
    ('#121230 #783c6e', '#3c2850 #261a3a #100c1c'),
    ('#3c6eaa #f0dcbe', '#968278 #645650 #342e2c'),
    ('#96aab9 #e1e4e2', '#788288 #545e64 #2c343a'),
    ('#0a0e1e #28385a', '#1e2842 #141c30 #080c18'),
    ('#fa8c50 #ffd68c', '#aa563c #6e342c #321818'),
]


def ridge(r, y, height, color):
    waves = [(r.random() * 6.28, r.uniform(.6, 1.6) * (i + 1), height / (i + 1)) for i in range(7)]
    points = ' '.join('%d,%.1f' % (x, y + sum(a * math.sin(p + f * x / W * 6.28) for p, f, a in waves)) for x in range(0, W + 8, 8))
    return '<polygon points="0,%d %s %d,%d" fill="%s"/>' % (H, points, W, H, color)


def scene(i):
    r = random.Random(i * 7 + 3)
    sky, hills = (c.split() for c in COLORS[i % len(COLORS)])
    x, y = r.uniform(.2, .8) * W, r.uniform(.2, .5) * H
    s = ['<svg xmlns="http://www.w3.org/2000/svg" width="%d" height="%d"><defs>' % (W, H),
         '<linearGradient id="sky" x2="0" y2="1"><stop stop-color="%s"/><stop offset=".7" stop-color="%s"/></linearGradient>' % tuple(sky),
         '<linearGradient id="sea" x2="0" y2="1"><stop stop-color="%s"/><stop offset="1" stop-color="%s"/></linearGradient>' % tuple(sky[::-1]),
         '<radialGradient id="sun"><stop offset=".04" stop-color="#fff5d6" stop-opacity=".95"/><stop offset=".2" stop-color="#ffe6b2" stop-opacity=".5"/>',
         '<stop offset="1" stop-color="#ffe6b2" stop-opacity="0"/></radialGradient></defs><rect width="100%" height="100%" fill="url(#sky)"/>']
    if i % len(COLORS) in (2, 5):
        s += ['<circle cx="%d" cy="%d" r="%.1f" fill="#fff" opacity="%.2f"/>' % (r.random() * W, r.random() * H * .6, r.uniform(.8, 2.4), r.uniform(.3, .9))
              for _ in range(240)]
    s.append('<circle cx="%d" cy="%d" r="260" fill="url(#sun)"/>' % (x, y))
    if i % 3 == 2:
        s.append('<rect y="%d" width="%d" height="%d" fill="url(#sea)"/>' % (H * .62, W, H))
        for _ in range(130):
            at = r.uniform(.64, 1)
            s.append('<rect x="%d" y="%d" width="%d" height="2.4" fill="#fff" opacity=".18"/>' % (r.random() * W, at * H, r.uniform(20, 150) * at))
        s.append(ridge(r, H * .98, 20, hills[2]))
    else:
        s += [ridge(r, H * y, height, color) for y, height, color in zip((.55, .7, .84), (90, 60, 40), hills)]
        for _ in range(26):
            x, y, h = r.random() * W, H * r.uniform(.86, 1.02), r.uniform(60, 190)
            s.append('<path d="M%d %d l%d %d h%d z" fill="%s"/><path d="M%d %d l%d %d h%d z" opacity=".4"/>'
                     % ((x, y - h, -h * .2, h, h * .4, hills[2]) + (x, y - h, -h * .2, h, h * .4)))
    return '\n'.join(s) + '</svg>'


def draw(svg, jpg):
    png = jpg + '.png'
    subprocess.run(['rsvg-convert', '-o', png], input=svg.encode(), check=True)
    subprocess.run(['ffmpeg', '-v', 'error', '-y', '-i', png, '-q:v', '3', jpg], check=True)
    os.remove(png)


out = sys.argv[1]
os.makedirs(out + '/card', exist_ok=True)
for n in range(12):
    draw(scene(n), '%s/card/%02d.jpg' % (out, n))
draw(scene(6), out + '/photo.jpg')
subprocess.run(['ffmpeg', '-v', 'error', '-y', '-i', out + '/photo.jpg', '-vf', 'scale=160:-2', out + '/thumb.jpg'], check=True)
subprocess.run(['ffmpeg', '-v', 'error', '-y', '-loop', '1', '-r', '30', '-i', out + '/photo.jpg', '-t', '4',
                '-vf', 'scale=640:424,pad=640:480:0:28,format=yuv420p', '-c:v', 'libx264', '-profile:v', 'main', '-tune', 'zerolatency',
                '-g', '30', '-x264-params', 'aud=1:repeat-headers=1', out + '/live.h264'], check=True)
