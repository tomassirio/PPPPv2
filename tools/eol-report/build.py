"""out/stats.json -> out/report.html (A4 pages; render.py prints it)."""
import json, html, os, re, datetime as dt
from zoneinfo import ZoneInfo
from collections import Counter

BA = ZoneInfo("UTC")
HERE = os.path.dirname(os.path.abspath(__file__))
os.chdir(os.environ.get("OUT", os.path.join(HERE, "out")))
S = json.load(open("stats.json"))
tiers = json.load(open("tiers.json"))
words = json.load(open("words.json"))["words"]["Pokémon"]
E = html.escape
P = S["players"]
ASSETS = os.path.abspath(os.path.join(HERE, "../../frontend/src/lib/assets"))
# Play began on 27 Nov 2026 (24-26 were tests); the report ends the day it is made.
START = dt.datetime(2026, 11, 27, tzinfo=BA)


def mon(n, cls="", title=""):
    return f'<img class="mon {cls}" src="img/mon/{n}.png" title="{E(title)}" alt="">'


def av(handle, size=""):
    if os.path.exists(f"img/pic/{handle[1:]}.jpg"):
        return f'<img class="av {size}" src="img/pic/{handle[1:]}.jpg" alt="">'
    hue = sum(map(ord, handle)) * 47 % 360
    return f'<span class="av ini {size}" style="background:hsl({hue} 55% 45%)">{E(handle[1].upper())}</span>'


def gm(g):
    return f'<span class="game {g}">{g}</span>'


def fmt(n):
    return f"{n:,}"


def day(ms):
    return dt.datetime.fromtimestamp(ms / 1000, BA).strftime("%a %-d %b")


JOHTO = ["Zephyr", "Hive", "Plain", "Fog", "Storm", "Mineral", "Glacier", "Rising"]
KANTO = ["Boulder", "Cascade", "Thunder", "Rainbow", "Soul", "Marsh", "Volcano", "Earth"]
ID = {("@" + p["id"].split("@")[0]): p["id"] for p in P}
REIGN = S["longestReign"]["user"]
TITLE_PIC = {"Youngster": "youngster", "Bug Catcher": "bug-catcher", "Ace Trainer": "ace-trainer", "Gym Leader": "gym-leader",
             "Elite Four": "elite-four", "Champion": "champion", "Mt. Silver Legend": "red", "Pokémon Master": "red"}
GRADE = {"S+": "splus", "S": "s", "A": "a", "B": "b", "C": "c", "D": "d", "E": "e", "F": "f"}


def hue(user):
    h = 0x811C9DC5
    for c in user:
        h = ((h ^ ord(c)) * 0x01000193) & 0xFFFFFFFF
    return h % 360


def ncol(handle):
    return f"oklch(0.8 0.13 {hue(ID.get(handle, handle))})"


def un(handle):
    return f'<span class="un" style="color:{ncol(handle)}">{E(handle)}</span>' if handle.startswith("@") else E(handle)


def badges_img(p, cls=""):
    have = set(p["badgeNames"])
    j = "".join(f'<img src="img/{"kb" if n in have else "bb"}/j{i}.png" alt="">' for i, n in enumerate(JOHTO))
    k = "".join(f'<img src="img/{"kb" if n in have else "bb"}/k{i}.png" alt="">' for i, n in enumerate(KANTO))
    return f'<span class="bdg {cls}">{j}<i></i>{k}</span>'


