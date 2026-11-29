#!/usr/bin/env python3
"""Generate the Isola 3.0 teal fallback colour scheme, its contrast checks and a static preview."""
import math
def s2l(c):
    c/=255; return c/12.92 if c<=0.04045 else ((c+0.055)/1.055)**2.4
def l2s(c):
    c = 12.92*c if c<=0.0031308 else 1.055*c**(1/2.4)-0.055
    return c
def hex2rgb(h): h=h.lstrip('#'); return [int(h[i:i+2],16) for i in (0,2,4)]
def lum(h):
    r,g,b=[s2l(x) for x in hex2rgb(h)]; return 0.2126*r+0.7152*g+0.0722*b
def cr(a,b):
    la,lb=lum(a),lum(b); return (max(la,lb)+0.05)/(min(la,lb)+0.05)
M=[[0.4124564,0.3575761,0.1804375],[0.2126729,0.7151522,0.0721750],[0.0193339,0.1191920,0.9503041]]
Wn=(0.95047,1.0,1.08883)
def f(t): return t**(1/3) if t>216/24389 else (24389/27*t+16)/116
def finv(t): return t**3 if t**3>216/24389 else (116*t-16)/(24389/27)
def hex2lch(h):
    rgb=[s2l(x) for x in hex2rgb(h)]
    X,Y,Z=[sum(M[i][j]*rgb[j] for j in range(3)) for i in range(3)]
    fx,fy,fz=f(X/Wn[0]),f(Y/Wn[1]),f(Z/Wn[2])
    L=116*fy-16;a=500*(fx-fy);b=200*(fy-fz)
    return L,math.hypot(a,b),math.degrees(math.atan2(b,a))%360
Minv=[[3.2404542,-1.5371385,-0.4985314],[-0.9692660,1.8760108,0.0415560],[0.0556434,-0.2040259,1.0572252]]
def lch2rgb(L,C,H):
    a=C*math.cos(math.radians(H));b=C*math.sin(math.radians(H))
    fy=(L+16)/116;fx=fy+a/500;fz=fy-b/200
    X,Y,Z=finv(fx)*Wn[0],finv(fy)*Wn[1],finv(fz)*Wn[2]
    return [sum(Minv[i][j]*v for j,v in enumerate((X,Y,Z))) for i in range(3)]
def lch2hex(L,C,H):
    # reduce chroma until in gamut
    c=C
    while True:
        rgb=lch2rgb(L,c,H)
        if all(-1e-6<=x<=1+1e-6 for x in rgb) or c<=0: break
        c-=0.25
    rgb=[min(1,max(0,x)) for x in rgb]
    return '#%02X%02X%02X'%tuple(round(l2s(x)*255) for x in rgb)


# ---------------------------------------------------------------------------
# Isola 3.0 teal fallback scheme (design/NATIVE-ADDENDUM.md, section C).
# Tone = CIELAB L*, which is also HCT tone, so WCAG contrast between two roles
# depends only on their tones, whatever the hue. Standard library only.
# Run: python3 -I design/native/teal_scheme.py  (rewrites the JSON and the preview)
import json
import os

TONES = [0, 4, 6, 10, 12, 17, 20, 22, 24, 30, 40, 50, 60, 70, 80, 87, 90, 92, 94, 95, 96, 98, 99, 100]


def _interp(pts, t):
    ks = sorted(pts)
    for a, b in zip(ks, ks[1:]):
        if a <= t <= b:
            return pts[a] + (pts[b] - pts[a]) * (t - a) / (b - a)
    return pts[ks[-1]]


def palette(hue, chroma_curve, anchors=None):
    anchors = anchors or {}
    out = {}
    for t in TONES:
        if t in anchors:
            out[t] = anchors[t]
        elif t == 0:
            out[t] = '#000000'
        elif t == 100:
            out[t] = '#FFFFFF'
        else:
            out[t] = lch2hex(t, _interp(chroma_curve, t), hue)
    return out


# Anchors are the approved 2.x WebUI teal tokens (module/webroot/style.css).
P = palette(196, {0: 0, 4: 6, 6: 8, 10: 12, 20: 17, 30: 22, 40: 26, 80: 27, 87: 24, 90: 19,
                  92: 16, 94: 13, 95: 11, 96: 9, 98: 5, 99: 2.5, 100: 0},
            {10: '#002020', 20: '#003736', 30: '#00504F', 40: '#00696B', 80: '#80D5D3', 90: '#B5EDEA'})
