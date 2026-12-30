"""out/dump.json -> out/stats.json: every number the report shows."""
import json, collections, os, datetime as dt
from zoneinfo import ZoneInfo
BA=ZoneInfo("UTC")
EOL=1798747200000  # 31 Dec 2026 17:00 Argentina (EndOfService.AT): nothing after it counts
os.chdir(os.environ.get("OUT", os.path.join(os.path.dirname(os.path.abspath(__file__)), "out")))
d=json.load(open("dump.json"))
def v(k,default=None): return d.get(k,{}).get("value",default)
names=v("users:names"); nick=v("users:nicknames")
def nm(u): return "@"+u.split("@")[0]
def shown(u): return (nick.get(u) or names.get(u) or u.split("@")[0]).replace("\\","")
words=json.load(open("words.json"))["words"]["Pokémon"]; num={n:i+1 for i,n in enumerate(words)}
tiers=json.load(open("tiers.json"))
cat={a["id"]:a for a in json.load(open("ach.json"))["achievements"]}
GAME={"pokemon-crystal":"Crystal","pokemon-gold":"Gold","pokemon-silver":"Silver"}
def game(u):
    g=(v("pibs:player:"+u) or {}).get("game","")
    return next((x for k,x in GAME.items() if g.startswith(k)),"?")
def bits(n): return bin(int(n or 0)).count("1")
S={}
sb=sorted(v("pibs:scoreboard"),key=lambda x:-x[1])
ev=[f for i,f in v("pibs:events")]
for f in ev: f["at"]=int(f["at"]); f["points"]=int(f.get("points",0))
pts=collections.Counter(); 
for f in ev: pts[f["user"]]+=f["points"]
players=[]
for u,score in sb:
    t=v("pibs:trainer:"+u) or {}; c=json.loads(t.get("card") or "{}"); h=json.loads(v("pibs:history:"+u) or "{}")
    ach=v("pibs:achievements:"+u) or {}
    pt=c.get("playTime") or "0:00"; hh,mm=pt.split(":"); hours=int(hh)+int(mm)/60
    days=len(v("pibs:days:"+u) or [])
    prog=v("pibs:progress:"+u) or {}
    caught=len([x for x in (prog.get("caught") or "").split("|") if x]); seen=len([x for x in (prog.get("seen") or "").split("|") if x])
    players.append(dict(id=u,name=nm(u),display=shown(u),trainer=c.get("trainerName"),game=game(u),score=int(t.get("score") or 0),title=t.get("title") or "—",grade=t.get("grade") or "—",
      johto=bits(c.get("johtoBadges")),kanto=bits(c.get("kantoBadges")),hours=round(hours,1),playTime=pt,days=days,
      party=[dict(n=m["species"] if not m.get("egg") else 253,name=m["name"],nick=m.get("nickname"),lv=m["level"],shiny=m.get("shiny"),tier=m.get("tier"),item=m.get("item"),moves=m.get("moves") or []) for m in c.get("party",[])],
      location=c.get("location"),ach=len(ach),achPoints=sum(cat.get(a,{}).get("points",0) for a in ach),caught=caught,seen=seen,
      hatched=h.get("hatched",0),trades=h.get("trades",0),linkWins=h.get("linkWins",0),linkLosses=h.get("linkLosses",0),rematches=int((v("pibs:rematches") or {}).get(u,0)),shinies=len(h.get("shinies",[])),points=pts[u],
      sprite=(v("pibs:player:"+u) or {}).get("sprite"),
      badgeNames=[b for b in (prog.get("badges") or "").split("|") if b], level=int(prog.get("level") or 0), hof=prog.get("hallOfFame")=="true",
      achPts=int(score)%10000, achIds=list(ach)))
S["players"]=players
# reigns
reigns=[]
for m,_ in v("pibs:reigns"):
    u,a,b=m.split("|"); reigns.append(dict(user=nm(u),id=u,start=int(a),end=int(b)))
cur=v("pibs:reign"); now=min(int(dt.datetime.now().timestamp()*1000),EOL)
reigns.append(dict(user=nm(cur["user"]),id=cur["user"],start=int(cur["since"]),end=now,live=True))
S["reigns"]=reigns
tot=collections.Counter()
for r in reigns: tot[r["user"]]+=r["end"]-r["start"]
S["reignTotals"]=[(u,ms/3600000) for u,ms in tot.most_common()]
lr=max(reigns,key=lambda r:r["end"]-r["start"]); S["longestReign"]=dict(user=lr["user"],hours=(lr["end"]-lr["start"])/3600000)
# dex
caughtD=v("pibs:dex:caught"); seenD=v("pibs:dex:seen")
S["dex"]=dict(caught={num[k]:dict(by=nm(x.split("|")[0]),at=int(x.split("|")[1])) for k,x in caughtD.items() if k in num},seen=[num[k] for k in seenD if k in num])
firsts=collections.Counter(x["by"] for x in S["dex"]["caught"].values()); S["firstCatchers"]=firsts.most_common()
# events
S["eventTypes"]=collections.Counter(f["type"] for f in ev)
day=collections.Counter(); hour=collections.Counter()
for f in ev:
    t=dt.datetime.fromtimestamp(f["at"]/1000,BA); day[t.strftime("%m-%d")]+=1; hour[t.hour]+=1
S["eventsByDay"]=sorted(day.items()); S["eventsByHour"]=[hour[h] for h in range(24)]
S["firstEvent"]=min(f["at"] for f in ev); 
caughtCount=collections.Counter(f["detail"] for f in ev if f["type"]=="CAUGHT")
S["mostCaught"]=caughtCount.most_common(12)
S["halloffame"]=[(nm(f["user"]),f["at"],f["detail"]) for f in ev if f["type"]=="HALL_OF_FAME"]
S["badgeEvents"]=[(nm(f["user"]),f["at"],f["detail"]) for f in ev if f["type"]=="BADGE"][:5]
# achievements
own=collections.Counter()
for k in d:
    if k.startswith("pibs:achievements:"):
        for a in v(k): own[a]+=1
