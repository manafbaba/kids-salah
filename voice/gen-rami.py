# Makes voice/<key>.mp3 for every step in ../index.html with Microsoft's
# Lebanese male neural voice (ar-LB-RamiNeural), through the edge-tts package.
#   pip install edge-tts      then      python gen-rami.py
# The texts are read from index.html, so the files always match the app.
# Quran is not spoken here: the app plays al-Husary's recitation for it.
import asyncio, json, os, re, subprocess, sys
import edge_tts

HERE = os.path.dirname(os.path.abspath(__file__))
VOICE, RATE = "ar-LB-RamiNeural", "-10%"

# node evaluates the step arrays exactly as the page does
js = r"""
const fs=require('fs');const h=fs.readFileSync(process.argv[1],'utf8');
const grab=n=>eval(h.match(new RegExp('const '+n+'=(\\[[\\s\\S]*?\\n\\]);'))[1]);
const out={};
for(const [k,arr] of [['wudu',grab('WUDU')],['salah',grab('SALAH')]])
  arr.forEach((s,i)=>out[k+'-'+i]=s.t+'. '+s.p+(s.s&&!s.q?' '+s.s:''));
console.log(JSON.stringify(out));
"""
texts = json.loads(subprocess.check_output(["node", "-e", js, os.path.join(HERE, "..", "index.html")], text=True, encoding="utf8"))

def clean(t):
    t = t.replace("ﷺ", "صَلَّى اللَّهُ عَلَيْهِ وَسَلَّمَ")
    t = re.sub(r"[«»]", "", t)
    t = re.sub(r"\s*[…۝]\s*", "، ", t)
    return re.sub(r"\s+", " ", t).strip()

async def main(only):
    for k, t in texts.items():
        if only and k not in only:
            continue
        path = os.path.join(HERE, k + ".mp3")
        await edge_tts.Communicate(clean(t), VOICE, rate=RATE).save(path)
        print(k, os.path.getsize(path))

asyncio.run(main(set(sys.argv[1:])))
