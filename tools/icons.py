#!/usr/bin/env python3
"""Draw the icons of the app into res/drawable-xxhdpi (needs pycairo).

Only run this after changing a drawing: the pictures are kept in the repository.
Coordinates are in dp, on a 24 dp grid unless said otherwise.
"""
import math
import os

import cairo

OUT = os.path.join(os.path.dirname(os.path.dirname(os.path.abspath(__file__))), 'res/drawable-xxhdpi')
SCALE = 3
WHITE, GREY, ORANGE, DARK = 0xF4F4F4, 0xA9A9B0, 0xF08A1D, 0x1B1206
ROW, LINE = 0x2A2A2F, 0x62626A


def rgb(c, value, alpha=1.0):
    c.set_source_rgba((value >> 16) / 255, (value >> 8 & 255) / 255, (value & 255) / 255, alpha)


def icon(name, size=24, height=None):
    """Decorator: calls the drawing with a canvas in dp and saves the picture."""
    def save(draw):
        s = cairo.ImageSurface(cairo.FORMAT_ARGB32, int(size * SCALE), int((height or size) * SCALE))
        c = cairo.Context(s)
        c.scale(SCALE, SCALE)
        c.set_line_width(2)
        c.set_line_cap(cairo.LINE_CAP_ROUND)
        c.set_line_join(cairo.LINE_JOIN_ROUND)
        draw(c)
        os.makedirs(OUT, exist_ok=True)
        s.write_to_png(os.path.join(OUT, name + '.png'))
        return draw
    return save


def line(c, *points):
    c.move_to(*points[0])
    for p in points[1:]:
        c.line_to(*p)
    c.stroke()


def rounded(c, x, y, w, h, r):
    c.new_sub_path()
    c.arc(x + w - r, y + r, r, -math.pi / 2, 0)
    c.arc(x + w - r, y + h - r, r, 0, math.pi / 2)
    c.arc(x + r, y + h - r, r, math.pi / 2, math.pi)
    c.arc(x + r, y + r, r, math.pi, 1.5 * math.pi)
    c.close_path()


def camera(c, colour):
    rgb(c, colour)
    c.move_to(8.4, 6.6)
    c.line_to(9.6, 4.6)
    c.line_to(14.4, 4.6)
    c.line_to(15.6, 6.6)
    c.line_to(19.4, 6.6)
    c.arc(19.4, 8.6, 2, -math.pi / 2, 0)
    c.arc(19.4, 17.4, 2, 0, math.pi / 2)
    c.arc(4.6, 17.4, 2, math.pi / 2, math.pi)
    c.arc(4.6, 8.6, 2, math.pi, 1.5 * math.pi)
    c.close_path()
    c.stroke()
    c.arc(12, 12.8, 3.4, 0, 2 * math.pi)
    c.stroke()


@icon('nx_ic_camera')
def _(c):
    camera(c, WHITE)


@icon('nx_ic_camera_large', 32)
def _(c):
    c.scale(32 / 24, 32 / 24)
    c.set_line_width(1.8)
    camera(c, ORANGE)


@icon('nx_ic_camera_small', 24)
def _(c):
    camera(c, ORANGE)


@icon('nx_ic_settings')
def _(c):
    rgb(c, WHITE)
    teeth, inner, outer = 8, 6.6, 8.9
    for i in range(teeth):
        a = 2 * math.pi * i / teeth
        for r, d in ((inner, -.245), (outer, -.165), (outer, .165), (inner, .245)):
            x, y = 12 + r * math.sin(a + d), 12 - r * math.cos(a + d)
            c.line_to(x, y)
    c.close_path()
    c.stroke()
    c.arc(12, 12, 2.7, 0, 2 * math.pi)
    c.stroke()


@icon('nx_ic_delete')
def _(c):
    rgb(c, WHITE)
    line(c, (4.5, 7), (19.5, 7))
    line(c, (9, 6.6), (9.5, 4), (14.5, 4), (15, 6.6))
    line(c, (6.2, 7.2), (7.1, 19), (8.1, 20), (15.9, 20), (16.9, 19), (17.8, 7.2))
    line(c, (10.2, 11), (10.4, 16))
    line(c, (13.8, 11), (13.6, 16))


@icon('nx_ic_delete_small')
def _(c):
    rgb(c, GREY)
    line(c, (4.5, 7), (19.5, 7))
    line(c, (9, 6.6), (9.5, 4), (14.5, 4), (15, 6.6))
    line(c, (6.2, 7.2), (7.1, 19), (8.1, 20), (15.9, 20), (16.9, 19), (17.8, 7.2))
    line(c, (10.2, 11), (10.4, 16))
    line(c, (13.8, 11), (13.6, 16))


@icon('nx_ic_back')
def back(c):
    rgb(c, WHITE)
    line(c, (19.5, 12), (5, 12))
    line(c, (11, 6), (5, 12), (11, 18))


