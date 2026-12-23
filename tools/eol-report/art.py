"""
Everything the report draws, into out/: the backend's JSON (words, achievements, tiers) and art from a local backend
running with PPPP_DEV_LOGIN=true and the ROMs, the players' Google pictures, and trainer pictures straight from the
Crystal ROM (DumpPics.java against backend/pppp-core's compiled classes). Needs out/dump.json (dump.py) first.
"""
import glob, json, os, re, subprocess, urllib.error, urllib.request
from http.cookiejar import CookieJar
from PIL import Image, ImageEnhance, ImageFilter, ImageOps

HERE = os.path.dirname(os.path.abspath(__file__))
REPO = os.path.abspath(os.path.join(HERE, "../.."))
OUT = os.environ.get("OUT", os.path.join(HERE, "out"))
BACKEND = os.environ.get("BACKEND", "http://127.0.0.1:8082")
ROM = os.environ.get("ROM") or glob.glob(os.path.join(REPO, "data/roms/*crystal*.gbc"))[0]
os.chdir(OUT)
for d in ("img/mon", "img/sil", "img/grey", "img/badge", "img/kb", "img/bb", "img/pic", "img/ow", "img/cls", "img/foe"):
    os.makedirs(d, exist_ok=True)

jar = CookieJar()
web = urllib.request.build_opener(urllib.request.HTTPCookieProcessor(jar))
try:
    web.open(BACKEND + "/dev/login")  # sets the session cookie, then redirects to a frontend that may not run
except urllib.error.HTTPError:
    pass
# Badge art comes from the signed-in player's own cartridge: a fresh backend's player gets the Crystal ROM first.
xsrf = next((c.value for c in jar if c.name == "XSRF-TOKEN"), "")
try:
    web.open(urllib.request.Request(BACKEND + "/api/v1/me/game", method="PUT", headers={
        "Content-Type": "application/json", "X-XSRF-TOKEN": xsrf},
        data=json.dumps({"cartridgeId": os.path.basename(ROM).rsplit(".", 1)[0]}).encode()))
except urllib.error.HTTPError as e:
    if e.code != 409:  # 409: this player already picked a game
        raise


def get(path):
    return web.open(BACKEND + path).read()


def save(path, data):
    with open(path, "wb") as f:
        f.write(data)


save("words.json", get("/api/v1/notes/words"))
# The API hides the legendary achievements (no name or description) from who has not earned them: take those from the
# source, or one that somebody did earn would have no name in the report.
catalogue = json.loads(get("/api/v1/achievements"))
source = open(f"{REPO}/backend/pppp-core/src/main/java/dev/pppp/service/game/Achievements.java").read() \
    .replace("AaaaPlus.REWARDS.size()", '"11"')
for a in catalogue["achievements"]:
    if not a["name"]:
        found = re.search(rf'\("{a["id"]}",\s*"[^"]*",\s*"([^"]*)",\s*((?:"[^"]*"[\s+]*)+),', source)
        a["name"], a["description"] = found[1], "".join(re.findall(r'"([^"]*)"', found[2]))
save("ach.json", json.dumps(catalogue, ensure_ascii=False).encode())
save("tiers.json", get("/api/v1/game/tiers"))
for n in [*range(1, 252), 253]:  # 253 = the Egg
    save(f"img/mon/{n}.png", get(f"/api/v1/game/icons/{n}.png"))
for i in range(8):
    save(f"img/badge/{i}.png", get(f"/api/v1/game/badges/{i}.png"))
save("img/red.png", get("/api/v1/hall-of-fame/red.png"))

# The Pokédex grid: grey for seen, a faint shadow for never seen (Preview draws CSS filters as boxes, so baked in).
for n in range(1, 252):
    im = Image.open(f"img/mon/{n}.png").convert("RGBA")
    a = im.getchannel("A")
    sil = Image.new("RGBA", im.size, (255, 255, 255, 0))
    sil.putalpha(a.point(lambda v: 22 if v else 0))
    sil.save(f"img/sil/{n}.png")
    g = ImageOps.grayscale(im).convert("RGBA")
    g.putalpha(a.point(lambda v: 90 if v else 0))
    g.save(f"img/grey/{n}.png")

# Badges: Johto from the ROM, Kanto from the site's art; kb sharp (earned), bb blurred and faded (not earned).
kanto = ["boulder", "cascade", "thunder", "rainbow", "soul", "marsh", "volcano", "earth"]
srcs = [(f"j{i}", f"img/badge/{i}.png") for i in range(8)] + \
       [(f"k{i}", f"{REPO}/frontend/src/lib/assets/badges/{k}.png") for i, k in enumerate(kanto)]
