// Tasmee lab: how the listening engine behaves on real recitations, from many starting points.
// Runs on GitHub (needs the model and the recitation audio). Output is text only: the engine's events per case.
import { createTilawa, readWav } from "@tilawa/core/node";
import { execFileSync } from "node:child_process";
import fs from "node:fs";

const DIR = "/tmp/lab"; fs.mkdirSync(DIR, { recursive: true });
const ONLY = (process.env.LAB_ONLY || "").split(",").filter(Boolean);
const CH = {};
async function chapter(s, rec = 7) {
  const k = rec + ":" + s;
  if (CH[k]) return CH[k];
  const j = await (await fetch(`https://api.qurancdn.com/api/qdc/audio/reciters/${rec}/audio_files?chapter=${s}&segments=true`)).json();
  const f = j.audio_files[0], v = {};
  for (const t of f.verse_timings) {
    const a = +t.verse_key.split(":")[1];
    v[a] = { from: t.timestamp_from, to: t.timestamp_to, segs: (t.segments || []).filter((x) => x.length >= 3) };
  }
  const wav = `${DIR}/r${rec}-ch${s}.wav`;
  if (!fs.existsSync(wav)) execFileSync("ffmpeg", ["-y", "-loglevel", "error", "-i", f.audio_url, "-ac", "1", "-ar", "16000", "-sample_fmt", "s16", wav]);
  const { samples } = await readWav(wav);
  console.log(`chapter ${s} reciter ${rec}: ${(samples.length / 16000).toFixed(1)} s, first verse starts at ${v[1].from} ms`);
  return (CH[k] = { v, samples });
}
const ms = (x) => Math.round(x * 16);
const sil = (m) => new Float32Array(ms(m));
function cat(...parts) { const n = parts.reduce((a, p) => a + p.length, 0), o = new Float32Array(n); let k = 0; for (const p of parts) { o.set(p, k); k += p.length; } return o; }
const cut = (c, a, b) => c.samples.subarray(ms(a), ms(b));
const verses = (c, a, b) => cut(c, c.v[a].from, c.v[b].to);
const seg = (c, a, w) => c.v[a].segs.find((s) => s[0] === w);
const ref = (w) => `${w.surah}:${w.ayah}:${w.word}`;

const tilawa = await createTilawa({ tier: "lite" });
console.log("model", JSON.stringify(tilawa.model));

async function run(name, pcm, passage = null) {
  if (ONLY.length && !ONLY.some((o) => name.startsWith(o))) return;
  const policy = { confirm: { after: "next-word" } };
  const session = passage ? tilawa.startMemorization(passage, policy) : tilawa.startFreeRecitation(policy);
  const lines = []; let firstLock = null, last = "", nPos = 0;
  session.subscribe((e) => {
    if (e.type === "position") {
      nPos++;
      const o = e.observed[0];
      const k = `${e.state} ${o ? ref(o.word) + " span " + ref(o.span.start) + ".." + ref(o.span.end) + " c=" + o.confidence.toFixed(2) + (o.prefix ? " prefix=" + o.prefix : "") : "-"}` +
        (e.spanHold ? " spanHold" : "") + (e.relocated ? " relocated " + ref(e.relocated.from) + ">" + ref(e.relocated.to) : "") +
        (e.withdrawn ? " withdrawn " + e.withdrawn.length : "") + (e.hold ? " hold" : "") +
        (e.observed.length > 1 ? " alt[" + e.observed.slice(1, 4).map((h) => ref(h.word) + "@" + h.confidence.toFixed(2)).join(" ") + "]" : "") +
        (e.hypotheses ? " hyp[" + e.hypotheses.slice(0, 5).map((h) => ref(h.word)).join(" ") + "]" : "");
      if (k !== last) { lines.push((e.timeMs / 1000).toFixed(1).padStart(6) + " pos " + k); last = k; }
      if (e.state === "locked" && firstLock == null) firstLock = e.timeMs;
    } else if (e.type === "checker") {
      lines.push((e.timeMs / 1000).toFixed(1).padStart(6) + " chk " + e.errorClass + " " + e.state + (e.due ? " due" : "") + " " + ref(e.location) + " conf " + e.confidence.toFixed(2));
    }
  });
  const t0 = Date.now();
  for (let i = 0; i < pcm.length; i += 1600) await session.pushAudio(pcm.subarray(i, i + 1600), 16000);
  await session.end();
  console.log(`\n== ${name} | ${passage ? "passage " + JSON.stringify(passage) : "free"} | audio ${(pcm.length / 16000).toFixed(1)} s, cpu ${((Date.now() - t0) / 1000).toFixed(1)} s | first lock ${firstLock == null ? "NONE" : (firstLock / 1000).toFixed(1) + " s"} | ${nPos} position events`);
  for (const l of lines) console.log("   " + l);
  console.log("   mistakes: " + (session.mistakes().map((m) => m.errorClass + "@" + ref(m.location)).join(", ") || "none"));
  session.dispose();
}