def point_parts(p):
    return {"Species caught": 10 * p["caught"], "Badges": 100 * len(p["badgeNames"]), "Achievements": p["achPoints"],
            "Hall of Fame": 500 if p["hof"] else 0, "Species seen": 2 * p["seen"], "Link battles won": 25 * max(0, p["linkWins"] - p.get("rematches", 0)),
            "Level milestones": 5 * (p["level"] // 10)}


def points(p):
    return sum(point_parts(p).values())


_BASE = [(2,0,4,7,'rb'),(8,0,4,7,'rb'),(3,0,2,7,'rb2'),(9,0,2,7,'rb2'),(4,7,6,1,'rim'),(4,8,6,1,'rim'),(2,9,10,1,'rim'),(1,10,12,8,'rim'),(2,18,10,1,'rim'),(4,19,6,1,'rim'),
         (4,9,6,1,'face'),(2,10,10,8,'face'),(4,18,6,1,'face'),(4,17,8,1,'sh'),(11,12,1,5,'sh'),(3,10,3,1,'hi'),(2,11,1,3,'hi')]
_STAR = [(6,11,2,2,'em'),(3,13,8,1,'em'),(4,14,6,1,'em'),(5,15,4,1,'em'),(4,16,2,1,'em'),(8,16,2,1,'em')]
_PEAK = [(6,12,2,1,'snow'),(5,13,4,1,'em'),(6,13,2,1,'snow'),(4,14,6,1,'em'),(3,15,8,2,'em')]
_EYES = _PEAK + [(5,15,1,1,'gem'),(8,15,1,1,'gem')]
# AAAA++'s, torn row by row (Medals.svelte's GLITCH)
_TORN = {3: -1, 4: -1, 10: 2, 11: 2, 14: -2, 17: 1}
_GLITCH = [(x + _TORN.get(y + i, 0), y + i, w, 1, c) for x, y, w, h, c in _BASE + _EYES for i in range(h)] + [
    (0,5,3,1,'cy'),(11,2,3,1,'mg'),(9,11,3,1,'cy'),(2,13,3,1,'mg'),(10,16,3,1,'mg'),(1,17,2,1,'cy')]
_CROWN = [(3,11,1,1,'em'),(6,11,2,1,'em'),(10,11,1,1,'em'),(3,12,2,1,'em'),(6,12,2,1,'em'),(9,12,2,1,'em'),(3,13,8,3,'em'),(5,14,1,1,'gem'),(8,14,1,1,'gem'),(6,14,2,1,'snow')]
_PAL = {
    "e4": dict(face="#d08a4e", rim="#4f2609", sh="#a5602b", hi="#ffd9b0", em="#6f380f", rb="#2f62d6", rb2="#f4f6ff", snow="#fff", gem="#e0314b"),
    "red": dict(face="#d9dee6", rim="#3d4450", sh="#a3acb9", hi="#ffffff", em="#5b6573", rb="#c8242b", rb2="#1b1b20", snow="#fff", gem="#e0314b"),
    "plus": dict(face="#f5c842", rim="#7a4a00", sh="#d39a16", hi="#fff6c8", em="#8a5400", rb="#1b1b20", rb2="#f5c842", snow="#fff", gem="#e0314b"),
    "glitch": dict(face="#3a2a5c", rim="#0c0716", sh="#241640", hi="#29e6ff", em="#ff2fd0", rb="#ff2fd0", rb2="#29e6ff", snow="#fff", gem="#e0314b", cy="#29e6ff", mg="#ff2fd0"),
    "reign": dict(face="#b9a3ff", rim="#2e1d66", sh="#8a6fe6", hi="#f1ecff", em="#f5c842", rb="#6a3fd4", rb2="#f5c842", snow="#fff", gem="#e0314b"),
}


def medal(kind, h=18):
    px = _GLITCH if kind == "glitch" else _BASE + {"e4": _STAR, "red": _PEAK, "plus": _EYES, "reign": _CROWN}[kind]
    pal = _PAL[kind]
    rects = "".join(f'<rect x="{x}" y="{y}" width="{w}" height="{hh}" fill="{pal[c]}"/>' for x, y, w, hh, c in px)
    return f'<svg class="medal" viewBox="0 0 14 20" width="{h*0.7:.1f}" height="{h}" shape-rendering="crispEdges">{rects}</svg>'


def medals(p, h=18):
    out = []
    if "champion-of-johto" in p["achIds"]:
        out.append(medal("e4", h))
    if "the-silent-summit" in p["achIds"]:
        out.append(medal("red", h))
    if "aaaa-plus" in p["achIds"]:
        out.append(medal("plus", h))
    if "aaaa-plus-plus" in p["achIds"]:
        out.append(medal("glitch", h))
    if p["name"] == REIGN:
        out.append(medal("reign", h))
    return f'<span class="medals">{"".join(out)}</span>' if out else ""


def grade(g):
    return f'<span class="gr g-{GRADE.get(g, "f")}">{E(g)}</span>'


def ttl(p, icon=True, own=False):
    pic = TITLE_PIC.get(p["title"])
    img = f'<img class="tpic" src="img/cls/{pic}.png" alt="">' if icon and pic else ""
    if own:
        img = f'<img class="owspr" src="img/ow/{p["name"][1:]}.png" alt="">'
    return f'<span class="ttl">{img}{E(p["title"])} {grade(p["grade"])}</span>'


P.sort(key=lambda p: (-points(p), -p["score"]))

# ---------- derived numbers ----------
played = [p for p in P if p["points"] > 0]
bo = dict(S["blackouts"]["by"])
champions = sorted({h[0] for h in S["halloffame"]})
e4wins = {n: max(h["e4"], 1 if n in champions else 0) for n, h in S["hof"].items()}
for c in champions:
    e4wins.setdefault(c, 1)
redwins = {n: h["red"] for n, h in S["hof"].items() if h["red"]}
pluswins = {n: h.get("plus", 0) for n, h in S["hof"].items() if h.get("plus")}  # AAAA+ (2.3.0), counted apart from Red
ppwins = {n: h["plusplus"] for n, h in S["hof"].items() if h.get("plusplus")}  # AAAA++: when each win was, oldest first
REWARDS = ["Bulbasaur", "Charmander", "Squirtle", "Omanyte", "Kabuto", "Articuno", "Zapdos", "Moltres", "Mewtwo", "Mew", "Celebi"]
caught = {int(k): v for k, v in S["dex"]["caught"].items()}
seen = set(S["dex"]["seen"]) | set(caught)
battles = len(S["link"]["battles"]) // 2 + len(S["link"]["battles"]) % 2
trades = S["link"]["kinds"].get("TRADE", 0)
wonder = sum(S["wonder"].values())
hours = sum(p["hours"] for p in P)
badges = sum(p["johto"] + p["kanto"] for p in P)
chat = S["chat"]
notes = S["notes"]
gifts = int(S["stats"]["giftsSent"])
calls = sum(S["calls"].values())
prayers = sum(S["prayers"].values())
start = START.date()
end = min(dt.datetime.now(BA).date(), dt.date(2026, 12, 31))  # the end of service
ndays = (end - start).days + 1
firsts = dict(S["firstCatchers"])
chats = dict(chat["by"])
noteBy = dict(notes["by"])

# ---------- superlatives, one per Pib ----------
def top(key, pool=P):
    return max(pool, key=key)


def holders(achievement):
    return [p["name"] for p in P if achievement in p["achIds"]]


e4best = max(e4wins, key=e4wins.get) if e4wins else None
lone = holders("lone-wolf")
hooh = holders("tin-tower-guardian")

awards = [
    ("Lone Wolf", lambda: lone[0] if lone else None, "Beat AAAA on Mt. Silver with a single Pokémon"),
    ("Longest reign", lambda: S["longestReign"]["user"], f'{S["longestReign"]["hours"]:.0f} hours straight at #1'),
    ("No life", lambda: top(lambda p: p["hours"])["name"], f'{top(lambda p: p["hours"])["playTime"]} on the in-game clock'),
    ("Professor Oak's favourite", lambda: S["firstCatchers"][0][0], f'First in the group to catch {S["firstCatchers"][0][1]} species'),
    ("Whitney's punching bag", lambda: S["blackouts"]["by"][0][0], f'{S["blackouts"]["by"][0][1]} blackouts'),
    ("The town crier", lambda: chat["by"][1][0], f'{chat["by"][1][1]} chat messages'),
    ("Graffiti artist", lambda: notes["by"][0][0], f'{notes["by"][0][1]} notes left on the ground'),
    ("Devout", lambda: max(S["prayers"], key=S["prayers"].get), f'{max(S["prayers"].values())} prayers sent to God'),
    ("Elite Four regular", lambda: e4best, f'{e4wins.get(e4best, 0)} Hall of Fame entries'),
    ("Champion", lambda: S["halloffame"][-1][0] if S["halloffame"] else None, "Last Pib to beat Lance"),
    ("Tin Tower Guardian", lambda: hooh[0] if hooh else None, "The only Pib to catch Ho-Oh" if len(hooh) == 1 else "Caught Ho-Oh"),
    ("Collector", lambda: top(lambda p: p["caught"], [p for p in P if p["name"] not in award])["name"], "Most species caught of the rest"),
]
award = {}
for title, who, why in awards:
    n = who()
    if n and n not in award:
        award[n] = (title, why)

# ---------- pieces ----------
def podium():
    out = []
    for i in [1, 0, 2]:
        p = P[i]
        party = "".join(mon(m["n"], title=m["name"]) for m in p["party"])
        out.append(f'''<div class="pod pod{i+1}">
          {av(p["name"], "big")}<div class="pname">{un(p["name"])}{medals(p, 20)}</div>
          <div class="ptrainer">{E(p["display"])} {gm(p["game"])}</div>
          <div class="ptitle">{ttl(p, own=True)}</div>
          <div class="party">{party}</div>
          <div class="step">{place_medal(i+1)}<b>{fmt(points(p))}</b><small>points · Trainer Score {p["score"]}</small></div>
        </div>''')
    return "".join(out)


# The scoreboard's podium medals (RankNumber + Crown): a coin of the metal on its ribbon, the crown over #1. SVG with
# no filters or shadows (Preview draws those as grey boxes).
METAL = {1: ("#fff6c9", "#f7d774", "#d9a520", "#b8860b", "#c6303a", "rgb(40,28,6)"),
         2: ("#ffffff", "#e1e6eb", "#b3bcc4", "#7d8790", "#2f6fbf", "rgb(30,36,42)"),
         3: ("#f6c79a", "#dc9a62", "#b06a35", "#8a4b22", "#2f8f4e", "rgb(46,23,8)")}


def place_medal(n):
    a, b, c, d, rib, ink = METAL[n]
    crown = ('<path d="M10 11 L11 4 L15 7.5 L20 1.5 L25 7.5 L29 4 L30 11 Z" fill="url(#cr)" stroke="#8a6508" stroke-width=".8" stroke-linejoin="round"/>'
             '<circle cx="20" cy="1.8" r="1.1" fill="#e8434f"/><circle cx="11" cy="4.2" r=".8" fill="#4aa3df"/><circle cx="29" cy="4.2" r=".8" fill="#4aa3df"/>'
             '<defs><linearGradient id="cr" x1="0" y1="0" x2="0" y2="1"><stop offset="0" stop-color="#fff2b0"/><stop offset="1" stop-color="#d9a522"/></linearGradient></defs>') if n == 1 else ""
    return f'''<svg class="pm" viewBox="0 0 40 60" aria-hidden="true"><defs><radialGradient id="m{n}" cx=".35" cy=".3" r=".75">
      <stop offset="0" stop-color="{a}"/><stop offset=".35" stop-color="{b}"/><stop offset=".7" stop-color="{c}"/><stop offset="1" stop-color="{d}"/></radialGradient></defs>
      {crown}<path d="M12.5 11 H27.5 V30 L20 25 L12.5 30 Z" fill="{rib}"/><rect x="19" y="11" width="2" height="16" fill="rgba(255,255,255,.35)"/>
      <circle cx="20" cy="41" r="17" fill="url(#m{n})"/><circle cx="20" cy="41" r="15.6" fill="none" stroke="rgba(0,0,0,.14)" stroke-width="1.4"/>
      <path d="M6.5 48 A17 17 0 0 0 33.5 48" fill="none" stroke="rgba(0,0,0,.18)" stroke-width="1.2"/>
      <text x="20" y="47.5" text-anchor="middle" font-family="'Press Start 2P'" font-size="14" fill="{ink}" fill-opacity=".85">{n}</text></svg>'''


def badge_row(p):
    j = "".join(f'<i class="b {"on" if k < p["johto"] else ""}"></i>' for k in range(8))
    k = "".join(f'<i class="b k {"on" if x < p["kanto"] else ""}"></i>' for x in range(8))
    return f'<span class="badges">{j}</span><span class="badges">{k}</span>'


def table():
    rows = []
    for i, p in enumerate(P):
        if p["score"] < 50:
            continue
        party = "".join(mon(m["n"], "tiny", m["name"]) for m in p["party"])
        rows.append(f'''<tr><td class="rk">{i+1}</td><td><div class="who">{av(p["name"])}<div><b>{un(p["name"])}</b>{medals(p, 13)}<div class="sub">{E(p["display"])}</div></div></div></td><td>{gm(p["game"])}</td>
          <td class="num"><b>{fmt(points(p))}</b></td><td class="num">{p["score"]}</td><td>{ttl(p, own=True)}</td>
          <td>{badges_img(p, "sm")}</td><td class="pty">{party}</td></tr>''')
    return "".join(rows)


def reign_svg():
    t0 = START.timestamp() * 1000
    t1 = max(r["end"] for r in S["reigns"])
    W, H = 640, 150
    people = [u for u, _ in S["reignTotals"]]
    colors = ["#f2c14e", "#6ea3ff", "#e76f51", "#b07ce8", "#7ccbe0"]
    col = {u: colors[i % len(colors)] for i, u in enumerate(people)}
    rowh = 22
    x = lambda t: 110 + (t - t0) / (t1 - t0) * (W - 120)
    out = [f'<svg viewBox="0 0 {W} {len(people)*rowh+34}" class="chart">']
    d = t0
    while d < t1:
        out.append(f'<line x1="{x(d):.1f}" x2="{x(d):.1f}" y1="0" y2="{len(people)*rowh}" class="grid"/>')
        out.append(f'<text x="{x(d)+2:.1f}" y="{len(people)*rowh+14}" class="axis">{dt.datetime.fromtimestamp(d/1000, BA).strftime("%-d")}</text>')
        d += 86400000
    out.append(f'<text x="{W-10}" y="{len(people)*rowh+30}" class="axis" text-anchor="end">days of Nov–Dec (UTC)</text>')
    for i, u in enumerate(people):
        y = i * rowh
        out.append(f'<text x="0" y="{y+15}" class="lbl" style="fill:{ncol(u)}">{E(u)}</text>')
        for r in S["reigns"]:
            if r["user"] == u:
                out.append(f'<rect x="{x(max(r["start"],t0)):.1f}" y="{y+4}" width="{max(2, x(r["end"])-x(max(r["start"],t0))):.1f}" height="{rowh-8}" rx="3" fill="{ncol(u)}"/>')
    out.append("</svg>")
    return "".join(out)


def foe_icon(label):
    if label.startswith("a wild "):
        name = label[7:].rsplit(" Lv", 1)[0]
        return f'<img class="bi" src="img/mon/{words.index(name) + 1}.png" alt="">' if name in words else ""
    who = label.split(" ")[-1]
    if who in ("Red", "AAAA"):
        return '<img class="bi tr" src="img/cls/red.png" alt="">'
    return f'<img class="bi tr" src="img/foe/{who}.png" alt="">' if os.path.exists(f"img/foe/{who}.png") else ""


def aaaa(label):
    """Mt. Silver's trainer goes by AAAA in this report (not the Red Gyarados)."""
    return re.sub(r"\bRed\b(?! Gyarados)", "AAAA", label.removeprefix("? "))  # "? " = the game's PKMN glyph


def bars(items, maxv=None, unit="", cls="", icon=None):
    maxv = maxv or max(v for _, v in items)
    return "".join(f'<div class="bar {cls}"><span class="bl">{icon(str(k)) if icon else ""}{un(aaaa(str(k)))}</span><span class="bt"><i style="width:{v/maxv*100:.1f}%"></i></span><span class="bv">{fmt(v) if isinstance(v,int) else f"{v:.0f}"}{unit}</span></div>' for k, v in items)


def col_chart(values, labels, h=120, w=640, color="var(--blue)"):
    n = len(values)
    mx = max(values)
    bw = w / n
    out = [f'<svg viewBox="0 0 {w} {h+18}" class="chart">']
    for i, v in enumerate(values):
        bh = v / mx * h
        out.append(f'<rect x="{i*bw+2:.1f}" y="{h-bh:.1f}" width="{bw-4:.1f}" height="{bh:.1f}" rx="2" fill="{color}"/>')
        out.append(f'<text x="{i*bw+bw/2:.1f}" y="{h+13}" class="axis" text-anchor="middle">{labels[i]}</text>')
    out.append("</svg>")
    return "".join(out)


def dex_grid():
    cells = []
    for n in range(1, 252):
        name = words[n - 1]
        if n in caught:
            cls, t = "c", f'#{n} {name} — first caught by {caught[n]["by"]}'
        elif n in seen:
            cls, t = "s", f"#{n} {name} — seen"
        else:
            cls, t = "u", f"#{n} {name} — never seen"
        src = {"c": "mon", "s": "grey", "u": "sil"}[cls]
        cells.append(f'<div class="dc {cls} t{(tiers[n] or "").replace("+", "p")}"><img src="img/{src}/{n}.png" alt=""></div>')
    return "".join(cells)


def card(i, p):
    party = "".join(f'<div class="cm">{mon(m["n"], title=m["name"])}<span>{m["lv"]}</span></div>' for m in p["party"]) or '<div class="empty">no party left</div>'
    a = award.get(p["name"])
    aw = f'<div class="award"><b>{E(a[0])}</b> {E(a[1])}</div>' if a else '<div class="award none"></div>'
    size = 10.5 if len(p["name"]) <= 15 else 9.5 if len(p["name"]) <= 19 else 8.5
    return f'''<div class="card">
      <div class="ch"><span class="rank">#{i+1}</span>{av(p["name"], "mid")}<div><div class="cn" style="font-size:{size}pt">{un(p["name"])}{medals(p, 15)}</div><div class="sub">{E(p["display"])}</div></div><div class="cs">{fmt(points(p))}<small>points · Trainer Score {p["score"]}</small></div></div>
      <div class="meta">{ttl(p, own=True)}{gm(p["game"])}</div>
      {aw}
      <div class="cparty">{party}</div>
      <div class="cstats">
        <div><b>{p["playTime"]}</b><small>played</small></div>
        <div><b>{len(p["badgeNames"])}</b><small>badges</small></div>
        <div><b>{p["caught"]}</b><small>caught</small></div>
        <div><b>{p["ach"]}</b><small>achievements</small></div>
        <div><b>{bo.get(p["name"],0)}</b><small>blackouts</small></div>
        <div><b>{p["days"]}</b><small>days</small></div>
      </div>
      {badges_img(p)}
    </div>'''


# Each achievement's picture: a species number, or a file (kb/ = badges, foe/ and cls/ = trainers, items/ = the site's).
ICON = {
    "new-bark-beginnings": 155, "zephyr-badge": "kb/j0", "hive-badge": "kb/j1", "plain-badge": "kb/j2", "fog-badge": "kb/j3",
    "mineral-badge": "kb/j4", "storm-badge": "kb/j5", "glacier-badge": "kb/j6", "rising-badge": "kb/j7", "rocket-bust": 110,
    "champion-of-johto": "foe/Lance", "back-to-kanto": "kb/k7", "the-silent-summit": "cls/red", "aaaa-plus": "cls/red",
    "aaaa-plus-all": "cls/red", "aaaa-plus-plus": "cls/red", "mystery-egg": 175, "odd-tree": 185, "wake-up": 143, "power-restored": 101,
    "ten-time-champion": "cls/champion", "field-researcher": 16, "dex-holder": 137, "rookie": 19, "eevee-family": 133,
    "baby-boom": 172, "tyrogue-trio": 237, "grand-collector": 151, "gotta-catch-em-all": 251, "tin-tower-guardian": 250,
    "whirl-islands-guardian": 249, "thunder-chaser": 243, "fire-chaser": 244, "north-wind": 245, "three-beasts": 244,
    "shining-legend": 245, "level-up": 148, "centurion": 149, "full-house": 248, "solo-run": 157, "rattata-rules": 20,
    "growing-up": 11, "first-evolution": 12, "best-friends": 242, "perfect-specimen": 132, "silphs-finest": 233,
    "self-control": "foe/Lance", "wingspan": 250, "full-kit": 83, "stone-collector": "items/fire-stone", "on-two-wheels": 84,
    "angler": 129, "tm-hoarder": 235, "moms-savings": "items/amulet-coin", "kurts-collection": "items/great-ball",
    "millionaire": "items/nugget", "unown-scholar": 201, "red-gyarados": 130, "lucky-star": 173, "breeder": 253,
    "odd-one": 253, "tower-climber": "cls/ace-trainer", "card-collector": 163, "high-roller": 52, "johto-friends": 160,
    "phone-pal": "cls/youngster", "first-hatch": 253, "ruins-explorer": 201, "puzzle-master": 141, "friday-lapras": 131,
    "karate-king": 236, "week-of-siblings": 241, "dragons-blessing": 147, "pokerus": 88, "untouchable": 227,
    "speedrunner": 135, "low-level": 10, "mono-type": 134, "lean-team": 106, "lone-wolf": 229, "plugged-in": 81,
    "first-trade": 61, "trade-evolution": 94, "cross-version": 199, "link-champion": 68, "social-butterfly": 12,
    "wonder-sent": 225, "wonder-received": 251, "raised-by-a-friend": 65, "trader": 212, "colosseum-regular": 214,
}
ACH_ID = {a["name"]: a["id"] for a in json.load(open("ach.json"))["achievements"]}


def ach_img(name):
    """An achievement's picture; one added later without an entry above gets a Poké Ball."""
    i = ICON.get(ACH_ID.get(name), "items/poke-ball")
    src = f"img/mon/{i}.png" if isinstance(i, int) else f"{ASSETS}/{i}.png" if i.startswith("items/") else f"img/{i}.png"
    return f'<img class="{"inv" if name and ACH_ID.get(name, "").startswith("aaaa-plus") else ""}" src="{src}" alt="">'


def best_page(number):
    """The page before the goodbye: whoever is #1 when the report is made (P is in scoreboard order)."""
    p, second = P[0], P[1]
    lead = points(p) - points(second)
    margin = f"{fmt(lead)} ahead of {un(second['name'])}" if lead else f"level with {un(second['name'])}, ahead on Trainer Score"
    team = "".join(f'''<div class="bm"><div>{mon(m["n"])}<span class="pix">Lv {m["lv"]}</span></div><div><b>{E(m["nick"] or m["name"])}{" ✦" if m["shiny"] else ""}</b>
      <small>{E(m["name"])}{" · " + E(m["item"]) if m["item"] else ""}</small><ul>{"".join(f"<li>{E(x)}</li>" for x in m["moves"])}</ul></div></div>''' for m in p["party"])
    reign = dict(S["reignTotals"]).get(p["name"], 0)
    tiles = [(p["playTime"], "played"), (p["days"], "days played"), (f"{reign:.0f}h", "at #1"), (p["caught"], "species caught"),
             (e4wins.get(p["name"], 0), "Elite Four wins"), (redwins.get(p["name"], 0), "wins over AAAA"),
             (p["ach"], "achievements"), (bo.get(p["name"], 0), "blackouts")]
    rare = "".join(f'<div class="ach">{ach_img(n)}<b>{E(n)}</b><span>{pts} pts</span><em>{E(DESC.get(n, ""))}</em><small><i>{"Nobody else has it" if c == 1 else f"{c} Pibs have it"}</i></small></div>'
                   for n, pts, c in p["rarest"])
    dates = "".join(f'<tr><td>{E(l)}</td><td class="num">{day(at)}</td></tr>' for at, l in p["dates"])
    return f'''<section class="page best"><h2>The best Pib</h2>
    <div class="hero">{av(p["name"], "big")}<div class="hn"><div class="pname">{un(p["name"])}{medals(p, 26)}</div>
      <div class="ptrainer">{E(p["display"])} {gm(p["game"])}</div><div class="htl">{ttl(p, own=True)}</div>{badges_img(p)}</div>
      <div class="hp">{place_medal(1)}<div><b class="pix">{fmt(points(p))}</b><small>points, {margin}</small></div></div></div>
    <div class="btiles">{"".join(f"<div><b>{v}</b><small>{l}</small></div>" for v, l in tiles)}</div>
    {f'<h3>The team</h3><div class="bteam">{team}</div>' if team else ""}
    <div class="cols"><div><h3>Where the points came from</h3>{bars([(k, n) for k, n in sorted(point_parts(p).items(), key=lambda x: -x[1]) if n], cls="gold")}
      <h3>The run</h3><table class="std">{dates}</table></div>
      <div><h3>Rarest achievements</h3>{rare}</div></div>
    <div class="foot"><span>PPPPv2 · End of Life Report</span><span>{number}</span></div></section>'''


cards = [card(i, p) for i, p in enumerate(P) if p["score"] >= 50]
also = [p for p in P if 0 < p["points"] and p["score"] < 50]
pages_cards = [cards[i:i + 6] for i in range(0, len(cards), 6)]

hourly = S["eventsByHour"]
days = [d for d in S["eventsByDay"] if d[0] >= START.strftime("%m-%d")]
active = list(S["active"].items())

champ_rows = "".join(
    f'<tr><td>{day(at)}</td><td><div class="who">{av(n)}<b>{un(n)}</b></div></td><td class="num">{e4wins.get(n,1)}</td><td class="num">{redwins.get(n,"—")}</td><td class="num">{pluswins.get(n,"—")}</td><td class="num">{len(ppwins.get(n, [])) or "—"}</td></tr>'
    for n, at, _ in S["halloffame"])

DESC = {a["name"]: a["description"] for a in json.load(open("ach.json"))["achievements"] if a["name"]}
# Mt. Silver's trainer is AAAA (v1's player) in this report, whatever the catalogue calls him (not the Red Gyarados).
DESC = {n: aaaa(d) for n, d in DESC.items()}
rarest = "".join(f'''<div class="ach">{ach_img(n)}<b>{E(n)}</b><span>{pts} pts</span><em>{E(DESC.get(n, ""))}</em>
  <small>{", ".join(un(w) for w in who)}<i>{c / len(P) * 100:.0f}% of Pibs</i></small></div>''' for n, pts, c, who in S["achievements"]["rarest"][:6])
CATALOGUE = {a["id"]: a for a in json.load(open("ach.json"))["achievements"]}
never = sorted((CATALOGUE[a] for a in S["achievements"]["never"]), key=lambda a: -a["points"])


def ball(rarity):
    """A tier's ball, as on the site (RarityBall.svelte): Poké, Great, Ultra, Master, GS."""
    top, bottom, mark = {
        "common": ("#e3350d", "#f4f4f4", ""),
        "uncommon": ("#3a6fd8", "#f4f4f4", '<path d="M7 6.5q3 3 3 8M25 6.5q-3 3-3 8" stroke="#e3350d" stroke-width="2.6" fill="none"/>'),
        "rare": ("#2b2b2b", "#f4f4f4", '<path d="M6 7h5v7H8zM26 7h-5v7h3z" fill="#f2c94c"/>'),
        "epic": ("#7a3fb5", "#f4f4f4", '<circle cx="8.5" cy="9.5" r="2.4" fill="#e87bb8"/><circle cx="23.5" cy="9.5" r="2.4" fill="#e87bb8"/><path d="M12.5 11V5.5l3.5 3.5 3.5-3.5V11" stroke="#fff" stroke-width="1.6" fill="none" stroke-linejoin="round"/>'),
        "legendary": ("#e2b23a", "#c4c9cf", '<text x="16" y="12" text-anchor="middle" font-size="7" font-weight="700" font-family="sans-serif" fill="#5a4300">GS</text>'),
    }[rarity]
    return f'''<svg class="ball" viewBox="0 0 32 32"><path d="M2 16a14 14 0 0 1 28 0z" fill="{top}"/><path d="M2 16a14 14 0 0 0 28 0z" fill="{bottom}"/>{mark}
      <path d="M2 16h28" stroke="#1d1f1c" stroke-width="2.4"/><circle cx="16" cy="16" r="14" fill="none" stroke="#1d1f1c" stroke-width="2"/><circle cx="16" cy="16" r="4.2" fill="{bottom}" stroke="#1d1f1c" stroke-width="2"/></svg>'''


def never_cards(secret):
    """The achievements nobody earned: the open ones, or the secret ones (hidden until earned) and what they were."""
    return "".join(f'''<div class="nv r-{a["rarity"]}">{ach_img(a["name"])}<div><b>{E(a["name"])}</b><p>{E(aaaa(a["description"]))}</p>
      <span>{a["rarity"].capitalize()} · {a["points"]} pts</span></div>{ball(a["rarity"])}</div>''' for a in never if bool(a["hidden"]) == secret)


secrets, opens = never_cards(True), never_cards(False)
never_page = f'''<section class="page">
  <h2>Nobody ever got</h2>
  <p class="lead">{f"{len(never)} of the {len(CATALOGUE)} achievements were never earned by any Pib." if never else f"Nothing: all {len(CATALOGUE)} achievements were earned by somebody."}</p>
  {f'<h3>In plain sight</h3><div class="nvs">{opens}</div>' if opens else ""}
  {f'<h3>The secret ones</h3><p class="sub" style="margin-bottom:3mm">Hidden until somebody earned them. Nobody did, so here is what they were.</p><div class="nvs">{secrets}</div>' if secrets else ""}
  <div class="foot"><span>PPPPv2 · End of Life Report</span><span>6</span></div>
</section>'''

places = S["blackouts"]["places"]
foe0, nfoe0 = S["blackouts"]["foes"][0]
foe0 = "Whitney's Miltank" if foe0 == "Leader Whitney" else aaaa(foe0)


def room(m):
    return m.replace("_", " ").title().replace("Lances", "Lance's")

best_notes = "".join(f'<div class="note"><q>{E(t)}</q><small>{un(u)} · {E(m.replace("_"," ").title())} · {g} 👍</small></div>' for t, u, m, g in notes["best"][:5])

IT = ASSETS + "/items/"
big = [
    (fmt(len([p for p in P])), "Pibs signed in", "img/cls/ace-trainer.png"),
    (fmt(len(played)), "actually played", "img/mon/25.png"),
    (fmt(round(hours)), "hours played", "img/mon/143.png"),
    (fmt(S["eventTypes"]["CAUGHT"]), "Pokémon caught", IT + "poke-ball.png"),
    (fmt(sum(len(p["badgeNames"]) for p in P)), "badges earned", "img/kb/k7.png"),
    (str(len(champions)), "Champions", "img/cls/champion.png"),
    (str(sum(redwins.values())), "wins over AAAA", "img/cls/red.png"),
    (str(S["blackouts"]["total"]), "blackouts", "img/mon/241.png"),
]

plus_total = sum(pluswins.values())
plus_best = max(pluswins, key=pluswins.get) if pluswins else None
plus_line = (f"<b>{plus_total} {'win' if plus_total == 1 else 'wins'} by {len(pluswins)} {'Pib' if len(pluswins) == 1 else 'Pibs'}</b><small>the reloaded AAAA on Mt. Silver, Lv 100 and all shiny. Each win paid out a Pokémon no Pib had caught; {un(plus_best)} claimed {min(pluswins[plus_best], len(REWARDS))} of {len(REWARDS)}.</small>"
             if pluswins else "<b>Undefeated</b><small>the reloaded AAAA waited on Mt. Silver, Lv 100 and all shiny, from 21 December. No Pib ever beat him.</small>")
plus_box = f'''<div class="callout"><img src="img/red.png" alt="" style="filter:invert(1)"><div><div class="pix" style="font-size:12pt">AAAA+</div>{plus_line}</div></div>'''
pp_line = ("<b>" + ", ".join(f"{un(n)} ×{len(w)}" for n, w in sorted(ppwins.items(), key=lambda x: x[1][0])) + f"</b> {medal('glitch', 16)}<small>the glitched AAAA, Lv 121, who only shows up after 11 wins over AAAA+. {un(min(ppwins, key=lambda n: ppwins[n][0]))} got there first, on {day(min(w[0] for w in ppwins.values()))}.</small>"
           if ppwins else "<b>Undefeated</b><small>the glitched AAAA, Lv 121, who only shows up after 11 wins over AAAA+. No Pib ever beat him.</small>")
pp_box = f'''<div class="callout"><img src="img/red.png" alt="" style="filter:invert(1) hue-rotate(90deg)"><div><div class="pix" style="font-size:12pt">AAAA++</div>{pp_line}</div></div>'''
lone_box = f'''<div class="callout"><img src="img/red.png" alt=""><div><div class="pix" style="font-size:12pt">Lone Wolf</div><b>{", ".join(un(n) for n in lone)} {medal("red", 16)}</b><small>beat AAAA on Mt. Silver with one Pokémon in the party.{" Only one Pib ever unlocked it." if len(lone) == 1 else ""}</small></div></div>''' if lone else ""

html_out = f'''<!doctype html><html><head><meta charset="utf-8"><title>PPPPv2 · End of Life Report</title>
<link href="https://fonts.googleapis.com/css2?family=Press+Start+2P&family=Silkscreen&family=Inter:wght@400;500;600;700;800&display=swap" rel="stylesheet">
<style>
@page {{ size: A4; margin: 0 }}
:root {{ --bg:#11161a; --panel:#1a2228; --sunk:#141b20; --line:#2c3840; --line2:#3a4851; --ink:#edebe3; --mute:#a3ada8;
  --gold:#f2c14e; --blue:#6ea3ff; --red:#e76f51; --violet:#b07ce8; --green:#3fae4a; --grass:#9bbc0f;
  --c-gold:#d2aa2e; --c-silver:#b9c1c9; --c-crystal:#7ccbe0; }}
* {{ box-sizing:border-box; margin:0; padding:0 }}
body {{ font: 10pt/1.4 Inter, system-ui, sans-serif; color: var(--ink); background: var(--bg); -webkit-print-color-adjust: exact; print-color-adjust: exact }}
.page {{ width:210mm; height:297mm; background: var(--bg); position:relative; overflow:hidden; page-break-after: always; padding: 16mm 15mm 14mm }}
.page:last-child {{ page-break-after: auto }}
h1,h2,.pix {{ font-family: "Press Start 2P", monospace; font-weight:400 }}
h2 {{ font-size: 13pt; margin-bottom: 4mm; color: var(--gold) }}
h3 {{ font-size: 8pt; text-transform: uppercase; letter-spacing: 1.2px; color: var(--mute); margin: 5mm 0 2.5mm; font-weight:700 }}
.lead {{ color: var(--mute); margin-bottom: 5mm; max-width: 155mm }}
.foot {{ position:absolute; bottom: 7mm; left:15mm; right:15mm; display:flex; justify-content:space-between; font-size:7pt; color: var(--mute); border-top:1px solid var(--line); padding-top:2mm }}
.foot span:first-child {{ font-family: "Press Start 2P", monospace; font-size: 5.5pt; color: var(--gold) }}
img.mon {{ image-rendering: pixelated; width: 28px; height: 28px }}
img.mon.tiny {{ width: 13px; height: 13px }}
.av {{ width: 7mm; height: 7mm; border-radius: 50%; object-fit: cover; border: 1.5px solid var(--line2); flex: none; background: var(--sunk) }}
.av.mid {{ width: 10mm; height: 10mm }}
.av.big {{ width: 14mm; height: 14mm; border: 2px solid var(--gold); display:block; margin: 0 auto 1.5mm }}
.av.ini {{ display:inline-flex; align-items:center; justify-content:center; color:#fff; font-weight:800; font-size: 9pt }}
.av.big.ini {{ display:flex; font-size: 20pt }}
.who {{ display:flex; align-items:center; gap: 2mm }}
table.std td:nth-child(2) {{ white-space: normal }}
table.std .sub {{ font-size: 7pt }}
table.std .owspr {{ width: 24px; height: 24px; image-rendering: pixelated; margin-right: 1.2mm }}
.tpic {{ width: 16px; height: 16px }}
.hof table.std th.num {{ text-align: right }}
.hof table.std td {{ padding-top: 0.8mm; padding-bottom: 0.8mm }}
.summit {{ display: grid; grid-auto-flow: column; grid-auto-columns: 1fr; gap: 3mm; margin: 4mm 0 2mm }}
.summit .callout {{ padding: 3mm; gap: 2mm; align-items: flex-start }}
.summit .callout img {{ width: 9mm; height: auto }} .summit .callout b {{ font-size: 8pt }} .summit .callout small {{ font-size: 7pt }}
table.std .medals svg {{ width: 8px; height: 12px }}
.num {{ text-align:right; font-variant-numeric: tabular-nums }}
.sub {{ font-size: 7.5pt; color: var(--mute) }}
.game {{ display:inline-block; font-size: 6.5pt; font-weight: 700; letter-spacing: .6px; text-transform: uppercase; padding: .3mm 1.6mm; border-radius: 1.2mm; border: 1px solid; vertical-align: 1px }}
.game.Crystal {{ color: var(--c-crystal); background: rgba(124,203,224,.12) }}
.game.Gold {{ color: var(--c-gold); background: rgba(210,170,46,.14) }}
.game.Silver {{ color: var(--c-silver); background: rgba(185,193,201,.12) }}
.cols {{ display:grid; grid-template-columns: minmax(0,1fr) minmax(0,1fr); gap: 8mm }}
.panel {{ background: var(--panel); border:1px solid var(--line); border-radius: 3mm; padding: 4mm 5mm }}

/* cover */
.cover {{ background: radial-gradient(85% 55% at 50% 40%, #1f2a32 0%, var(--bg) 70%); padding: 14mm 15mm; text-align:center }}
.cover .top {{ display:flex; justify-content:space-between; align-items:center }}
.cover .logo {{ width: 44mm }}
.cover .tag {{ font: 6.5pt "Press Start 2P", monospace; color: var(--gold); border: 1px solid var(--gold); padding: 2mm 3mm; border-radius: 1.5mm }}
.cover h1 {{ font-size: 27pt; line-height: 1.35; margin: 24mm 0 5mm; color: var(--ink) }}
.cover h1 span {{ color: var(--gold) }}
.cover .dates {{ font-size: 11pt; color: var(--mute); margin-bottom: 15mm }}
.cover .stars {{ display:flex; justify-content:center; gap: 5mm; margin-bottom: 15mm }}
.cover .star {{ width: 52mm }}
.cover .star img {{ width: 52mm; height: 52mm; border-radius: 3mm; border: 2px solid; display:block; object-fit: cover }}
.cover .star b {{ display:block; font: 7pt "Press Start 2P", monospace; margin-top: 3mm }}
.cover .star small {{ color: var(--mute); font-size: 8pt }}
.cover .star.Gold img {{ border-color: var(--c-gold) }} .cover .star.Gold b {{ color: var(--c-gold) }}
.cover .star.Silver img {{ border-color: var(--c-silver) }} .cover .star.Silver b {{ color: var(--c-silver) }}
.cover .star.Crystal img {{ border-color: var(--c-crystal) }} .cover .star.Crystal b {{ color: var(--c-crystal) }}
.cover .cast {{ display:flex; justify-content:center; margin-bottom: 2mm }}
.cover .cast .av {{ width: 10.5mm; height: 10.5mm; margin-left: -2mm; border: 2px solid var(--bg) }}
.cover .cast .av.champ {{ border-color: var(--gold) }}
.cover .castcap {{ font-size: 7.5pt; color: var(--mute); margin-bottom: 12mm }}
.cover .grid {{ display:grid; grid-template-columns: repeat(4, 1fr); background: var(--panel); border: 1px solid var(--line); border-radius: 3mm }}
.cover .stat {{ padding: 4mm 2mm; border-right: 1px solid var(--line) }}
.cover .stat:nth-child(4n) {{ border-right: 0 }}
.cover .stat:nth-child(-n+4) {{ border-bottom: 1px solid var(--line) }}
.cover .stat b {{ display:block; font: 14pt "Press Start 2P", monospace; color: var(--gold); margin-bottom: 2mm }}
.cover .stat span {{ color: var(--mute); font-size: 8pt }}
.cover .epitaph {{ position:absolute; bottom: 10mm; left:15mm; right:15mm; color: var(--mute); font-size: 9pt; font-style: italic }}

/* podium */
.podium {{ display:flex; align-items:flex-end; justify-content:center; gap: 4mm; margin: 2mm 0 6mm }}
.pod {{ width: 56mm; text-align:center }}
.pod .party {{ display:flex; flex-wrap:wrap; justify-content:center; gap: 1px; margin: 2mm 0 2.5mm; min-height: 28px }}
.pname {{ font-weight: 800; font-size: 11pt }}
.ptrainer {{ font-size: 7.5pt; color: var(--mute); margin-top: .5mm }}
.step {{ border-radius: 3mm 3mm 0 0; padding: 3mm 2mm; display:flex; flex-direction:column; align-items:center; border: 1px solid; border-bottom: 0 }}
.step .place {{ font: 14pt "Press Start 2P", monospace; margin-bottom: 1.5mm }}
.step b {{ font-size: 15pt; color: var(--ink) }}
.step small {{ color: var(--mute); font-size: 7.5pt }}
.step {{ padding: 2mm 2mm }}
.pod1 .step {{ background: linear-gradient(rgba(242,193,78,.28), rgba(242,193,78,.06)); border-color: var(--gold); color: var(--gold); height: 28mm }}
.pod2 .step {{ background: linear-gradient(rgba(185,193,201,.24), rgba(185,193,201,.05)); border-color: var(--c-silver); color: var(--c-silver); height: 22mm }}
.pod3 .step {{ background: linear-gradient(rgba(214,138,84,.26), rgba(214,138,84,.05)); border-color: #d68a54; color: #d68a54; height: 19mm }}
table.std {{ width:100%; border-collapse: collapse; font-size: 8pt }}
table.std th {{ text-align:left; font-size: 6.5pt; text-transform: uppercase; letter-spacing: .8px; color: var(--mute); padding: 1.5mm .8mm; border-bottom: 1.5px solid var(--gold) }}
table.std td {{ white-space: nowrap; padding: 1mm .8mm; border-bottom: 1px solid var(--line); vertical-align: middle }}
td.rk {{ font: 8pt "Press Start 2P", monospace; color: var(--gold) }}
td.pty {{ white-space: nowrap }}
.grade {{ display:inline-block; font-weight:800; font-size:7pt; padding: .3mm 1.2mm; border-radius: 1mm; margin-left: 1mm; background: var(--sunk); color: var(--mute); border: 1px solid var(--line) }}
.gB {{ color: var(--gold); border-color: rgba(242,193,78,.5) }} .gC {{ color: var(--blue); border-color: rgba(110,163,255,.5) }} .gD {{ color: var(--violet); border-color: rgba(176,124,232,.5) }}
.badges {{ display:inline-flex; gap: 1px; margin-right: 1.5mm }}
.b {{ width: 5px; height: 9px; border-radius: 1px; background: var(--line); display:inline-block }}
.b.on {{ background: var(--gold) }} .b.k.on {{ background: var(--red) }}

/* charts */
svg.chart {{ width:100%; display:block }}
svg .grid {{ stroke: var(--line); stroke-width: 1 }}
svg .axis {{ font: 7px Inter; fill: var(--mute) }}
svg .lbl {{ font: 600 8.5px Inter; fill: var(--ink) }}
.bar {{ display:grid; grid-template-columns: 36mm 1fr 13mm; align-items:center; gap: 2mm; margin: 1.3mm 0; font-size: 8.5pt }}
.bar .bl {{ overflow:hidden; text-overflow: ellipsis; white-space: nowrap; display:flex; align-items:center; gap: 1.5mm }}
.bar .bi {{ width: 18px; height: 18px; image-rendering: pixelated; flex: none }}
.bar .bi.tr {{ border-radius: 1mm; background: #e8efe9 }}
.konami {{ margin-top: 6mm; display:flex; align-items:center; gap: 5mm; background: var(--panel); border: 1px solid var(--line); border-left: 3px solid var(--violet); border-radius: 3mm; padding: 4mm 5mm }}
.konami .face {{ width: 20mm; height: 20mm; border-radius: 50%; border: 2px solid var(--gold); object-fit: cover; flex: none }}
.konami .pix {{ font-size: 18pt; color: var(--gold) }}
.konami .code {{ font: 8pt "Press Start 2P", monospace; color: var(--violet); margin: 1.5mm 0 }}
.konami small {{ color: var(--mute) }}
.konami .arr {{ font: 800 11pt Inter, sans-serif; letter-spacing: 1px; margin-right: 2mm }}
.konami img.mon {{ width: 56px; height: 56px; margin-left: auto }}
.bar .bt {{ height: 3.2mm; background: var(--sunk); border: 1px solid var(--line); border-radius: 2mm; overflow:hidden }}
.bar .bt i {{ display:block; height:100%; background: var(--blue) }}
.bar.gold .bt i {{ background: var(--gold) }} .bar.red .bt i {{ background: var(--red) }} .bar.violet .bt i {{ background: var(--violet) }}
.bar .bv {{ text-align:right; font-weight:700; font-variant-numeric: tabular-nums }}
.callout {{ background: var(--panel); border: 1px solid var(--line); border-left: 3px solid var(--gold); border-radius: 3mm; padding: 4mm 5mm; display:flex; gap: 5mm; align-items:center }}
.callout .pix {{ font-size: 18pt; color: var(--gold); margin-bottom: 1mm }}
.callout small {{ display:block; color: var(--mute) }}
.callout img {{ width: 60px; height: 60px; image-rendering: pixelated }}
.callout.red {{ border-left-color: var(--red) }} .callout.red .pix {{ color: var(--red) }}

/* dex */
.dex {{ display:grid; grid-template-columns: repeat(18, 1fr); gap: 1mm; margin-bottom: 4mm }}
.dc {{ aspect-ratio: 1; border-radius: 1.5mm; display:flex; align-items:center; justify-content:center; background: var(--sunk); border: 1px solid var(--line) }}
.dc img {{ width: 100%; height: 100%; image-rendering: pixelated }}
.dc.c {{ background: var(--panel); border-color: var(--line2) }}
.dc.c.tE {{ border-color: rgba(76,175,80,.7) }} .dc.c.tD {{ border-color: rgba(61,139,253,.7) }} .dc.c.tC {{ border-color: rgba(155,93,229,.75) }}
.dc.c.tB, .dc.c.tA, .dc.c.tS, .dc.c.tSp, .dc.c.tM {{ border: 1.5px solid transparent; background-origin: border-box; background-clip: padding-box, border-box }}
.dc.c.tB {{ background-image: linear-gradient(var(--panel),var(--panel)), linear-gradient(135deg, #8a959e, #eef2f5 45%, #a7b1b9 60%, #e3e8ec) }}
.dc.c.tA {{ background-image: linear-gradient(var(--panel),var(--panel)), linear-gradient(135deg, #b8860b, #f7d774 45%, #d9a520 60%, #fff0b3) }}
.dc.c.tS {{ background-image: linear-gradient(var(--panel),var(--panel)), linear-gradient(135deg, #9e1c12, #e0452a 30%, #f7a531 55%, #ffe08a 75%, #c8281e) }}
.dc.c.tSp {{ background-image: linear-gradient(#1d1029,#1d1029), linear-gradient(135deg, #3a0f5c, #9d4edd 25%, #ffd166 45%, #fff6d5 50%, #ffd166 55%, #9d4edd 75%, #3a0f5c) }}
.dc.c.tM {{ background-image: linear-gradient(var(--panel),var(--panel)), linear-gradient(135deg, #ff6fb5, #ffd36f, #7dffb0, #6fd8ff, #b58cff) }}
.legend {{ display:flex; flex-wrap: wrap; gap: 2mm 4mm; font-size: 7.5pt; color: var(--mute); margin: -2mm 0 4mm }}
.legend i {{ display:inline-block; width: 3mm; height: 3mm; border-radius: .8mm; margin-right: 1mm; vertical-align: -.5mm; border: 1.5px solid }}
.kpis {{ display:grid; grid-template-columns: repeat(4,1fr); gap: 3mm; margin-bottom: 4mm }}
.kpi {{ background: var(--panel); border:1px solid var(--line); border-radius: 3mm; padding: 3mm 3mm; display:flex; align-items:center; gap: 2.5mm }}
.kpi img {{ width: 11mm; height: 11mm; image-rendering: pixelated; object-fit: contain; flex: none }}
.kpi img[src*="sil/"] {{ background: var(--sunk); border-radius: 2mm }}
.kpi b {{ display:block; font: 12pt "Press Start 2P", monospace; color: var(--gold); margin-bottom: 1.5mm }}
.kpi small {{ color: var(--mute); font-size: 7.5pt }}
.monrow {{ display:flex; flex-wrap:wrap; gap: 2mm }}
.monrow div {{ text-align:center; font-size: 7pt; color: var(--mute); width: 15mm }}
.monrow img {{ width: 40px; height: 40px }}

/* misc */
.ach {{ display:grid; grid-template-columns: 12mm 1fr auto; column-gap: 3mm; border-bottom: 1px solid var(--line); padding: 1.5mm 0 }}
.ach img {{ grid-row: 1/4; width: 12mm; height: 12mm; align-self: center; object-fit: contain; image-rendering: pixelated }}
.ach img.inv, .nv img.inv {{ filter: invert(1) }}
.nvs {{ display:grid; grid-template-columns: repeat(2, minmax(0,1fr)); gap: 3mm; margin-bottom: 6mm }}
.nv {{ --r: #8fa39a; display:flex; gap: 4mm; align-items:center; background: var(--panel); border: 1.5px solid var(--r); border-radius: 3mm; padding: 3mm 4mm }}
.nv.r-uncommon {{ --r: #5cbf63 }} .nv.r-rare {{ --r: #5b9bf0 }} .nv.r-epic {{ --r: #b07ce8 }} .nv.r-legendary {{ --r: #f2b53c }}
.nv img {{ width: 16mm; height: 16mm; flex:none; object-fit: contain; image-rendering: pixelated }}
.nv p {{ margin: .5mm 0 1mm; color: var(--mute); font-size: 8pt; line-height: 1.35 }}
.nv span {{ color: var(--r); font-weight: 700; font-size: 7.5pt }}
.nv .ball {{ width: 8mm; height: 8mm; flex:none; margin-left:auto }}
.ach span {{ font-weight:700; color: var(--gold) }}
.ach em {{ grid-column: 2/4; font-style: normal; color: var(--mute); font-size: 8pt; margin: .3mm 0 .6mm }}
.ach small {{ grid-column: 2/4; display:flex; justify-content: space-between; font-size: 7.5pt }}
.ach small i {{ font-style: normal; color: var(--mute) }}
.note {{ margin: 0 0 2.5mm }}
.note q {{ font-weight: 600; font-style: italic }}
.note small {{ display:block; color: var(--mute); font-size: 7.5pt }}

/* cards */
.cards {{ display:grid; grid-template-columns: minmax(0,1fr) minmax(0,1fr); gap: 5mm }}
.card {{ background: var(--panel); border:1px solid var(--line); border-radius: 3mm; padding: 3mm 4mm; display:flex; flex-direction:column; gap: 2.2mm; height: 76mm }}
.card > .bdg {{ margin-top:auto; justify-content: center }}
.ch {{ display:grid; grid-template-columns: auto auto 1fr auto; gap: 3mm; align-items:center }}
.rank {{ font: 9pt "Press Start 2P", monospace; color: var(--gold) }}
.cn {{ font-weight: 800; white-space: nowrap; display:flex; align-items:center }}
.ch > div {{ min-width: 0 }}
.ch .sub {{ line-height: 1.25 }}
.cs {{ font: 10pt "Press Start 2P", monospace; color: var(--ink); text-align:right }}
.cs small {{ white-space: nowrap; display:block; font: 6.5pt Inter; color: var(--mute); margin-top: 1mm }}
.award {{ background: rgba(242,193,78,.1); border-left: 3px solid var(--gold); padding: 1.5mm 2.5mm; font-size: 8pt; border-radius: 0 2mm 2mm 0 }}
.award b {{ color: var(--gold) }}
.cparty {{ display:grid; grid-template-columns: repeat(6, 1fr); min-height: 52px; align-items:end; justify-items:center }}
.cm {{ text-align:center }}
.cm img.mon {{ width: 40px; height: 40px }}
.cm span {{ display:block; font-size: 6.5pt; color: var(--mute); margin-top: -1mm }}
.empty {{ color: var(--mute); font-size: 8pt; font-style: italic; align-self:center }}
.cstats {{ display:grid; grid-template-columns: repeat(6,1fr); gap: 1mm; text-align:center; border-top: 1px solid var(--line); padding-top: 1.5mm }}
.cstats b {{ display:block; font-size: 9.5pt }}
.cstats small {{ font-size: 6.5pt; color: var(--mute) }}
.chipsx {{ display:flex; gap: 2mm; align-items:center; flex-wrap:wrap; margin-top:auto }}
.chip {{ font-size: 7pt; font-weight: 700; padding: .4mm 2mm; border-radius: 3mm; border: 1px solid }}
.chip.gold {{ color: var(--gold); background: rgba(242,193,78,.1) }} .chip.red {{ color: var(--red); background: rgba(231,111,81,.1) }}
.also {{ font-size: 8.5pt; color: var(--mute); margin-top: 5mm }}

/* closing */
.closing {{ background: radial-gradient(80% 50% at 50% 45%, #1f2a32 0%, var(--bg) 70%); display:flex; flex-direction:column; justify-content:center; align-items:center; text-align:center }}
.closing .trio {{ display:flex; gap: 4mm }}
.closing .trio img.mon {{ width: 110px; height: 110px }}
.closing h1 {{ font-size: 20pt; line-height: 1.5; color: var(--gold); margin: 8mm 0 }}
.closing .tally {{ display:flex; gap: 10mm; margin: 2mm 0 0 }}
.closing .tally b {{ display:block; font: 16pt "Press Start 2P", monospace; color: var(--ink); margin-bottom: 2.5mm }}
.closing .tally span {{ font-size: 9pt; color: var(--mute) }}
.closing .sig {{ margin-top: 12mm; font: 9pt "Press Start 2P", monospace; color: var(--ink) }}

/* the best Pib */
.hero {{ display:flex; align-items:center; gap: 6mm; background: linear-gradient(rgba(242,193,78,.2), rgba(242,193,78,.04)); border: 1px solid var(--gold); border-radius: 3mm; padding: 5mm 6mm }}
.hero .av.big {{ width: 27mm; height: 27mm; margin: 0 }}
.hero .hn {{ flex: 1; min-width: 0 }}
.hero .pname {{ font-size: 16pt; line-height: 1.2 }}
.hero .htl {{ font-size: 9pt; margin: 1.5mm 0 2mm }}
.hero .hp {{ text-align:center; display:flex; flex-direction:column; align-items:center; gap: 2mm; max-width: 52mm }}
.hero .hp .pm {{ width: 13mm; height: 19.5mm }}
.hero .hp b {{ display:block; font-size: 17pt; color: var(--gold); font-weight: 400 }}
.hero .hp small {{ display:block; font-size: 7.5pt; color: var(--mute); margin-top: 1.5mm }}
.btiles {{ display:grid; grid-template-columns: repeat(8, 1fr); text-align:center; margin: 4mm 0 0 }}
.btiles div + div {{ border-left: 1px solid var(--line) }}
.btiles b {{ display:block; font-size: 12pt }}
.btiles small {{ font-size: 7pt; color: var(--mute) }}
.bteam {{ display:grid; grid-template-columns: repeat(3, minmax(0,1fr)); gap: 3mm }}
.bm {{ display:flex; gap: 3mm; background: var(--panel); border: 1px solid var(--line); border-radius: 3mm; padding: 2.5mm 3mm }}
.bm > div:first-child {{ text-align:center; flex: none }}
.bm > div:last-child {{ min-width: 0 }}
.bm img.mon {{ width: 56px; height: 56px; display:block; margin-bottom: 1mm }}
.bm .pix {{ font-size: 5.5pt; color: var(--gold) }}
.bm b {{ display:block; font-size: 9pt; line-height: 1.25 }}
.bm small {{ display:block; font-size: 7pt; color: var(--mute); margin-bottom: 1mm }}
.bm ul {{ list-style: none; font-size: 7.5pt; line-height: 1.4 }}

.un {{ font-weight: 700 }}
.medals {{ display:inline-flex; gap: 2px; margin-left: 1.5mm; vertical-align: -2px }}
.medal {{ display:inline-block; vertical-align: middle }}
.gr {{ display:inline-block; font: 6.5pt "Press Start 2P", monospace; padding: .9mm 1.2mm; border-radius: 1mm; line-height: 1; margin-left: 1mm; vertical-align: 1px; border: 1px solid }}
.g-f {{ color:#a9aeab; background: rgba(138,143,140,.14); border-color: rgba(138,143,140,.35) }}
.g-e {{ color:#e98a63; background: rgba(200,103,63,.14); border-color: rgba(200,103,63,.4) }}
.g-d {{ color:#e6b93a; background: rgba(212,160,23,.15); border-color: rgba(212,160,23,.45) }}
.g-c {{ color:#6fcf7a; background: rgba(63,174,74,.14); border-color: rgba(63,174,74,.45) }}
.g-b {{ color:#6ea8ff; background: rgba(47,127,214,.14); border-color: rgba(47,127,214,.45) }}
.g-a {{ color:#b48cf2; background: rgba(139,85,217,.15); border-color: rgba(139,85,217,.5) }}
.g-s {{ color:#1d1f1c; background: linear-gradient(135deg, #f7d774, #e0a923); border-color: rgba(150,105,0,.5) }}
.g-splus {{ color:#1d1f1c; background: linear-gradient(110deg, #f7d774, #fff6d0, #e0a923, #f29bd1, #9bd3f2); border-color: rgba(150,105,0,.6) }}
.ttl {{ display:inline-flex; align-items:center; white-space: nowrap }}
.owspr {{ width: 24px; height: 24px; image-rendering: pixelated; margin-right: 1.2mm }}
.tpic {{ width: 20px; height: 20px; image-rendering: pixelated; margin-right: 1.2mm; border-radius: 1mm; background: #e8efe9 }}
.bdg {{ display:inline-flex; align-items:center; gap: 1px }}
.bdg img {{ width: 15px; height: 15px; image-rendering: pixelated }}
.bdg i {{ width: 2.5mm }}
.bdg.sm img {{ width: 7.5px; height: 7.5px }}
.bdg.sm i {{ width: 1.2mm }}
.meta {{ display:flex; align-items:center; justify-content: space-between; font-size: 8pt; color: var(--mute) }}
.ptitle {{ font-size: 8pt; color: var(--mute); margin-top: 1.5mm; display:flex; justify-content:center }}
.award.none {{ display:none }}
.cover .stat {{ display:flex; align-items:center; gap: 3mm; text-align:left; padding: 3.5mm 4mm }}
.cover .stat img {{ width: 12mm; height: 12mm; image-rendering: pixelated; flex: none; object-fit: contain }}
.cover .stat b {{ font-size: 12pt; margin-bottom: 1.5mm }}
.p3 {{ display:flex; flex-direction:column; align-items:center; gap: 4mm; margin-top: 14mm }}
.p3 > span {{ font: 9pt "Press Start 2P", monospace; color: var(--mute) }}
.p3 .wordmark {{ font: 400 26pt "Silkscreen", monospace; letter-spacing: -.02em; color: var(--ink) }}
.p3 .v {{ color: #e85d3f }}
.p3 .three {{ color: #38b6ff }}  /* PPPPv3's wordmark: --magma, --aqua */
.step .pm {{ width: 11mm; height: 16.5mm; margin: -11.5mm 0 .5mm }}
.pod .party {{ margin-bottom: 9.5mm }}
.pod1 .step {{ height: 27mm }} .pod2 .step {{ height: 22mm }} .pod3 .step {{ height: 19.5mm }}
</style></head><body>

<section class="page cover">
  <div class="top"><img class="logo" src="{ASSETS}/ppppv2-logo.png" alt="PPPPv2"><span class="tag">FINAL SAVE · {end.strftime("%-d %b %Y").upper()}</span></div>
  <h1>End of Life<br><span>Report</span></h1>
  <div class="dates">{start.strftime("%-d %B")} – {end.strftime("%-d %B %Y")} · {ndays} days of Johto</div>
  <div class="stars">{"".join(f'<div class="star {g}"><img src="{ASSETS}/covers/{g.lower()}.jpg" alt=""><b>{g.upper()}</b><small>{S["games"].get(g,0)} Pibs</small></div>' for g in ("Gold","Silver","Crystal"))}</div>
  <div class="cast">{"".join(av(p["name"], "champ" if p["name"] in e4wins else "") for p in played)}</div>
  <div class="castcap">{len(played)} Pibs played · gold rings are Champions of Johto</div>
  <div class="grid">{"".join(f'<div class="stat"><img src="{ic}" alt=""><div><b>{v}</b><span>{E(l)}</span></div></div>' for v, l, ic in big)}</div>
  <div class="epitaph">Every Pib got a Game Boy. This is what they did with it.</div>
</section>

<section class="page">
  <h2>Final standings</h2>
  <p class="lead">Ranked by points, as on the live scoreboard: every badge, catch, sighting, level milestone, Hall of Fame and link battle won, plus achievement points. Trainer Score (0–1000) rates the save itself. As of {end.strftime("%-d %B")}.</p>
  <div class="podium">{podium()}</div>
  <table class="std"><thead><tr><th>#</th><th>Pib</th><th>Game</th><th class="num">Points</th><th class="num">Trainer</th><th>Title</th><th>Badges</th><th>Last party</th></tr></thead><tbody>{table()}</tbody></table>
  <p class="sub" style="margin-top:2mm">Also on the board: {", ".join(un(p["name"]) + f" ({fmt(points(p))} pts)" for p in P if 0 < p["points"] and p["score"] < 50)}.</p>
  <div class="foot"><span>PPPPv2 · End of Life Report</span><span>2</span></div>
</section>

<section class="page">
  <h2>King of the hill</h2>
  <p class="lead">Who sat at #1 on the scoreboard, and for how long. The crown changed hands {len(S["reigns"])-1} times.</p>
  <div class="panel">{reign_svg()}</div>
  <div class="cols" style="margin-top:6mm">
    <div>
      <h3>Total hours at #1</h3>
      {bars([(u, round(h)) for u, h in S["reignTotals"]], unit=" h", cls="gold")}
    </div>
    <div>
      <h3>Longest single reign</h3>
      <div class="callout">{mon(250)}<div><div class="pix">{S["longestReign"]["hours"]:.0f}h</div><b>{un(S["longestReign"]["user"])} {medal("reign", 16)}</b><small>held #1 without a break. {un(P[0]["name"])} wears the crown at shutdown.</small></div></div>
    </div>
  </div>
  <h2 style="margin-top:7mm">Hall of Fame</h2>
  <div class="hof">
    <table class="std"><thead><tr><th>First became Champion</th><th>Pib</th><th class="num">E4 wins</th><th class="num">AAAA</th><th class="num">AAAA+</th><th class="num">AAAA++</th></tr></thead><tbody>{champ_rows}</tbody></table>
    <div class="summit">{plus_box}{pp_box}{lone_box}</div>
      <p class="sub">{sum(e4wins.values())} Elite Four runs in total; {e4best} alone walked the Indigo Plateau {e4wins.get(e4best)} times. AAAA fell {sum(redwins.values())} times, to {len(redwins)} Pibs.</p>
  </div>
  <div class="foot"><span>PPPPv2 · End of Life Report</span><span>3</span></div>
</section>

<section class="page">
  <h2>The group Pokédex</h2>
  <p class="lead">Everything the Pibs caught between them. Frames show the Power Rating tier, as on the site; grey was only seen; shadows were never met.</p>
  <div class="legend"><span><i style="border-color:#9d4edd;background:#1d1029"></i>S+ titans</span><span><i style="border-color:#e0452a"></i>S legends</span><span><i style="border-color:#b58cff"></i>M mythical</span><span><i style="border-color:#f7d774"></i>A</span><span><i style="border-color:#eef2f5"></i>B</span><span><i style="border-color:#9b5de5"></i>C</span><span><i style="border-color:#3d8bfd"></i>D</span><span><i style="border-color:#4caf50"></i>E</span></div>
  <div class="kpis">
    <div class="kpi"><img src="{ASSETS}/items/poke-ball.png" alt=""><div><b>{len(caught)}/251</b><small>species caught by someone</small></div></div>
    <div class="kpi"><img src="img/mon/235.png" alt=""><div><b>{len(seen)}</b><small>species seen</small></div></div>
    <div class="kpi"><img src="{ASSETS}/items/ultra-ball.png" alt=""><div><b>{fmt(S["eventTypes"]["CAUGHT"])}</b><small>catches (new species per Pib)</small></div></div>
    <div class="kpi"><img src="img/sil/151.png" alt=""><div><b>{251-len(seen)}</b><small>never even seen</small></div></div>
  </div>
  <div class="dex">{dex_grid()}</div>
  <div class="cols">
    <div><h3>First to catch it</h3>{bars(S["firstCatchers"][:8], unit="", cls="violet")}</div>
    <div><h3>Caught by the most Pibs</h3><div class="monrow">{"".join(f'<div>{mon(words.index(n)+1)}<br>{E(n)} ×{c}</div>' for n, c in S["mostCaught"][:10])}</div></div>
  </div>
  <div class="foot"><span>PPPPv2 · End of Life Report</span><span>4</span></div>
</section>

<section class="page">
  <h2>Pain</h2>
  <p class="lead">{S["blackouts"]["total"]} blackouts, each one a bloodstain on the map. {foe0} alone sent Pibs back to the Pokémon Center {nfoe0} times.</p>
  <div class="cols">
    <div><h3>Blacked out the most</h3>{bars(S["blackouts"]["by"][:8], cls="red")}</div>
    <div><h3>Deadliest foes</h3>{bars(S["blackouts"]["foes"][:8], cls="red", icon=foe_icon)}</div>
  </div>
  <div class="callout red" style="margin-top:6mm">{mon(241) if foe0 == "Whitney's Miltank" else foe_icon(S["blackouts"]["foes"][0][0]).replace('class="bi', 'class="mon')}<div><div class="pix" style="font-size:12pt">{room(places[0][0])}</div><small>The deadliest room in Johto: {places[0][1]} blackouts. Then {" and ".join(f"{room(m)} ({n})" for m, n in places[1:3])}.</small></div></div>
  <h2 style="margin-top:9mm">Glory</h2>
  <p class="lead">{fmt(S["achievements"]["total"])} achievements unlocked from a catalogue of {S["achievements"]["catalog"]}.</p>
  <div class="cols">
    <div><h3>Rarest unlocked</h3>{rarest}</div>
    <div><h3>Most common</h3>{bars(S["achievements"]["common"][:5], cls="gold")}</div>
  </div>
  <div class="foot"><span>PPPPv2 · End of Life Report</span><span>5</span></div>
</section>

{never_page}

<section class="page">
  <h2>Together</h2>
  <p class="lead">A private Game Boy each, but nobody played alone.</p>
  <div class="kpis">
    <div class="kpi"><img src="img/mon/39.png" alt=""><div><b>{fmt(chat["total"])}</b><small>chat messages</small></div></div>
    <div class="kpi"><img src="img/mon/64.png" alt=""><div><b>{trades}</b><small>Pokémon received by link trade</small></div></div>
    <div class="kpi"><img src="img/mon/68.png" alt=""><div><b>{battles}</b><small>link battles</small></div></div>
    <div class="kpi"><img src="img/mon/132.png" alt=""><div><b>{wonder}</b><small>Pokémon sent to Wonder Trade</small></div></div>
    <div class="kpi"><img src="img/mon/201.png" alt=""><div><b>{notes["total"]}</b><small>notes left on the ground</small></div></div>
    <div class="kpi"><img src="img/mon/178.png" alt=""><div><b>{prayers}</b><small>prayers sent to God</small></div></div>
    <div class="kpi"><img src="{ASSETS}/items/rare-candy.png" alt=""><div><b>{gifts}</b><small>Mystery Gifts sent</small></div></div>
    <div class="kpi"><img src="img/cls/red.png" alt=""><div><b>{calls}</b><small>calls from AAAA</small></div></div>
  </div>
  <div class="cols">
    <div><h3>Loudest in chat</h3>{bars(chat["by"][:7])}
      <p class="sub" style="margin-top:2mm">“:youlost:” was posted {dict(chat["words"]).get(":youlost:",0)} times. “jaja” in its many lengths, {sum(c for w, c in chat["words"] if w.startswith("jaja"))}.</p></div>
    <div><h3>Best-rated notes</h3>{best_notes}</div>
  </div>
  <h3>Activity by hour (UTC)</h3>
  <div class="panel">{col_chart(hourly, [str(h) for h in range(24)], h=70)}</div>
  <div class="cols">
    <div><h3>Progress events per day</h3><div class="panel">{col_chart([v for _, v in days], [k[3:] for k, _ in days], h=60, w=320, color="var(--gold)")}</div></div>
    <div><h3>Pibs active per day</h3><div class="panel">{col_chart([v for _, v in active], [k[8:] for k, _ in active], h=60, w=320, color="var(--violet)")}</div></div>
  </div>
  <div class="konami"><img class="face" src="{ASSETS}/konami-face.webp" alt=""><div><div class="pix">{S["konami"]} Pibs</div><div class="code"><span class="arr">↑ ↑ ↓ ↓ ← → ← →</span> B A</div><small>entered the Konami code, sat through the opera and got the prima donna: a shiny Jigglypuff that knows Sing.</small></div><img class="mon" src="img/shiny39.png" alt=""></div>
  <div class="foot"><span>PPPPv2 · End of Life Report</span><span>7</span></div>
</section>
'''

for pi, chunk in enumerate(pages_cards):
    extra = ""
    if pi == len(pages_cards) - 1 and also:
        extra = f'<p class="also"><b>Also starring:</b> {", ".join(un(p["name"]) for p in also)}, who booted up, picked a starter and wandered off.</p>'
    html_out += f'''<section class="page"><h2>The Pibs{" (cont.)" if pi else ""}</h2>
    {'<p class="lead">Everyone who scored 50 or more, in scoreboard order.</p>' if pi == 0 else ''}
    <div class="cards">{"".join(chunk)}</div>{extra}
    <div class="foot"><span>PPPPv2 · End of Life Report</span><span>{8+pi}</span></div></section>'''

html_out += f'''{best_page(8 + len(pages_cards))}<section class="page closing">
  <div class="trio">{mon(250)}{mon(249)}{mon(245)}</div>
  <h1>Thanks for<br>playing</h1>
  <div class="tally">{"".join(f'<div><b>{v}</b><span>{l}</span></div>' for v, l in ((len(played), "Pibs"), (ndays, "days"), (len(caught), "species caught"), (len(champions), "Champions")))}</div>
  <div class="sig">— TOM, the EGG</div>
  <div class="p3"><span>See you in</span><b class="wordmark">PPPP<span class="v">v</span><span class="three">3</span></b></div>
</section></body></html>'''

open("report.html", "w").write(html_out)
print("ok", len(pages_cards), "card pages", len(also), "also")