nplayers=len([p for p in players if p["score"]>0])
S["achievements"]=dict(total=sum(own.values()),catalog=len(cat),never=[a for a in cat if a not in own],
  rarest=sorted([(cat[a]["name"],cat[a]["points"],n,[nm(k.split(":",2)[2]) for k in d if k.startswith("pibs:achievements:") and a in v(k)]) for a,n in own.items() if a in cat],key=lambda x:(x[2],-x[1]))[:8],
  common=[(cat[a]["name"],n) for a,n in own.most_common(5) if a in cat])
# each Pib's rarest achievements and the dates of their run (the best Pib's page)
def nth(u,kind,n):
    t=sorted(f["at"] for f in ev if f["user"]==u and f["type"]==kind); return t[n-1] if len(t)>=n else None
for p in players:
    u=p["id"]; ach=v("pibs:achievements:"+u) or {}
    p["rarest"]=[(cat[a]["name"],cat[a]["points"],own[a]) for a in sorted((a for a in ach if a in cat),key=lambda a:(own[a],-cat[a]["points"]))[:5]]
    plus=[int(f[5:]) for f in v("pibs:halloffame:"+u) or {} if f.startswith("plus:")]
    plusplus=[int(f[9:]) for f in v("pibs:halloffame:"+u) or {} if f.startswith("plusplus:")]
    p["dates"]=sorted([(int(t),l) for l,t in [("First badge",nth(u,"BADGE",1)),("All 16 badges",nth(u,"BADGE",16)),("Champion of Johto",nth(u,"HALL_OF_FAME",1)),
      ("Beat AAAA on Mt. Silver",ach.get("the-silent-summit")),("Beat AAAA+",min(plus,default=None)),("Beat AAAA++",min(plusplus,default=None)),("100th species",nth(u,"CAUGHT",100)),("200th species",nth(u,"CAUGHT",200))] if t])
# blackouts
bo=[json.loads(m) for m,_ in v("pibs:blackouts")]
S["blackouts"]=dict(total=len(bo),by=collections.Counter(nm(b["user"]) for b in bo).most_common(),
  foes=collections.Counter(b["foe"].split("'s ")[0] if "'s " in b["foe"] else b["foe"] for b in bo).most_common(8),
  places=collections.Counter(b["map"] for b in bo).most_common(6),list=[(nm(b["user"]),b["foe"],b["map"],b["at"]) for b in bo])
# chat
chat=[f for i,f in v("chat:stream")]
users=[c for c in chat if c.get("kind")=="USER"]
S["chat"]=dict(total=len(users),by=collections.Counter(nm(c["user"]) for c in users).most_common(8),
   kinds=collections.Counter(c.get("kind") for c in chat),
   words=collections.Counter(w.lower().strip("?!.,") for c in users for w in c.get("text","").split() if len(w)>3).most_common(30))
S["chatSample"]=[c.get("text") for c in chat if c.get("kind")=="ANNOUNCE"][:5]
# link
ll=[]; 
for k in d:
    if k.startswith("pibs:linklog:") and "filled" not in k:
        for x in v(k): e=json.loads(x); e["me"]=nm(k.split(":",2)[2]); ll.append(e)
S["link"]=dict(kinds=collections.Counter(e["kind"] for e in ll),battles=[(e["me"],nm(e["partner"]) if e.get("partner") else None,e["result"]) for e in ll if e["kind"]=="BATTLE"])
rival=collections.Counter()
for me,p,r in S["link"]["battles"]:
    if p: rival[tuple(sorted([me,p]))]+=1
S["rivalries"]=[(list(k),n//2 if n>1 else n) for k,n in rival.most_common(5)]
S["wonder"]={nm(k):int(x) for k,x in v("pibs:wonder:trades").items()}
# notes
notes=[json.loads(x) for x in v("pibs:notes").values()]
goods={k.split(":")[-1]:len(v(k)) for k in d if k.startswith("pibs:notes:good:")}
S["notes"]=dict(total=len(notes),by=collections.Counter(nm(n["user"]) for n in notes).most_common(5),
   best=sorted([(n["text"],nm(n["user"]),n["map"],goods.get(n["id"],0)) for n in notes],key=lambda x:-x[3])[:6])
S["prayers"]={nm(k.split(":",2)[2]):len(v(k)) for k in d if k.startswith("pibs:prayers:")}
S["stats"]=v("pibs:stats")
S["active"]={k.split(":")[-1]:len(v(k)) for k in sorted(d) if k.startswith("pibs:active:")}
S["calls"]=collections.Counter(f for k in d if k.startswith("pibs:player:") for f in v(k) if f.startswith("call:"))
S["konami"]=sum(1 for k in d if k.startswith("pibs:player:") and "konamiGift" in v(k))
S["sprites"]=collections.Counter((v(k) or {}).get("sprite") for k in d if k.startswith("pibs:player:"))
S["games"]=collections.Counter(p["game"] for p in players)
S["hof"]={nm(k.split(":",2)[2]):dict(e4=max([int(f[3:]) for f in v(k) if f.startswith("e4:")] or [0]),red=len([f for f in v(k) if f.startswith("red:")]),plus=len([f for f in v(k) if f.startswith("plus:")]),plusplus=sorted(int(f[9:]) for f in v(k) if f.startswith("plusplus:"))) for k in d if k.startswith("pibs:halloffame:")}
json.dump(S,open("stats.json","w"),ensure_ascii=False,default=str,indent=1)
print(len(players), "players")