const c67 = await chapter(67), S1 = sil(1000), S2 = sil(2500);
// 1–2: the same clean take, free and declared
await run("01 free 67:1-5", cat(S1, verses(c67, 1, 5), S2));
await run("02 passage 67:1-5", cat(S1, verses(c67, 1, 5), S2), { surah: 67, fromAyah: 1, toAyah: 30 });
// 3: starting in the middle of the surah
await run("03 free 67:3-5", cat(S1, verses(c67, 3, 5), S2));
// 4: starting in the middle of a verse
await run("04 free 67:3 word 6 .. 67:4", cat(S1, cut(c67, seg(c67, 3, 6)[1], c67.v[4].to), S2));
// 5: across the end of a surah into the next (basmala in between)
const c68 = await chapter(68);
await run("05 free 67:28-30 then 68 from file start to 68:4", cat(S1, verses(c67, 28, 30), sil(700), cut(c68, 0, c68.v[4].to), S2));
// 6: short surahs in a row, each from its file start
const c112 = await chapter(112), c113 = await chapter(113), c114 = await chapter(114);
await run("06 free 112+113+114 whole files", cat(S1, c112.samples, sil(600), c113.samples, sil(600), c114.samples, S2));
// 7: a refrain repeated through the surah
const c55 = await chapter(55);
await run("07 free 55:46-55", cat(S1, verses(c55, 46, 55), S2));
// 8: an opening shared by two surahs (59:1 = 61:1)
const c61 = await chapter(61);
await run("08 free 61 from file start to 61:4", cat(S1, cut(c61, 0, c61.v[4].to), S2));
await run("08b free 61:1-4 without basmala", cat(S1, verses(c61, 1, 4), S2));
// 9: al-Fatiha from the file start
const c1 = await chapter(1);
await run("09 free 1 whole file", cat(S1, c1.samples, S2));
// 10–12: mistakes in free recitation
{
  const w2 = seg(c67, 3, 2), r2 = seg(c67, 5, 2);
  const v3 = cat(cut(c67, c67.v[3].from, w2[1]), cut(c67, r2[1], r2[2]), cut(c67, w2[2], c67.v[3].to));
  await run("10 free wrong word at 67:3:2", cat(S1, verses(c67, 1, 2), v3, verses(c67, 4, 5), S2));
  const s3 = seg(c67, 2, 3), s4 = seg(c67, 2, 4);
  await run("11 free two words cut 67:2:3-4", cat(S1, verses(c67, 1, 1), cut(c67, c67.v[2].from, s3[1]), cut(c67, s4[2], c67.v[2].to), verses(c67, 3, 5), S2));
  await run("12 free verse 2 skipped", cat(S1, verses(c67, 1, 1), verses(c67, 3, 5), S2));
}
// 13: another reciter, slow and clear
const h67 = await chapter(67, 12);
await run("13 free 67:3-5 (Husary muallim)", cat(S1, verses(h67, 3, 5), S2));
// 14: moving to another place in the same take
const c36 = await chapter(36);
await run("14 free 67:1-3 then 36:1-6", cat(S1, verses(c67, 1, 3), sil(1500), verses(c36, 1, 6), S2));
// 15: going back and repeating
await run("15 free 67:1-3 then 67:2-4 again", cat(S1, verses(c67, 1, 3), sil(800), verses(c67, 2, 4), S2));
// 16: a page turn (562 → 563)
await run("16 free 67:11-14", cat(S1, verses(c67, 11, 14), S2));
// 17: starting mid-verse in a long surah
await run("17 free 36:12 word 5 .. 36:14", cat(S1, cut(c36, seg(c36, 12, 5)[1], c36.v[14].to), S2));
await tilawa.dispose();