for name, src in srcs:
    im = Image.open(src).convert("RGBA")
    im = im.resize((32, 32), Image.NEAREST if im.size[0] <= 32 else Image.LANCZOS)
    im.save(f"img/kb/{name}.png")
    big = Image.new("RGBA", (40, 40), (0, 0, 0, 0))
    big.paste(im, (4, 4))
    r, g, b, a = big.filter(ImageFilter.GaussianBlur(2.2)).split()
    faded = Image.merge("RGBA", (r, g, b, a.point(lambda v: int(v * .45)))).crop((4, 4, 36, 36))
    ImageEnhance.Color(faded).enhance(.3).save(f"img/bb/{name}.png")

dump = json.load(open("dump.json"))
for user, url in (dump.get("users:pictures", {}).get("value") or {}).items():
    try:
        save(f"img/pic/{user.split('@')[0]}.jpg", urllib.request.urlopen(re.sub(r"=s\d+-c$", "=s192-c", url)).read())
    except OSError as e:
        print("no picture for one Pib:", e)  # the report draws their initial instead

rom = open(ROM, "rb").read()

# Each Pib's overworld sprite in their colour (PlayerSprites: the picker's ids and COLORS; none = Chris, no colour
# = the sprite's own palette, byte 5 of its OverworldSprites entry at $05:4736).
java = open(f"{REPO}/backend/pppp-core/src/main/java/dev/pppp/service/game/PlayerSprites.java").read()
ids = {k: int(i, 16) for k, i in re.findall(r'Choice\("([A-Z_]+)", "[^"]*", (0x[0-9A-F]+)\)', java)}
colors = ["RED", "BLUE", "GREEN", "BROWN", "PINK", "SILVER"]
sprites = 0x05 * 0x4000 + (0x4736 - 0x4000)
for key, entry in dump.items():
    if not key.startswith("pibs:player:"):
        continue
    player = entry["value"] or {}
    sid = ids.get(player.get("sprite") or "CHRIS", 1)
    color = player.get("spriteColor")
    palette = colors.index(color) if color in colors else rom[sprites + (sid - 1) * 6 + 5]
    sheet = Image.open(urllib.request.urlopen(f"{BACKEND}/api/v1/public/npcs/{sid}/{palette}.png"))
    sheet.crop((0, 0, 16, 16)).resize((64, 64), Image.NEAREST).save(f"img/ow/{key[12:].split('@')[0]}.png")

# Trainer pictures (PlayerPic classes): the title icons and the deadliest foes.
classes = dict(youngster=0x16, **{"bug-catcher": 0x24, "ace-trainer": 0x1B, "gym-leader": 0x02, "elite-four": 0x0B},
               champion=0x10, red=0x3F)
foes = dict(Falkner=0x01, Whitney=0x02, Bugsy=0x03, Morty=0x04, Pryce=0x05, Jasmine=0x06, Chuck=0x07, Clair=0x08,
            Will=0x0B, Bruno=0x0D, Karen=0x0E, Koga=0x0F, Lance=0x10, Brock=0x11, Misty=0x12, **{"Lt.Surge": 0x13},
            Erika=0x15, Janine=0x1A, Sabrina=0x23, Blaine=0x2E, Blue=0x40)
cp = f"{REPO}/backend/pppp-core/target/classes:{REPO}/backend/pppp-emulator/target/classes"
bin_dir = os.path.join(os.environ["JAVA_HOME"], "bin") + "/" if os.environ.get("JAVA_HOME") else ""
subprocess.run([bin_dir + "javac", "-cp", cp, "-d", "classes", f"{HERE}/DumpPics.java"], check=True)
for folder, pics in (("img/cls", classes), ("img/foe", foes)):
    subprocess.run([bin_dir + "java", "-cp", cp + ":classes", "dev.pppp.service.game.DumpPics", ROM, folder,
                    *[f"{k}={v:x}" for k, v in pics.items()]], check=True)

# The Konami prima donna: Jigglypuff in its shiny colours, the 4 bytes after its normal pair in the ROM's palettes.
def rgb555(c):
    return (c[0] >> 3) | (c[1] >> 3) << 5 | (c[2] >> 3) << 10


def rgb(v):
    return tuple((v >> s & 31) * 255 // 31 for s in (0, 5, 10))


im = Image.open("img/mon/39.png").convert("RGBA")
light, dark = sorted({c[:3] for c in im.getdata() if c[3] and c[:3] not in ((255, 255, 255), (0, 0, 0))}, reverse=True)
normal = rgb555(light).to_bytes(2, "little") + rgb555(dark).to_bytes(2, "little")
at = rom.find(normal)
shiny = {light: rgb(int.from_bytes(rom[at + 4:at + 6], "little")), dark: rgb(int.from_bytes(rom[at + 6:at + 8], "little"))}
im.putdata([shiny.get(c[:3], c[:3]) + (c[3],) if c[3] else c for c in im.getdata()])
im.save("img/shiny39.png")
print("art in", OUT)