S = palette(196, {0: 0, 10: 6, 40: 8, 90: 8, 96: 5, 99: 2, 100: 0})
TE = palette(256, {0: 0, 10: 12, 40: 18, 90: 14, 96: 6, 99: 2, 100: 0})
N = palette(176, {0: 0, 10: 3, 90: 2.5, 99: 1, 100: 0})
NV = palette(176, {0: 0, 10: 5, 30: 6, 90: 5, 99: 2, 100: 0})
# Material 3 baseline error palette, unchanged.
E = {10: '#410E0B', 20: '#601410', 30: '#8C1D18', 40: '#B3261E', 80: '#F2B8B5', 90: '#F9DEDC', 100: '#FFFFFF'}


def scheme(dark):
    def m(lt, dk):
        return dk if dark else lt
    r = dict(
        primary=m(P[40], P[80]), onPrimary=m(P[100], P[20]),
        primaryContainer=m(P[90], P[30]), onPrimaryContainer=m(P[10], P[90]),
        inversePrimary=m(P[80], P[40]),
        secondary=m(S[40], S[80]), onSecondary=m(S[100], S[20]),
        secondaryContainer=m(S[90], S[30]), onSecondaryContainer=m(S[10], S[90]),
        tertiary=m(TE[40], TE[80]), onTertiary=m(TE[100], TE[20]),
        tertiaryContainer=m(TE[90], TE[30]), onTertiaryContainer=m(TE[10], TE[90]),
        error=m(E[40], E[80]), onError=m(E[100], E[20]),
        errorContainer=m(E[90], E[30]), onErrorContainer=m(E[10], E[90]),
        surface=m(N[98], N[6]), onSurface=m(N[10], N[90]),
        surfaceVariant=m(NV[90], NV[30]), onSurfaceVariant=m(NV[30], NV[80]),
        outline=m(NV[50], NV[60]), outlineVariant=m(NV[80], NV[30]),
        surfaceDim=m(N[87], N[6]), surfaceBright=m(N[98], N[24]),
        surfaceContainerLowest=m(N[100], N[4]), surfaceContainerLow=m(N[96], N[10]),
        surfaceContainer=m(N[94], N[12]), surfaceContainerHigh=m(N[92], N[17]),
        surfaceContainerHighest=m(N[90], N[22]),
        inverseSurface=m(N[20], N[90]), inverseOnSurface=m(N[95], N[20]),
        scrim='#000000', surfaceTint=m(P[40], P[80]),
        # Isola extended role: caution (amber). Fixed in both colour modes.
        caution=m('#7A4A00', '#FFB95C'), onCaution=m('#FFFFFF', '#452B00'),
        cautionContainer=m('#FFE0B8', '#4A3000'), onCautionContainer=m('#2A1800', '#FFDDB8'),
    )
    # Isola semantic layer: which Material role each surface uses, per theme.
    r['page'] = r['surface'] if dark else r['surfaceContainerLow']
    r['group'] = r['surfaceContainer'] if dark else r['surfaceContainerLowest']
    r['field'] = r['surfaceContainerHigh']
    r['track'] = r['surfaceContainerHighest']
    return r


CHECKS = [
    ('text', 'onSurface', 'page'), ('text', 'onSurface', 'group'), ('text', 'onSurface', 'field'),
    ('text', 'onSurfaceVariant', 'page'), ('text', 'onSurfaceVariant', 'group'), ('text', 'onSurfaceVariant', 'field'),
    ('text', 'primary', 'page'), ('text', 'primary', 'group'), ('text', 'primary', 'field'),
    ('text', 'onPrimary', 'primary'), ('text', 'onPrimaryContainer', 'primaryContainer'),
    ('text', 'onSecondaryContainer', 'secondaryContainer'),
    ('text', 'onErrorContainer', 'errorContainer'), ('text', 'error', 'group'),
    ('text', 'onCautionContainer', 'cautionContainer'), ('text', 'caution', 'group'),
    ('text', 'inverseOnSurface', 'inverseSurface'), ('text', 'inversePrimary', 'inverseSurface'),
    ('non-text', 'error', 'errorContainer'), ('non-text', 'caution', 'cautionContainer'),
    ('non-text', 'primary', 'primaryContainer'), ('non-text', 'primary', 'group'),
    ('non-text', 'onPrimary', 'primary'), ('non-text', 'outline', 'track'),
    ('non-text', 'outline', 'group'), ('non-text', 'outline', 'field'), ('non-text', 'track', 'group'),
]


def contrast_rows(light, dark):
    rows = []
    for kind, fg, bg in CHECKS:
        need = 4.5 if kind == 'text' else 3.0
        a, d = cr(light[fg], light[bg]), cr(dark[fg], dark[bg])
        rows.append(dict(kind=kind, fg=fg, bg=bg, light=round(a, 2), dark=round(d, 2), need=need,
                         passes=a >= need and d >= need))
    return rows


