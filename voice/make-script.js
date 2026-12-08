// Builds voice-script.md and voice-script.csv from the steps in ../index.html,
// so the file names always match what the app looks for.  Run: node make-script.js
const fs = require("fs"), path = require("path");
const html = fs.readFileSync(path.join(__dirname, "..", "index.html"), "utf8");
const grab = name => eval(html.match(new RegExp("const " + name + "=(\\[[\\s\\S]*?\\n\\]);"))[1]);
const WUDU = grab("WUDU"), SALAH = grab("SALAH");

// Full texts for the passages the app shortens on screen.
const FULL = {
  "salah-2": "بِسْمِ اللَّهِ الرَّحْمَٰنِ الرَّحِيمِ. الْحَمْدُ لِلَّهِ رَبِّ الْعَالَمِينَ. الرَّحْمَٰنِ الرَّحِيمِ. مَالِكِ يَوْمِ الدِّينِ. إِيَّاكَ نَعْبُدُ وَإِيَّاكَ نَسْتَعِينُ. اهْدِنَا الصِّرَاطَ الْمُسْتَقِيمَ. صِرَاطَ الَّذِينَ أَنْعَمْتَ عَلَيْهِمْ غَيْرِ الْمَغْضُوبِ عَلَيْهِمْ وَلَا الضَّالِّينَ. آمِين.",
  "salah-10": "اللَّهُمَّ صَلِّ عَلَى مُحَمَّدٍ وَعَلَى آلِ مُحَمَّدٍ، كَمَا صَلَّيْتَ عَلَى إِبْرَاهِيمَ وَعَلَى آلِ إِبْرَاهِيمَ، إِنَّكَ حَمِيدٌ مَجِيدٌ. اللَّهُمَّ بَارِكْ عَلَى مُحَمَّدٍ وَعَلَى آلِ مُحَمَّدٍ، كَمَا بَارَكْتَ عَلَى إِبْرَاهِيمَ وَعَلَى آلِ إِبْرَاهِيمَ، إِنَّكَ حَمِيدٌ مَجِيدٌ."
};
// Quran and long duas: a cloned voice often slips on harakat and madd.
const CHECK = new Set(["salah-2", "salah-9", "salah-10"]);

const rows = [];
const add = (key, s) => rows.push({ key, file: key + ".mp3", title: s.t,
  text: (s.t + ". " + s.p + (s.s || FULL[key] ? " " + (FULL[key] || s.s) : "")).replace(/\s+/g, " ").trim(),
  check: CHECK.has(key) });
WUDU.forEach((s, i) => add("wudu-" + i, s));
SALAH.forEach((s, i) => add("salah-" + i, s));

const md = [
  "# نصوص الصوت لتطبيق «صلاتي الأولى»",
  "",
  "## الطريقة",
  "1. ادخل موقع استنساخ الصوت (مثل ElevenLabs) وأنشئ نسخة من صوتك: سجّل دقيقة إلى دقيقتين بكلام عربي واضح وهادئ.",
  "2. اختر نموذجًا يدعم العربية (Multilingual)، وانسخ كل نص أدناه كما هو، وولّد الصوت.",
  "3. نزّل كل ملف بصيغة **MP3** وسمِّه **بالاسم المكتوب فوق النص تمامًا** (مثل `wudu-0.mp3`).",
  "4. ضع الملفات كلها في المجلد `kids-salah/voice/` ثم أخبرني، وأنا أبني التطبيق والصفحة من جديد.",
  "5. **استمع لكل ملف قبل إعطائه للطفل.** الخطوات المعلّمة بـ ⚠ فيها قرآن أو أدعية طويلة، والصوت المستنسخ قد يخطئ في التشكيل والمدود؛ الأفضل أن تسجّلها بصوتك الحقيقي.",
  "",
  "لا يلزم تجهيز كل الملفات: أي خطوة بلا ملف تُقرأ بصوت الجوال، وأي تسجيل تسجّله داخل التطبيق يتقدّم على الملف.",
  "",
  "## النصوص (" + rows.length + " ملفًا)",
  ""
];
let section = "";
for (const r of rows) {
  const sec = r.key.startsWith("wudu") ? "### الوضوء" : "### الصلاة";
  if (sec !== section) { md.push(sec, ""); section = sec; }
  md.push("**`" + r.file + "`** — " + r.title + (r.check ? "  ⚠ يُفضَّل تسجيلها بصوتك" : ""), "", "```text", r.text, "```", "");
}
fs.writeFileSync(path.join(__dirname, "voice-script.md"), md.join("\n"), "utf8");

const csv = "﻿file,title,text\n" + rows.map(r => [r.file, r.title, r.text].map(v => '"' + v.replace(/"/g, '""') + '"').join(",")).join("\n") + "\n";
fs.writeFileSync(path.join(__dirname, "voice-script.csv"), csv, "utf8");
console.log(rows.length + " texts written");
