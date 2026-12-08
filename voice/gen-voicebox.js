// Generates voice/<key>.wav for every step in voice-script.csv with the local Voicebox app
// (http://127.0.0.1:17493), using the first voice profile, or the one named in VB_PROFILE.
// Run: node gen-voicebox.js [key ...]   (no keys = all; existing files are skipped unless named)
const fs = require("fs"), path = require("path");
const B = "http://127.0.0.1:17493";
const dir = __dirname;

const csv = fs.readFileSync(path.join(dir, "voice-script.csv"), "utf8").replace(/^﻿/, "");
const rows = [];
csv.split("\n").slice(1).filter(Boolean).forEach(line => {
  const cells = [...line.matchAll(/"((?:[^"]|"")*)"/g)].map(m => m[1].replace(/""/g, '"'));
  rows.push({ key: cells[0].replace(/\.mp3$/, ""), text: cells[2] });
});

const sleep = ms => new Promise(r => setTimeout(r, ms));
const j = async (url, opt) => { const r = await fetch(B + url, opt); const t = await r.text();
  if (!r.ok) throw new Error(url + " " + r.status + " " + t.slice(0, 300)); return t ? JSON.parse(t) : null; };

(async () => {
  const profiles = await j("/profiles");
  const prof = profiles.find(p => p.name === process.env.VB_PROFILE) || profiles[0];
  if (!prof) throw new Error("no Voicebox voice profile");
  const only = process.argv.slice(2);
  for (const r of rows) {
    const out = path.join(dir, r.key + ".wav");
    if (only.length ? !only.includes(r.key) : fs.existsSync(out)) continue;
    const t0 = Date.now();
    let g = await j("/generate", { method: "POST", headers: { "content-type": "application/json" },
      body: JSON.stringify({ profile_id: prof.id, text: r.text, language: "ar", engine: "chatterbox", seed: 7 }) });
    while (!["completed", "failed", "error", "cancelled"].includes(g.status)) { await sleep(3000); g = await j("/history/" + g.id); }
    if (g.status !== "completed") { console.log("FAIL", r.key, g.status, g.error); continue; }
    const a = await fetch(B + "/audio/" + g.id);
    fs.writeFileSync(out, Buffer.from(await a.arrayBuffer()));
    console.log("ok", r.key, (g.duration || 0).toFixed(1) + "s audio,", Math.round((Date.now() - t0) / 1000) + "s");
  }
})().catch(e => { console.error("ERROR", e.message); process.exit(1); });