def preview_html(light, dark, rows):
    def css(r):
        return ';'.join(f'--{k}:{v}' for k, v in r.items())

    def board(name, r):
        return f'''<section class="board" style="{css(r)}">
<h2>{name}</h2>
<div class="bar"><span class="title">Isola</span><span class="pill" style="background:var(--cautionContainer);color:var(--onCautionContainer)"><i style="background:var(--caution)"></i>Stopped</span></div>
<div class="banner" style="background:var(--cautionContainer);color:var(--onCautionContainer)"><span>Server stopped · Rules apply when it starts.</span><b style="color:var(--onCautionContainer)">Start</b></div>
<div class="search">Search apps</div>
<p class="label">Isolated · 2</p>
<div class="group">
 <div class="row"><span class="ic" style="background:#4C7A57">W</span><span class="tx"><b>WeChat</b><small>Sees Photos + Books · 1 export</small></span><span class="sw on"><span class="k"><svg viewBox="0 0 24 24" width="15" height="15" fill="none" stroke="currentColor" stroke-width="2.4" stroke-linejoin="round"><path d="M12 3l7 3v5c0 4.6-3 8.2-7 10-4-1.8-7-5.4-7-10V6z"/></svg></span></span></div>
 <div class="row"><span class="ic" style="background:#5E6CA8">Q</span><span class="tx"><b>Quark</b><small>Own storage only</small></span><span class="sw on"><span class="k"><svg viewBox="0 0 24 24" width="15" height="15" fill="none" stroke="currentColor" stroke-width="2.4" stroke-linejoin="round"><path d="M12 3l7 3v5c0 4.6-3 8.2-7 10-4-1.8-7-5.4-7-10V6z"/></svg></span></span></div>
</div>
<p class="label">Apps</p>
<div class="group">
 <div class="row"><span class="ic" style="background:#9A5B3C">S</span><span class="tx"><b>Solid Explorer</b><small>No storage permission</small></span><span class="sw"><span class="k"></span></span></div>
</div>
<div class="hero"><b>Isolated</b><small>Active in 3 processes</small></div>
<div class="tags"><span class="tag" style="background:var(--primary);color:var(--onPrimary)">Real</span><span class="tag" style="background:var(--primaryContainer);color:var(--onPrimaryContainer)">Mixed</span><span class="tag" style="background:var(--field);color:var(--onSurfaceVariant)">Private</span></div>
<div class="pills"><span class="pill" style="background:var(--field);color:var(--onSurface)"><i style="background:var(--outline)"></i>Loading</span><span class="pill" style="background:var(--primaryContainer);color:var(--onPrimaryContainer)">&#10003; Applied</span><span class="pill" style="background:var(--errorContainer);color:var(--onErrorContainer)"><i style="background:var(--error)"></i>Not applied</span></div>
<div class="pair"><span class="btn tonal">Cancel</span><span class="btn filled">Save</span></div>
<div class="snack"><span>WeChat isolated</span><b>Undo</b></div>
<div class="sw-grid">{''.join(f'<span class="chip" style="background:{v};color:{"#000" if lum(v) > 0.18 else "#fff"}">{k}<br>{v}</span>' for k, v in r.items())}</div>
</section>'''

    table = ''.join(f'<tr><td>{x["kind"]}</td><td><code>{x["fg"]}</code> on <code>{x["bg"]}</code></td>'
                    f'<td>{x["light"]}</td><td>{x["dark"]}</td><td>{x["need"]}</td><td>{"pass" if x["passes"] else "below (see note)"}</td></tr>'
                    for x in rows)
    return f'''<!doctype html>
<html lang="en"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">
<title>Isola teal fallback</title>
<!-- Generated by design/native/teal_scheme.py. Fictional app names. Static preview of the fallback scheme at 360 px, not a screenshot of the app. -->
<style>
body{{margin:0;padding:16px;font:14px/20px system-ui,Roboto,sans-serif;background:#ccc;color:#111}}
.boards{{display:flex;flex-wrap:wrap;gap:16px}}
.board{{width:360px;box-sizing:border-box;padding:16px;background:var(--page);color:var(--onSurface);border-radius:12px}}
.board h2{{margin:0 0 8px;font-size:14px;color:var(--onSurfaceVariant)}}
.bar{{display:flex;justify-content:space-between;align-items:center;min-height:56px}}
.title{{font-size:28px;line-height:36px;font-weight:600}}
.pill{{display:inline-flex;align-items:center;gap:8px;height:32px;padding:0 12px;border-radius:16px;font-weight:500;white-space:nowrap}}
.pill i{{width:8px;height:8px;border-radius:50%;display:inline-block}}
.banner{{display:flex;justify-content:space-between;align-items:center;gap:12px;padding:14px 16px;border-radius:20px;margin:8px 0}}
.search{{height:52px;border-radius:26px;background:var(--field);color:var(--onSurfaceVariant);display:flex;align-items:center;padding:0 16px;margin:8px 0}}
.label{{margin:16px 16px 8px;font-weight:500;color:var(--onSurfaceVariant)}}
.group{{background:var(--group);border-radius:24px;padding:4px 0}}
.row{{display:flex;align-items:center;gap:14px;min-height:64px;padding:0 16px}}
.ic{{width:40px;height:40px;border-radius:12px;color:#fff;display:grid;place-items:center;font-weight:600;flex:none}}
.tx{{flex:1;min-width:0;display:flex;flex-direction:column}}.tx b{{font-weight:400;font-size:16px;line-height:24px}}
.tx small{{color:var(--onSurfaceVariant);font-size:14px;white-space:nowrap;overflow:hidden;text-overflow:ellipsis}}
.sw{{position:relative;width:56px;height:32px;border-radius:16px;background:var(--track);flex:none}}
.sw .k{{position:absolute;left:8px;top:8px;width:16px;height:16px;border-radius:50%;background:var(--outline);font-size:0}}
.sw.on{{background:var(--primary)}}.sw.on .k{{left:28px;top:4px;width:24px;height:24px;background:var(--onPrimary);color:var(--primary);display:grid;place-items:center}}
.hero{{margin-top:16px;padding:20px 16px;border-radius:28px;background:var(--primaryContainer);color:var(--onPrimaryContainer);display:flex;flex-direction:column;gap:4px}}
.hero b{{font-size:22px;line-height:28px;font-weight:600}}
.tags,.pills{{display:flex;gap:8px;margin-top:12px;flex-wrap:wrap}}
.tag{{width:68px;text-align:center;font-size:12px;line-height:24px;border-radius:12px;font-weight:500}}
.pair{{display:flex;gap:8px;margin-top:12px}}.btn{{flex:1;height:48px;border-radius:24px;display:grid;place-items:center;font-weight:500}}
.tonal{{background:var(--field);color:var(--onSurface)}}.filled{{background:var(--primary);color:var(--onPrimary)}}
.snack{{display:flex;justify-content:space-between;align-items:center;margin-top:12px;min-height:48px;padding:0 8px 0 16px;border-radius:4px;background:var(--inverseSurface);color:var(--inverseOnSurface)}}
.snack b{{color:var(--inversePrimary);padding:0 8px}}
.sw-grid{{display:grid;grid-template-columns:repeat(3,1fr);gap:4px;margin-top:16px}}
.chip{{font-size:9px;line-height:12px;padding:6px 4px;border-radius:6px;overflow-wrap:anywhere}}
table{{border-collapse:collapse;margin-top:16px;background:#fff}}td{{border:1px solid #ddd;padding:4px 8px}}
</style></head><body>
<div class="boards">{board('Light', light)}{board('Dark', dark)}</div>
<table><tr><td>Kind</td><td>Pair</td><td>Light</td><td>Dark</td><td>Need</td><td>Result</td></tr>{table}</table>
</body></html>
'''


def main():
    here = os.path.dirname(os.path.abspath(__file__))
    light, dark = scheme(False), scheme(True)
    rows = contrast_rows(light, dark)
    data = {
        'source': 'design/native/teal_scheme.py; see design/NATIVE-ADDENDUM.md section C',
        'note': 'Fallback for dynamic colour. Tone = CIELAB L* = HCT tone.',
        'palettes': {name: {str(t): v for t, v in p.items()} for name, p in
                     (('primary', P), ('secondary', S), ('tertiary', TE), ('neutral', N),
                      ('neutralVariant', NV), ('error', E))},
        'light': light, 'dark': dark, 'contrast': rows,
    }
    with open(os.path.join(here, 'teal-scheme.json'), 'w') as f:
        json.dump(data, f, indent=1)
        f.write('\n')
    with open(os.path.join(here, 'scheme-preview.html'), 'w') as f:
        f.write(preview_html(light, dark, rows))
    for x in rows:
        print(f"{x['kind']:8s} {x['fg']:>22s} on {x['bg']:<20s} light {x['light']:5.2f}  dark {x['dark']:5.2f}  need {x['need']}  {'ok' if x['passes'] else 'BELOW'}")


if __name__ == '__main__':
    main()
