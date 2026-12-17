"""Copies every pibs:* / chat / users key of a Redis (read only) into out/dump.json; with SNAPSHOT=<file>, the copy the
backend took at the end of service ({data}/eol/snapshot.json, EndOfService) instead."""
import json, os, shutil

out_dir = os.environ.get("OUT", os.path.join(os.path.dirname(os.path.abspath(__file__)), "out"))
os.makedirs(out_dir, exist_ok=True)
if os.environ.get("SNAPSHOT"):
    shutil.copyfile(os.environ["SNAPSHOT"], os.path.join(out_dir, "dump.json"))
    print("copied", os.environ["SNAPSHOT"])
    raise SystemExit
import redis
r = redis.Redis(port=int(os.environ.get("REDIS_PORT", 16379)), decode_responses=True)
out = {}
for k in r.scan_iter(count=1000):
    if k.startswith(("spring:", "pibs:terminal:")):  # sessions and terminal tokens: nothing the report needs
        continue
    t = r.type(k)
    v = {"string": lambda: r.get(k), "hash": lambda: r.hgetall(k), "list": lambda: r.lrange(k, 0, -1),
         "set": lambda: sorted(r.smembers(k)), "zset": lambda: r.zrange(k, 0, -1, withscores=True),
         "stream": lambda: [[i, f] for i, f in r.xrange(k)]}.get(t, lambda: None)()
    out[k] = {"type": t, "value": v}
json.dump(out, open(os.path.join(out_dir, "dump.json"), "w"), ensure_ascii=False)
print(len(out), "keys")
