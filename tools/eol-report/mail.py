"""
Mails the report: every page as a picture in the email itself (out/pages/, from render.py) and the PDF attached.
TO=a@b.c mails only that address (a test). Without TO it mails every Pib on the scoreboard in out/dump.json who is
still allowlisted, not banned and really played (Trainer Score 50+, as for a card in the report; EOL_ALSO_MAIL, a
comma-separated list of addresses, gets it whatever the score), once each: out/mailed.txt keeps who got it, so a rerun only retries the failures.
Through Brevo's SMTP relay as the backend does (pppp.mail); PPPP_MAIL_PASSWORD is the SMTP key from sops.
"""
import json, os, smtplib, ssl, time
from email.message import EmailMessage
from email.utils import make_msgid

OUT = os.environ.get("OUT", os.path.join(os.path.dirname(os.path.abspath(__file__)), "out"))
os.chdir(OUT)
pages = sorted(os.listdir("pages"), key=lambda f: int(f.split(".")[0]))
pdf = open("report.pdf", "rb").read()

if os.environ.get("TO"):
    to, mailed_file = [os.environ["TO"]], None
else:
    d = json.load(open("dump.json"))
    v = lambda k: (d.get(k) or {}).get("value")
    allowed, bans = v("allowlist") or {}, set(v("bans") or [])
    also = {u.strip().lower() for u in os.environ.get("EOL_ALSO_MAIL", "").split(",")}
    played = lambda u: int((v("pibs:trainer:" + u) or {}).get("score") or 0) >= 50
    pibs = [u for u, _ in v("pibs:scoreboard") or [] if u in allowed and u not in bans]
    to = [u for u in pibs if played(u) or u in also]
    print(len(pibs) - len(to), "barely played: not mailed")
    mailed_file = "mailed.txt"
mailed = set(open(mailed_file).read().split()) if mailed_file and os.path.exists(mailed_file) else set()


def message(rcpt):
    m = EmailMessage()
    m["From"] = "PPPPv2 <ppppv2@tomassir.io>"
    m["To"] = rcpt
    m["Subject"] = os.environ.get("SUBJECT", "PPPPv2: End of Life Report")
    m["Message-ID"] = make_msgid(domain="tomassir.io")
    m.set_content("PPPPv2's season is over. Thanks for playing! The End of Life Report is attached as a PDF.")
    cids = [make_msgid(domain="tomassir.io") for _ in pages]
    imgs = "".join(f'<img src="cid:{c[1:-1]}" alt="End of Life Report, page {i}" style="display:block;width:100%;'
                   f'height:auto;border:0;margin:0 0 8px">' for i, c in enumerate(cids, 1))
    m.add_alternative(f"""<!doctype html><html><body style="margin:0;padding:0;background:#0e1215">
<div style="width:100%;font-family:Arial,sans-serif;color:#eef1f4">{imgs}</div></body></html>""",
                      subtype="html")
    html = m.get_payload()[1]
    for f, c in zip(pages, cids):
        html.add_related(open(os.path.join("pages", f), "rb").read(), "image", "jpeg", cid=c)
    m.add_attachment(pdf, maintype="application", subtype="pdf", filename="PPPPv2-End-of-Life-Report.pdf")
    return m


todo = [u for u in to if u not in mailed]
print(len(to), "to mail,", len(todo), "not mailed yet")
with smtplib.SMTP("smtp-relay.brevo.com", 587, timeout=60) as s:
    s.starttls(context=ssl.create_default_context())
    s.login(os.environ.get("PPPP_MAIL_USERNAME", "a39a49001@smtp-brevo.com"), os.environ["PPPP_MAIL_PASSWORD"])
    for u in todo:
        try:
            m = message(u)
            s.send_message(m)
            print("sent", len(m.as_bytes()) // 1024, "KB")  # never the address: the workflow's log is public
            if mailed_file:
                with open(mailed_file, "a") as f:
                    f.write(u + "\n")
        except smtplib.SMTPException as e:
            print("failed:", type(e).__name__)  # left out of mailed.txt: the next run tries again
        time.sleep(1)
if mailed_file and os.path.exists(mailed_file):
    print(len(set(open(mailed_file).read().split()) & set(to)), "of", len(to), "mailed")