# Android 4 leaves no space around this icon
@icon('nx_ic_back_wide', 44, 24)
def _(c):
    c.translate(10, 0)
    back(c)


@icon('nx_ic_forward')
def _(c):
    rgb(c, GREY)
    line(c, (9.5, 6.5), (15, 12), (9.5, 17.5))


@icon('nx_ic_forward_on')
def _(c):
    rgb(c, ORANGE)
    line(c, (9.5, 6.5), (15, 12), (9.5, 17.5))


@icon('nx_ic_open')
def _(c):
    rgb(c, GREY)
    line(c, (6.5, 9.5), (12, 15), (17.5, 9.5))


@icon('nx_ic_close')
def _(c):
    rgb(c, GREY)
    line(c, (6.5, 14.5), (12, 9), (17.5, 14.5))


@icon('nx_ic_drop', 16)
def _(c):
    rgb(c, WHITE)
    c.set_line_width(1.8)
    line(c, (4, 6), (8, 10), (12, 6))


@icon('nx_ic_info')
def _(c):
    rgb(c, ORANGE)
    c.arc(12, 12, 8.6, 0, 2 * math.pi)
    c.stroke()
    line(c, (12, 11.4), (12, 16))
    c.arc(12, 8, 1.3, 0, 2 * math.pi)
    c.fill()


@icon('nx_ic_question')
def _(c):
    rgb(c, ORANGE)
    c.arc(12, 12, 8.6, 0, 2 * math.pi)
    c.stroke()
    c.arc(12, 9.9, 2.4, math.pi, 2.25 * math.pi)
    c.line_to(12, 13.4)
    c.stroke()
    c.arc(12, 16.2, 1.3, 0, 2 * math.pi)
    c.fill()


@icon('nx_play', 40)
def _(c):
    rgb(c, 0x000000, .5)
    c.arc(20, 20, 19, 0, 2 * math.pi)
    c.fill()
    rgb(c, 0xFFFFFF)
    c.move_to(16, 13)
    c.line_to(28, 20)
    c.line_to(16, 27)
    c.close_path()
    c.fill_preserve()
    c.stroke()


def tick(c, x, y, k, colour):
    rgb(c, colour)
    line(c, (x - 4.2 * k, y + .2 * k), (x - 1.2 * k, y + 3.2 * k), (x + 4.4 * k, y - 3 * k))


@icon('nx_check_on')
def _(c):
    rgb(c, ORANGE)
    rounded(c, 3, 3, 18, 18, 4.5)
    c.fill()
    c.set_line_width(2.2)
    tick(c, 12, 12, 1, DARK)


@icon('nx_check_off')
def _(c):
    rgb(c, GREY)
    rounded(c, 4, 4, 16, 16, 3.6)
    c.stroke()


@icon('nx_pick_on', 32)
def _(c):
    rgb(c, 0x000000, .25)
    c.arc(16, 16, 12, 0, 2 * math.pi)
    c.fill()
    rgb(c, ORANGE)
    c.arc(16, 16, 11, 0, 2 * math.pi)
    c.fill()
    c.set_line_width(2.2)
    tick(c, 16, 16, 1, DARK)


@icon('nx_pick_off', 32)
def _(c):
    rgb(c, 0x000000, .35)
    c.arc(16, 16, 11, 0, 2 * math.pi)
    c.fill()
    rgb(c, 0xFFFFFF)
    c.set_line_width(1.8)
    c.arc(16, 16, 10.2, 0, 2 * math.pi)
    c.stroke()


@icon('nx_spinner', 48)
def _(c):
    c.set_line_width(4)
    rgb(c, LINE, .6)
    c.arc(24, 24, 20, 0, 2 * math.pi)
    c.stroke()
    rgb(c, ORANGE)
    c.arc(24, 24, 20, -math.pi / 2, math.pi / 6)
    c.stroke()


def photo(c, w, h, k, colour):
    c.translate((w - 24 * k) / 2, (h - 24 * k) / 2)
    c.scale(k, k)
    c.set_line_width(1.6)
    rgb(c, colour)
    rounded(c, 3.6, 5, 16.8, 14, 2.4)
    c.stroke()
    c.arc(8.6, 9.7, 1.5, 0, 2 * math.pi)
    c.fill()
    line(c, (4.4, 16.8), (9, 13.4), (11.4, 15.2), (15.4, 11.2), (19.8, 15.4))


# the app reads these two as pictures, so they cannot be XML drawings
@icon('ml_loading', 40)
def _(c):
    rgb(c, ROW)
    c.paint()


@icon('sca_popup_img_none', 80)
def _(c):
    rgb(c, ROW)
    c.paint()
    photo(c, 80, 80, 1.6, LINE)
