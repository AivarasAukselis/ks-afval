#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
# Copyright 2026 Aivaras Aukselis
"""Writes the card's templates: assets/cards/pill.json, the pills on the dashboard, and assets/cards/schedule.json,
the popup a tap on them opens. Edit them here, then run this script.

Each pill draws its own shape ("shell": false) with the geometry of Kiosk Satellite's Pill card: as tall as a row,
fully rounded, its padding 12% of the height and a disc filling the rest, the color softened as a lit pill's.
"""
import json
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
LINK = "ks://plugin/trash-pickup/"

def text(value, **kw):
    return {"type": "text", "text": value, **kw}


def link(command, arg=None):
    path = "'" + LINK + command + ("/' + " + arg if arg else "'")
    return {"action": "navigate", "navigation_path": "=" + path}


def _stack(kind, children, gap, **kw):
    """A row or column without gaps around hidden children. The card's column and row put their `gap` even
    around a hidden child, so each child after the first carries its gap as a margin instead, and only when
    something before it can show."""
    out, earlier = [], []
    for i, c in enumerate(children):
        vis = c.get("visible")
        if i == 0 or gap == 0:
            out.append(c)
        else:
            before = None if any(v is None for v in earlier) else " || ".join("(" + v[1:] + ")" for v in earlier)
            m = f"[{gap}, 0, 0, 0]" if kind == "column" else f"[0, 0, 0, {gap}]"
            inner = dict(c)
            inner.pop("visible", None)
            flex = inner.pop("flex", None)
            w = {"type": "box", "margin": json.loads(m) if before is None else "=" + before + " ? " + m + " : 0",
                 "child": inner}
            if vis:
                w["visible"] = vis
            if flex:
                w["flex"] = flex
            out.append(w)
        earlier.append(vis)
    return {"type": kind, "children": out, **kw}


def vstack(children, gap, align="stretch", **kw):
    """Stretch only where the column has a bounded width: as the card's body or a flex child of a row. A column
    beside a flex child in a row gets an unbounded width, and stretching there fails, so it aligns instead."""
    return _stack("column", children, gap, align=align, **kw)


def hstack(children, gap, **kw):
    return _stack("row", children, gap, **kw)


def listed(block, gap):
    """A repeat's item: its gap as a top margin, so items hidden past the limit leave no room."""
    return {**block, "margin": f"=index > 0 ? [{gap}, 0, 0, 0] : 0"}



T = "data.trash"
READY = "data.trash.ready == true"
PICKUPS = "(data.trash.pickups ?? [])"
# What the pills show: each type's next pickup, or every pickup, then at most as many pills as the card asks.
CHOSEN = "((config.show == 'all' ? data.trash.pickups : data.trash.next) ?? [])"
MOST = "(num(config.most) ?? 0)"
SHOWN = "(" + MOST + " > 0 ? slice(" + CHOSEN + ", 0, " + MOST + ") : " + CHOSEN + ")"
BG = "config.color_mode != 'icon'"
PAD = "clamp(size.row * 0.12, 4, 8)"
DISC = "(size.row - 2 * clamp(size.row * 0.12, 4, 8))"


def when(g):
    return ("(config.day_style == 'date' ? " + g + ".date : (config.day_style == 'both' ? " + g + ".day + ' · ' + "
            + g + ".date : " + g + ".day))")


STEP = 30  # How far each further disc sits to the right of the one before. Positions take numbers only.
LIT = "(skin.dark ? 0.42 : 0.32)"


def pill_fill(color):
    """A lit pill's fill, as the Pill card's: the card's color blended toward the type's."""
    return "mix(skin.card, " + color + ", " + LIT + ")"


def disc(item, size, under, i, many):
    """The i-th type's icon on a disc. On a lit pill the disc is the card's color at 85% over the pill, as the Pill
    card's; otherwise the type's color softly. The disc is opaque, with a ring in the color under it, so discs that
    overlap stay apart. A lone disc has no ring, as the Pill card's."""
    fill = ("=" + BG + " ? mix(" + under + ", skin.card, 0.85) : mix(skin.card, " + item + ".color, 0.2)") if under \
        else "=mix(skin.card, " + item + ".color, 0.2)"
    ring = "=" + many + " ? (" + ((BG + " ? " + under + " : skin.card") if under else "skin.card") + ") : null"
    return {"type": "box", "position": {"left": i * STEP, "top": 0},
            "width": "=" + size, "height": "=" + size, "radius": "=" + size + " / 2", "align": "center",
            "fill": fill, "border": ring, "border_width": 2,
            "child": {"type": "icon", "icon": "=" + item + ".icon", "size": "=" + size + " * 0.55",
                      "color": "=" + item + ".color"}}


def discs(g, size=DISC, under=None):
    """A pickup's types as discs overlapping like coins, up to three, the first on top."""
    n = "min(len(" + g + ".items), 3)"
    slots = [{**disc(g + ".items[" + str(i) + "]", size, under, i, "len(" + g + ".items) > 1"),
              "visible": "=len(" + g + ".items) > " + str(i)}
             for i in reversed(range(3))]
    return {"type": "stack", "width": "=" + size + " + (" + n + " - 1) * " + str(STEP), "height": "=" + size,
            "children": slots}


