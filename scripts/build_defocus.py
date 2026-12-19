"""Generate the 15-second smoke font atlas (Python 3 + numpy)."""
import json
from pathlib import Path
import struct
import zlib
import numpy as np

ROOT = Path(__file__).resolve().parents[1] / 'docs/defocus/assets/f8resurs'
Y, X = np.mgrid[:100, :180]
GRID = np.random.default_rng(781).normal(size=(256, 256))


def smooth(x):
    x = np.clip(x, 0, 1)
    return x*x*(3-2*x)


def noise(x, y):
    i, j = np.floor(x).astype(int), np.floor(y).astype(int)
    u, v = smooth(x-i), smooth(y-j)
    return ((1-v)*((1-u)*GRID[j, i]+u*GRID[j, i+1]) +
            v*((1-u)*GRID[j+1, i]+u*GRID[j+1, i+1]))


def frame(t):
    # Advect the same field throughout; curls speed up as the haze breaks apart.
    clear = smooth((t-10)/5)
    y = Y + 2.7*t + 12*clear
    x = X + 3*np.sin(y/6+t*.45) + 4*noise(X/16, y/18)
    y = y + 3*np.cos(x/9-t*.6)
    n = noise(x/10, y/8) + .55*noise(x/5+32, y/4+t*.45) + .22*noise(x/2, y/2)
    p = np.tanh(n)
    # Local fill thresholds are independent of distance from the screen centre.
    fill = smooth((t-.65+.6*p)/4.45)
    holes = noise((x+20)/6, (y+10)/5+60)
    disperse = smooth((t-10.9+.85*np.tanh(holes)+.5*p)/2.7)
    # Opaque cloud cores with soft edges and open pockets between drifting plumes.
    density = smooth((p+.62)/.88)
    alpha = fill*(1-disperse)*(.12+.88*density)
    grey = (75+33*p+8*np.sin(n*3)).astype(int)
    # Nonzero alpha keeps every bitmap glyph's advance fixed, even in clear air.
    return np.stack([grey, grey+4, grey+8, np.maximum(1, np.rint(alpha*255))], -1).astype('uint8')


def chunk(tag, data):
    return struct.pack('>I', len(data))+tag+data+struct.pack('>I', zlib.crc32(tag+data))


if __name__ == '__main__':
    atlas = np.vstack([np.hstack([frame((10*r+c+.5)/10) for c in range(10)]) for r in range(15)])
    raw = b''.join(b'\0'+row.tobytes() for row in atlas)
    png = b'\x89PNG\r\n\x1a\n'+chunk(b'IHDR', struct.pack('>IIBBBBB',1800,1500,8,6,0,0,0))
    png += chunk(b'IDAT',zlib.compress(raw))+chunk(b'IEND',b'')
    (ROOT/'textures/gui/effects/defocus.png').write_bytes(png)
    rows = [''.join(chr(0xe100+r*120+c) for c in range(120)) for r in range(15)]
    font = {'providers': [{'type':'space','advances':{'\ue008':-1}},
            {'type':'bitmap','file':'f8resurs:gui/effects/defocus.png','height':800,'ascent':397,'chars':rows}]}
    (ROOT/'font/defocus.json').write_text(json.dumps(font,indent=2)+'\n')
