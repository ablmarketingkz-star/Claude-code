// Проверка распознавания названий, которые присылает Gemini: node test/resolve_test.mjs
import fs from "fs";
const src = fs.readFileSync(new URL("../cloud/worker.js", import.meta.url), "utf8")
  .replace(/export default/, "const _def =").replace(/export class/g, "class");
const m = {};
new Function("m", src + "; m.resolveApp = resolveApp;")(m);
const info = {
  apps: [{ id: "kinopoisk", title: "Кинопоиск" }, { id: "okko", title: "Okko: кино, сериалы, спорт, ТВ" },
    { id: "vk", title: "VK Видео" }, { id: "netflix", title: "Netflix" }],
  channels: [{ id: "c1", number: "1", name: "5 Канал Караганда" }, { id: "c2", number: "2", name: "QAZAQSTAN" },
    { id: "c119", number: "119", name: "Мужское Кино" }, { id: "c24", number: "24", name: "Пятый канал" },
    { id: "c10", number: "10", name: "24 Хабар" }, { id: "c7", number: "7", name: "Хабар" },
    { id: "c21", number: "21", name: "1 Канал Евразия" }, { id: "c14", number: "14", name: "7 Канал" },
    { id: "c31", number: "31", name: "Иллюзион" }],
  inputs: [{ id: "HDMI_1", label: "HDMI 1" }, { id: "HDMI_2", label: "HDMI 2" }],
};
const want = {
  "двадцать пятый канал": "ch:25", "пятый канал": "chid:c24", "мужское кино": "chid:c119",
  "muzhskoe_kino": "chid:c119", "музское кино": "chid:c119", "habar_24": "chid:c10", "хабар 24": "chid:c10",
  "24 хабар": "chid:c10", "хабар": "chid:c7", "habar": "chid:c7", "первый канал евразия": "chid:c21",
  "седьмой канал": "chid:c14", "5 канал караганда": "chid:c1", "казахстан": "chid:c2", "иллюзион": "chid:c31",
  "okko": "app:okko", "Окко": "app:okko", "кинопоиск": "app:kinopoisk", "вк видео": "app:vk",
  "нетфликс": "app:netflix", "HDMI 2": "input:HDMI_2", "канал 5": "ch:5", "channel_119": "ch:119",
  "119": "ch:119", "ютуб музыка": "yt:музыка", "youtube": "app:youtube.leanback.v4",
};
let bad = 0;
for (const [t, w] of Object.entries(want)) {
  const r = m.resolveApp(info, t).phone;
  if (r !== w) { bad++; console.log(`FAIL ${t} -> ${r} (ожидалось ${w})`); }
}
console.log(bad ? `ОШИБОК: ${bad}` : `ВСЕ ${Object.keys(want).length} ПРОВЕРОК ПРОЙДЕНЫ`);
process.exit(bad ? 1 : 0);
