#!/usr/bin/env python3
# SPDX-License-Identifier: Apache-2.0
# Copyright 2026 Aivaras Aukselis
# Based on tools/test.py from Kiosk Satellite Plugins (https://github.com/jxlarrea/kiosk-satellite-plugins),
# Apache-2.0. Changed: checks the manifest, the generated card templates and their layout, and runs this plugin's
# tests instead of Hello World's.
"""Test the plugin against the SDK without a device."""
import json
import os
import re
import sys
from pathlib import Path
import subprocess
import tempfile

sys.path.insert(0, str(Path(__file__).resolve().parent))
from android_sdk import android_platform
from community_plugins import validate_manifest
from card_template import NEWER_FEATURES

root = Path(__file__).resolve().parents[1]
java_home = os.environ.get('JAVA_HOME')
def tool(name):
    return str(Path(java_home) / 'bin' / name) if java_home else name

manifest = json.loads((root / 'kiosk-satellite-plugin.json').read_text())
validate_manifest(manifest)

# The card templates are generated: the committed JSON must match its source.
cards = sorted((root / 'assets/cards').glob('*.json'))
committed = {p.name: p.read_text() for p in cards}
subprocess.run([sys.executable, str(root / 'tools/card_template.py')], check=True, stdout=subprocess.DEVNULL)
stale = [p.name for p in cards if p.read_text() != committed[p.name]]
if stale:
    raise SystemExit(f'{stale} were out of date with tools/card_template.py; they are now regenerated')

def walk(block, path, visit):
    if isinstance(block, dict):
        visit(block, path)
        for k, v in block.items():
            walk(v, f'{path}.{k}', visit)
    elif isinstance(block, list):
        for i, v in enumerate(block):
            walk(v, f'{path}[{i}]', visit)

def unwrap(b):
    while isinstance(b, dict) and b.get('type') == 'box' and 'child' in b and 'width' not in b:
        b = b['child']
    return b

layout = []
def check_layout(b, path):
    kids = [c for c in b.get('children', []) if isinstance(c, dict)] if b.get('type') in ('row', 'column') else []
    # Rows and columns put their gap even around a hidden child: such gaps leave empty space on the card.
    if b.get('gap') and any('visible' in c for c in kids):
        layout.append(f'{path}: a gap around a child that can hide')
    if b.get('type') == 'repeat' and b.get('gap') and 'index <' in json.dumps(b.get('template')):
        layout.append(f'{path}: a repeat gap around items that can hide')
    # A column that stretches, beside a flex child in a row, gets an unbounded width and fails to draw.
    if b.get('type') == 'row':
        for i, c in enumerate(kids):
            inner = unwrap(c)
            if not c.get('flex') and inner.get('type') == 'column' and inner.get('align') == 'stretch':
                layout.append(f'{path}.children[{i}]: a stretching column in a row')

# Expressions: brackets that close and only functions Kiosk Satellite knows. It draws a block whose expression
# does not parse as nothing, so a typo would only show as a missing part on the kiosk.
FUNCTIONS = {'abs', 'ago', 'alpha', 'any', 'all', 'attr', 'ceil', 'clamp', 'color', 'contains', 'count', 'date',
             'days_until', 'filter', 'find', 'fixed', 'floor', 'hours_until', 'iso', 'join', 'len', 'lower', 'map',
             'max', 'min', 'minutes_until', 'mix', 'num', 'pad', 'pow', 'round', 'slice', 'sqrt', 'state', 'str', 'sum',
             'time', 'upper'}
expressions = []
def check_expression(text, where):
    depth, quote = [], None
    for ch in text:
        if quote:
            if ch == quote:
                quote = None
        elif ch in "'\"":
            quote = ch
        elif ch in '([':
            depth.append(ch)
        elif ch in ')]':
            if not depth or depth.pop() != {')': '(', ']': '['}[ch]:
                expressions.append(f'{where}: unbalanced {ch!r} in {text}')
                return
    if depth or quote:
        expressions.append(f'{where}: unclosed in {text}')
    bare = re.sub(r"'[^']*'", "''", text)
    for name in re.findall(r'([A-Za-z_][A-Za-z0-9_]*)\s*\(', bare):
        if name not in FUNCTIONS:
            expressions.append(f'{where}: unknown function {name}() in {text}')

def walk_values(node, path):
    if isinstance(node, dict):
        for k, v in node.items():
            walk_values(v, f'{path}.{k}')
    elif isinstance(node, list):
        for i, v in enumerate(node):
            walk_values(v, f'{path}[{i}]')
    elif isinstance(node, str) and node.startswith('='):
        check_expression(node[1:], path)

def release(v):
    return tuple(int(x) for x in v.split('.'))

for name, text in committed.items():
    walk(json.loads(text), name, check_layout)
    walk_values(json.loads(text), name)
    newer = [f for f in NEWER_FEATURES if f in text]
    if newer and release(manifest['minAppVersion']) < (2026, 12, 10):
        raise SystemExit(f'{name}: {newer} need minAppVersion 2026.12.10 or later')
for c in manifest['dashboard']['cards']:
    if ('popup' in c or c.get('size', {}).get('rows') == 'auto') and release(manifest['minAppVersion']) < (2026, 12, 10):
        raise SystemExit('Card popups and size to content need minAppVersion 2026.12.10 or later')
if expressions:
    raise SystemExit('Card expressions:\n  ' + '\n  '.join(expressions))
if layout:
    raise SystemExit('Card layout:\n  ' + '\n  '.join(layout))

sdk_root = Path(os.environ.get('ANDROID_HOME', os.environ.get('ANDROID_SDK_ROOT', str(Path.home() / 'android-sdk'))))
try:
    platform = str(android_platform(sdk_root))
except ValueError as error:
    raise SystemExit(str(error)) from error
sources = [*sorted((root / 'sdk/src').rglob('*.java')), *sorted((root / 'src').rglob('*.java')), *sorted((root / 'tests').rglob('*.java'))]
with tempfile.TemporaryDirectory(prefix='trash-pickup-test-') as directory:
    subprocess.run([tool('javac'), '--release', '8', '-nowarn', '-cp', platform, '-d', directory, *map(str, sources)], check=True)
    subprocess.run([tool('java'), '-ea', '-cp', os.pathsep.join([directory, platform]), 'trashpickup.TrashPickupTest'], check=True, cwd=root)

subprocess.run([sys.executable, str(root / 'tools/test_android_sdk.py')], check=True)
subprocess.run([sys.executable, str(root / 'tools/test_plugin_manifest.py')], check=True)
subprocess.run([sys.executable, str(root / 'tools/test_plugin_assets.py')], check=True)