def pill(lead, title, info, fill, border, stretch):
    """The pill: as tall as a row, round ends, a disc, a title and a second line, spaced as the Pill card: its
    padding all round, half again between the disc and the texts and one and a half more at the end."""
    texts = vstack([
        text(title, size="=size.name", weight="semibold", max_lines=1),
        text(info, size="=size.state", color="skin.muted", max_lines=1, visible="=(" + info[1:] + ") != null"),
    ], 0, align="start")
    beside = {"type": "box", "margin": "=[0, 0, 0, " + PAD + " * 1.5]", "child": texts, **({"flex": 1} if stretch else {})}
    return {"type": "box", "height": "=size.row", "radius": "=size.row / 2",
            "padding": "=[" + PAD + ", " + PAD + " * 2.5, " + PAD + ", " + PAD + "]",
            "fill": fill, "border": border,
            "child": {"type": "row", "children": [lead, beside]}}


def pickup_pill(g, stretch):
    return pill(discs(g, under=pill_fill(g + ".color")),
                "=config.show_label != false ? " + g + ".label : " + when(g),
                "=config.show_label != false ? " + when(g) + " : null",
                "=" + BG + " ? " + pill_fill(g + ".color") + " : skin.card",
                "=" + BG + " ? null : skin.border", stretch)


def pills(stretch):
    """The pickups, each its own pill: side by side, on as many lines as they need, as trash-card's chips; or one
    per line across the card. The list is cut to size before it is drawn, so no hidden pill leaves a gap."""
    r = {"type": "repeat", "items": "=" + SHOWN, "as": "g", "direction": "column" if stretch else "wrap", "gap": 8,
         "template": pickup_pill("g", stretch),
         "visible": "=" + READY + " && len(" + SHOWN + ") > 0 && config.align " + ("==" if stretch else "!=")
                    + " 'stretch'"}
    return r


NOTICE_DISC = {"type": "box", "width": "=" + DISC, "height": "=" + DISC, "radius": "=" + DISC + " / 2",
               "align": "center", "fill": "skin.box",
               "child": {"type": "icon", "icon": "mdi:trash-can-outline", "size": "=" + DISC + " * 0.55",
                         "color": "skin.muted"}}

NOTICE = {**pill(NOTICE_DISC,
                 "=!(" + READY + ") ? 'Trash pickup' : (" + T + ".error != null ? 'Trash pickup' : 'No pickups')",
                 "=" + T + ".error ?? (!(" + READY + ") ? 'Reading the calendar…' : 'None in the next ' + " + T + ".days + ' days')",
                 "skin.card", "skin.border", False),
          "visible": "=!(" + READY + ") || " + T + ".error != null || len(" + SHOWN + ") == 0"}

PILL = {
    "type": "box", "shell": False, "align": "=config.align == 'left' ? 'left' : 'center'",
    "child": {"type": "column", "align": "center", "children": [NOTICE, pills(False), pills(True)]},
}

# The popup: every pickup in the days ahead.
def schedule_row(g):
    return listed({"type": "box", "child": hstack([
        discs(g, "(size.disc * 0.85)"),
        vstack([text("=" + g + ".label", size="=size.name", weight="semibold", max_lines=2),
                text("=" + g + ".date", size="=size.state", color="skin.muted", max_lines=1)], 2, flex=1),
        text("=" + g + ".day", size="=size.state", weight="semibold",
             color="=" + g + ".days <= 1 ? " + g + ".color : skin.muted")], 12)}, 14)


SCHEDULE = {
    "type": "box", "padding": "=size.inset ?? 12",
    "child": vstack([
        # The sheet's header names the popup, so the body starts with its span.
        text("='Pickups in the next ' + (" + T + ".days ?? 14) + ' days'", size="=size.state", color="skin.muted"),
        {"type": "repeat", "items": "=" + PICKUPS, "as": "g", "direction": "column", "template": schedule_row("g")},
        text("=" + T + ".error ?? (" + READY + " ? 'No pickups in these days' : 'Reading the calendar…')",
             size="=size.state", color="skin.muted", max_lines=3,
             visible="=!(" + READY + ") || " + T + ".error != null || len(" + PICKUPS + ") == 0"),
    ], 16),
}

# What Kiosk Satellite releases before 2026.12.10 do not draw. tools/test.py checks that minAppVersion allows them.
NEWER_FEATURES = ['"let"', '=>', '"popup"', '"confirmation"', 'slice(', 'player.']

if __name__ == "__main__":
    for name, card in (("pill.json", PILL), ("schedule.json", SCHEDULE)):
        out = ROOT / "assets/cards" / name
        out.write_text(json.dumps(card, indent=1, ensure_ascii=False) + "\n")
        print(f"Wrote {out.relative_to(ROOT)} ({out.stat().st_size} bytes)")
